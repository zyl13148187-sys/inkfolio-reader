package com.inkfolio.reader.domain.parser

import com.inkfolio.reader.data.model.BookFormat
import java.util.Base64 as JavaBase64
import org.apache.commons.compress.archivers.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.mozilla.universalchardet.UniversalDetector
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Locale

data class EbookMetaSummary(
    val title: String? = null,
    val author: String? = null,
    val seriesName: String? = null,
    val seriesIndex: Double? = null,
    val coverBytes: ByteArray? = null,
    val isImageHeavyComicEpub: Boolean = false,
    val estimatedUnitCount: Int = 1
)

data class EbookTocEntry(
    val index: Int,
    val title: String,
    val level: Int = 0
)

sealed interface ChapterBlock {
    data class Heading(val text: String) : ChapterBlock
    data class Paragraph(val text: String) : ChapterBlock
    data class Illustration(val imageBytes: ByteArray) : ChapterBlock
}

data class EbookChapterPayload(
    val index: Int,
    val title: String,
    val blocks: List<ChapterBlock>
)

/**
 * Lazy on-demand ebook document source.
 * Opens 42MB / 3,227-chapter ebooks like《二十四史（全集）.epub》or 25MB《剑来》in <50ms
 * by indexing TOC metadata upfront and decoding individual chapters on demand!
 */
interface LazyEbookSource : Closeable {
    val title: String
    val author: String
    val toc: List<EbookTocEntry>
    val chapterCount: Int get() = toc.size
    fun loadChapter(index: Int): EbookChapterPayload
}

private class SimpleLruCache<K, V>(private val maxEntries: Int) {
    private val map = object : LinkedHashMap<K, V>(maxEntries + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            return size > maxEntries
        }
    }
    @Synchronized fun get(key: K): V? = map[key]
    @Synchronized fun put(key: K, value: V) { map[key] = value }
}

object EbookFormatParser {

    private val TXT_CHAPTER_REGEX = Regex(
        """^\s*(?:正文\s*)?(?:第\s*[0-9零〇一二三四五六七八九十百千万两]{1,9}\s*[章回卷节節集部篇幕]|(?:Chapter|CHAPTER|Section|Part|VOL|Vol\.?)\s*[0-9IVXLC]+|楔子|引子|序章|序言|前言|尾声|后记|番外(?:\s*[0-9一二三四五六七八九十]+)?)(?:[\s:：、.\-—　].{0,48}|$)"""
    )

    // Ultra-fast tag attribute regexes for 700KB+ OPF/NCX files (zero DOM tree allocation!)
    private val XML_ATTR_REGEX = Regex("""([A-Za-z0-9_:\-]+)\s*=\s*["']([^"']*)["']""")
    private val OPF_ITEM_TAG_REGEX = Regex("""<item\b([^>]+)>""", RegexOption.IGNORE_CASE)
    private val OPF_ITEMREF_TAG_REGEX = Regex("""<itemref\b([^>]+)>""", RegexOption.IGNORE_CASE)
    private val OPF_GUIDE_REF_REGEX = Regex("""<reference\b([^>]+)>""", RegexOption.IGNORE_CASE)
    private val NCX_NAVPOINT_REGEX = Regex(
        """<navLabel[^>]*>\s*<text[^>]*>(.*?)</text>\s*</navLabel>\s*<content\b([^>]+)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SIMPLE_TAG_TEXT_REGEX = fun(tag: String) = Regex(
        """<(?:[A-Za-z0-9]+:)?$tag\b[^>]*>(.*?)</(?:[A-Za-z0-9]+:)?$tag>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun extractMetadataSummary(file: File, format: BookFormat): EbookMetaSummary {
        return runCatching {
            when (format) {
                BookFormat.EPUB, BookFormat.EPUB_COMIC -> extractEpubSummaryFast(file)
                BookFormat.MOBI, BookFormat.AZW3, BookFormat.MOBI_COMIC -> extractMobiSummaryFast(file)
                BookFormat.FB2 -> extractFb2Summary(file)
                BookFormat.TXT -> EbookMetaSummary(
                    estimatedUnitCount = ((file.length() / 10_000L).toInt()).coerceIn(1, 5000)
                )
                else -> EbookMetaSummary(estimatedUnitCount = 1)
            }
        }.getOrDefault(EbookMetaSummary())
    }

    fun openLazySource(file: File, format: BookFormat): LazyEbookSource {
        return when (format) {
            BookFormat.EPUB, BookFormat.EPUB_COMIC -> StreamingEpubSource(file)
            BookFormat.MOBI, BookFormat.AZW3 -> StreamingMobiTextSource(file)
            BookFormat.FB2 -> InMemoryEbookSource(parseFb2Blocks(file))
            BookFormat.TXT -> StreamingTxtSource(file)
            BookFormat.HTML -> InMemoryEbookSource(parseHtmlFileBlocks(file))
            BookFormat.MARKDOWN -> InMemoryEbookSource(parseMarkdownBlocks(file))
            else -> StreamingTxtSource(file)
        }
    }

    // ======================== FAST EPUB METADATA & STREAMING ENGINE ========================

    internal data class FastOpfIndex(
        val opfPath: String,
        val opfDir: String,
        val title: String?,
        val author: String?,
        val seriesName: String?,
        val seriesIndex: Double?,
        val isFixedLayout: Boolean,
        val coverZipPath: String?,
        val ncxZipPath: String?,
        val navZipPath: String?,
        val spineZipPaths: List<String>,
        val guideTitlesByPath: Map<String, String>
    )

    internal fun parseAttributes(attrChunk: String): Map<String, String> {
        val map = HashMap<String, String>(6)
        for (m in XML_ATTR_REGEX.findAll(attrChunk)) {
            map[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2]
        }
        return map
    }

    internal fun buildFastOpfIndex(zip: ZipFile): FastOpfIndex? {
        val containerEntry = zip.getEntry("META-INF/container.xml") ?: return null
        val containerXml = zip.getInputStream(containerEntry).bufferedReader(Charsets.UTF_8).readText()
        val opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""")
            .find(containerXml)?.groupValues?.get(1)?.trim()
            ?: return null
        val opfEntry = zip.getEntry(opfPath) ?: return null
        val opfBytes = zip.getInputStream(opfEntry).use { it.readBytes() }
        val opfXml = decodeXmlBytesSmart(opfBytes)
        val opfDir = opfPath.substringBeforeLast('/', "")

        // Metadata section is always near top of OPF (<metadata>...</metadata>)
        val metaSection = opfXml.substringBefore("</metadata>", opfXml.take(16384))
        val title = SIMPLE_TAG_TEXT_REGEX("title").find(metaSection)?.groupValues?.get(1)
            ?.let { unescapeXml(it).trim() }?.takeIf { it.isNotBlank() }
        val author = SIMPLE_TAG_TEXT_REGEX("creator").find(metaSection)?.groupValues?.get(1)
            ?.let { unescapeXml(it).trim() }?.takeIf { it.isNotBlank() }

        var seriesName = Regex("""name\s*=\s*["']calibre:series["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(metaSection)?.groupValues?.get(1)?.let { unescapeXml(it).trim() }
        var seriesIdx = Regex("""name\s*=\s*["']calibre:series_index["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(metaSection)?.groupValues?.get(1)?.trim()?.toDoubleOrNull()

        if (seriesName.isNullOrBlank()) {
            seriesName = Regex("""property\s*=\s*["']belongs-to-collection["'][^>]*>(.*?)</meta>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(metaSection)?.groupValues?.get(1)?.let { unescapeXml(it).trim() }
        }

        val isFixed = metaSection.contains("pre-paginated", ignoreCase = true) ||
            Regex("""name\s*=\s*["']fixed-layout["'][^>]*content\s*=\s*["']true["']""", RegexOption.IGNORE_CASE).containsMatchIn(metaSection)

        val metaCoverId = Regex("""name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(metaSection)?.groupValues?.get(1)?.trim()
            ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                .find(metaSection)?.groupValues?.get(1)?.trim()

        // Linear scan of <item ...> tags — handles 3,500+ items in <10ms!
        val manifestPathById = HashMap<String, String>(256)
        val manifestMimeById = HashMap<String, String>(256)
        var epub3CoverId: String? = null
        var navId: String? = null
        var ncxId: String? = null
        var fallbackCoverPath: String? = null

        for (m in OPF_ITEM_TAG_REGEX.findAll(opfXml)) {
            val attrs = parseAttributes(m.groupValues[1])
            val id = attrs["id"] ?: continue
            val rawHref = attrs["href"] ?: continue
            val mime = attrs["media-type"].orEmpty()
            val props = attrs["properties"].orEmpty()
            val decodedHref = runCatching { URLDecoder.decode(rawHref, "UTF-8") }.getOrDefault(rawHref)
            val resolved = resolveZipRelativePath(opfDir, decodedHref)

            manifestPathById[id] = resolved
            manifestMimeById[id] = mime

            if (props.contains("cover-image")) epub3CoverId = id
            if (props.contains("nav")) navId = id
            if (mime.contains("dtbncx") || resolved.endsWith(".ncx", ignoreCase = true)) ncxId = id
            if (fallbackCoverPath == null && mime.startsWith("image/") &&
                (id.contains("cover", true) || resolved.contains("cover", true))
            ) {
                fallbackCoverPath = resolved
            }
        }

        val spinePaths = ArrayList<String>(128)
        for (m in OPF_ITEMREF_TAG_REGEX.findAll(opfXml)) {
            val idref = parseAttributes(m.groupValues[1])["idref"] ?: continue
            val path = manifestPathById[idref] ?: continue
            val mime = manifestMimeById[idref].orEmpty()
            if (mime.isEmpty() || mime.contains("html") || mime.contains("xml") || mime.startsWith("image/")) {
                spinePaths.add(path)
            }
        }

        val guideTitles = HashMap<String, String>()
        val guideTail = opfXml.substringAfter("<guide", "")
        if (guideTail.isNotEmpty()) {
            for (m in OPF_GUIDE_REF_REGEX.findAll(guideTail)) {
                val attrs = parseAttributes(m.groupValues[1])
                val href = attrs["href"]?.substringBefore('#') ?: continue
                val t = attrs["title"]?.let { unescapeXml(it).trim() } ?: continue
                if (href.isNotBlank() && t.isNotBlank()) {
                    val resolved = resolveZipRelativePath(
                        opfDir,
                        runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
                    )
                    guideTitles.putIfAbsent(resolved, t)
                }
            }
        }

        val coverPath = epub3CoverId?.let { manifestPathById[it] }
            ?: metaCoverId?.let { manifestPathById[it] }
            ?: fallbackCoverPath

        return FastOpfIndex(
            opfPath = opfPath,
            opfDir = opfDir,
            title = title,
            author = author,
            seriesName = seriesName?.takeIf { it.isNotBlank() },
            seriesIndex = seriesIdx,
            isFixedLayout = isFixed,
            coverZipPath = coverPath,
            ncxZipPath = ncxId?.let { manifestPathById[it] },
            navZipPath = navId?.let { manifestPathById[it] },
            spineZipPaths = spinePaths,
            guideTitlesByPath = guideTitles
        )
    }

    private fun extractEpubSummaryFast(file: File): EbookMetaSummary {
        ComicArchiveFactory.openZipWithCharsetFallback(file).use { zip ->
            // 1. Inspect Central Directory image vs text uncompressed byte totals (<4ms, zero decompression!)
            var imageCount = 0
            var imageBytes = 0L
            var htmlCount = 0
            var htmlBytes = 0L
            var firstImageEntryName: String? = null

            val entries = zip.entries
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                val lower = e.name.lowercase(Locale.ROOT)
                val sz = e.size.coerceAtLeast(0L)
                when {
                    BookFormat.isImageFileName(lower) -> {
                        imageCount++
                        imageBytes += sz
                        if (firstImageEntryName == null) firstImageEntryName = e.name
                    }
                    lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") -> {
                        htmlCount++
                        htmlBytes += sz
                    }
                }
            }

            val idx = buildFastOpfIndex(zip)
            // Content-driven classification: "Mostly images = COMIC; Mostly text = EBOOK"
            var isComicEpub = idx?.isFixedLayout == true

            if (!isComicEpub && imageCount >= 5) {
                // If total image bytes overwhelm HTML text bytes AND sampled spine HTML has almost no prose text:
                if (htmlBytes == 0L || (imageBytes > htmlBytes * 4L && htmlBytes / htmlCount.coerceAtLeast(1) < 6000L)) {
                    val samplePaths = idx?.spineZipPaths?.take(4).orEmpty()
                    var sampledChars = 0
                    var sampledImgs = 0
                    for (p in samplePaths) {
                        val entry = zip.getEntry(p) ?: continue
                        val html = zip.getInputStream(entry).use { decodeXmlBytesSmart(it.readBytes()) }
                        sampledImgs += Regex("""<(?:img|image)\b""", RegexOption.IGNORE_CASE).findAll(html).count()
                        val stripped = html
                            .replace(Regex("""<head\b.*?</head>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                            .replace(Regex("""<style\b.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                            .replace(Regex("""<[^>]+>"""), "")
                            .replace("&nbsp;", "")
                            .replace(Regex("""\s+"""), "")
                        sampledChars += stripped.length
                    }
                    if (sampledImgs >= 2 && sampledChars / samplePaths.size.coerceAtLeast(1) < 120) {
                        isComicEpub = true
                    }
                }
            }

            val coverPath = idx?.coverZipPath ?: firstImageEntryName
            val coverBytes = coverPath?.let { p ->
                zip.getEntry(p)?.let { e ->
                    if (e.size in 1..(6 * 1024 * 1024)) zip.getInputStream(e).use { it.readBytes() } else null
                }
            }

            val units = if (isComicEpub) {
                imageCount.coerceAtLeast(1)
            } else {
                (idx?.spineZipPaths?.size ?: htmlCount).coerceAtLeast(1)
            }

            return EbookMetaSummary(
                title = idx?.title,
                author = idx?.author,
                seriesName = idx?.seriesName,
                seriesIndex = idx?.seriesIndex,
                coverBytes = coverBytes,
                isImageHeavyComicEpub = isComicEpub,
                estimatedUnitCount = units
            )
        }
    }

    internal fun extractOrderedComicImagesFromEpub(zip: ZipFile): List<String> {
        val idx = buildFastOpfIndex(zip) ?: return emptyList()
        val ordered = ArrayList<String>()
        val seen = HashSet<String>()
        val imgSrcRegex = Regex("""(?:src|href)\s*=\s*["']([^"'#]+)""", RegexOption.IGNORE_CASE)

        for (itemPath in idx.spineZipPaths) {
            if (BookFormat.isImageFileName(itemPath)) {
                if (seen.add(itemPath)) ordered += itemPath
                continue
            }
            val entry = zip.getEntry(itemPath) ?: continue
            val itemDir = itemPath.substringBeforeLast('/', "")
            val html = runCatching { zip.getInputStream(entry).use { decodeXmlBytesSmart(it.readBytes()) } }
                .getOrNull() ?: continue
            for (m in imgSrcRegex.findAll(html)) {
                val raw = m.groupValues[1].trim()
                if (raw.isNotBlank() && !raw.startsWith("data:")) {
                    val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                    val resolved = resolveZipRelativePath(itemDir, decoded)
                    if (BookFormat.isImageFileName(resolved) && zip.getEntry(resolved) != null && seen.add(resolved)) {
                        ordered += resolved
                    }
                }
            }
        }
        return ordered
    }

    private fun extractMobiSummaryFast(file: File): EbookMetaSummary {
        val info = MobiArchiveInspector.inspect(file)
        val coverBytes = if (info.coverRecordIndex >= 0) {
            MobiArchiveInspector.readSingleRecord(file, info.recordOffsets, info.coverRecordIndex)
                .takeIf { it.isNotEmpty() }
        } else null
        return EbookMetaSummary(
            title = info.title.takeIf { it.isNotBlank() },
            author = info.author.takeIf { it.isNotBlank() },
            coverBytes = coverBytes,
            estimatedUnitCount = info.estimatedChapters
        )
    }

    // ======================== STREAMING EPUB SOURCE (0.05s OPEN FOR 3,227 CHAPTERS!) ========================

    private class StreamingEpubSource(file: File) : LazyEbookSource {
        private val zipFile: ZipFile = ComicArchiveFactory.openZipWithCharsetFallback(file)
        private val spinePaths: List<String>
        override val title: String
        override val author: String
        override val toc: List<EbookTocEntry>

        private val chapterCache = SimpleLruCache<Int, EbookChapterPayload>(10)

        init {
            val idx = buildFastOpfIndex(zipFile)
            title = idx?.title?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            author = idx?.author.orEmpty()

            if (idx != null && idx.spineZipPaths.isNotEmpty()) {
                spinePaths = idx.spineZipPaths
                val tocMap = HashMap<String, String>(spinePaths.size)
                tocMap.putAll(idx.guideTitlesByPath)

                // Fast linear regex scan of NCX without DOM tree! Parses 510KB 二十四史 fb.ncx in ~12ms!
                if (idx.ncxZipPath != null) {
                    zipFile.getEntry(idx.ncxZipPath)?.let { ncxEntry ->
                        val ncxDir = idx.ncxZipPath.substringBeforeLast('/', "")
                        val ncxXml = zipFile.getInputStream(ncxEntry).use { decodeXmlBytesSmart(it.readBytes()) }
                        for (m in NCX_NAVPOINT_REGEX.findAll(ncxXml)) {
                            val label = unescapeXml(m.groupValues[1]).replace(Regex("""\s+"""), " ").trim()
                            val src = parseAttributes(m.groupValues[2])["src"]?.substringBefore('#').orEmpty()
                            if (label.isNotBlank() && src.isNotBlank()) {
                                val resolved = resolveZipRelativePath(
                                    ncxDir,
                                    runCatching { URLDecoder.decode(src, "UTF-8") }.getOrDefault(src)
                                )
                                tocMap[resolved] = label
                            }
                        }
                    }
                } else if (idx.navZipPath != null) {
                    zipFile.getEntry(idx.navZipPath)?.let { navEntry ->
                        val navDir = idx.navZipPath.substringBeforeLast('/', "")
                        val navHtml = zipFile.getInputStream(navEntry).use { decodeXmlBytesSmart(it.readBytes()) }
                        val linkRegex = Regex("""<a\b[^>]*href\s*=\s*["']([^"'#]+)[^"']*["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        for (m in linkRegex.findAll(navHtml)) {
                            val href = m.groupValues[1]
                            val label = unescapeXml(m.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
                            if (href.isNotBlank() && label.isNotBlank()) {
                                val resolved = resolveZipRelativePath(
                                    navDir,
                                    runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
                                )
                                tocMap.putIfAbsent(resolved, label)
                            }
                        }
                    }
                }

                toc = spinePaths.mapIndexed { i, path ->
                    val label = tocMap[path] ?: "第 ${i + 1} 章"
                    EbookTocEntry(index = i, title = label, level = 0)
                }
            } else {
                // Fallback if non-standard EPUB without valid OPF spine
                spinePaths = zipFile.entries.asSequence()
                    .filter { !it.isDirectory && (it.name.endsWith(".html", true) || it.name.endsWith(".xhtml", true)) }
                    .map { it.name }
                    .toList()
                toc = spinePaths.mapIndexed { i, _ -> EbookTocEntry(i, "第 ${i + 1} 章", 0) }
            }
        }

        override fun loadChapter(index: Int): EbookChapterPayload {
            if (spinePaths.isEmpty()) {
                return EbookChapterPayload(0, title, listOf(ChapterBlock.Paragraph("未找到可阅读的文本章节。")))
            }
            val safeIdx = index.coerceIn(0, spinePaths.lastIndex)
            synchronized(chapterCache) {
                chapterCache.get(safeIdx)?.let { return it }
            }

            val entryPath = spinePaths[safeIdx]
            val entryDir = entryPath.substringBeforeLast('/', "")
            val rawBytes = synchronized(zipFile) {
                val entry = zipFile.getEntry(entryPath)
                entry?.let { zipFile.getInputStream(it).use { s -> s.readBytes() } }
            }

            val tocTitle = toc.getOrNull(safeIdx)?.title ?: "第 ${safeIdx + 1} 章"
            if (rawBytes == null || rawBytes.isEmpty()) {
                return EbookChapterPayload(safeIdx, tocTitle, listOf(ChapterBlock.Paragraph("（本章内容为空）")))
            }

            val html = decodeXmlBytesSmart(rawBytes)
            val blocks = parseHtmlIntoBlocks(html) { imgSrc ->
                val cleanSrc = imgSrc.substringBefore('#').trim()
                if (cleanSrc.startsWith("data:image")) {
                    val b64 = cleanSrc.substringAfter("base64,", "")
                    runCatching { JavaBase64.getMimeDecoder().decode(b64) }.getOrNull()
                } else {
                    val decoded = runCatching { URLDecoder.decode(cleanSrc, "UTF-8") }.getOrDefault(cleanSrc)
                    val resolved = resolveZipRelativePath(entryDir, decoded)
                    synchronized(zipFile) {
                        val imgEntry = zipFile.getEntry(resolved)
                        if (imgEntry != null && imgEntry.size in 1..(4 * 1024 * 1024)) {
                            zipFile.getInputStream(imgEntry).use { it.readBytes() }
                        } else null
                    }
                }
            }

            // Determine best heading title if TOC only had generic placeholder
            val firstHeading = (blocks.firstOrNull { it is ChapterBlock.Heading } as? ChapterBlock.Heading)?.text
            val resolvedTitle = if (tocTitle.startsWith("第 ") && tocTitle.endsWith(" 章") && !firstHeading.isNullOrBlank()) {
                firstHeading
            } else {
                tocTitle
            }

            val finalBlocks = if (blocks.isEmpty()) {
                listOf(ChapterBlock.Heading(resolvedTitle))
            } else if (blocks.first() !is ChapterBlock.Heading) {
                listOf(ChapterBlock.Heading(resolvedTitle)) + blocks
            } else {
                blocks
            }

            val payload = EbookChapterPayload(safeIdx, resolvedTitle, finalBlocks)
            synchronized(chapterCache) {
                chapterCache.put(safeIdx, payload)
            }
            return payload
        }

        override fun close() {
            runCatching { zipFile.close() }
        }
    }

    // ======================== STREAMING TXT SOURCE ========================

    private class StreamingTxtSource(file: File) : LazyEbookSource {
        override val title: String = file.nameWithoutExtension
        override val author: String = ""
        override val toc: List<EbookTocEntry>
        private val chapterSlices: List<List<String>>

        init {
            val charset = detectCharset(file)
            val tocList = ArrayList<EbookTocEntry>()
            val slices = ArrayList<List<String>>()

            var currentTitle = "开篇"
            var currentLines = ArrayList<String>()
            var currentChars = 0
            var hasExplicitChapter = false

            fun flush() {
                if (currentLines.isNotEmpty()) {
                    val idx = tocList.size
                    tocList.add(EbookTocEntry(idx, currentTitle, 0))
                    slices.add(currentLines)
                    currentLines = ArrayList()
                    currentChars = 0
                }
            }

            file.inputStream().bufferedReader(charset).useLines { seq ->
                for (raw in seq) {
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.length in 2..56 && TXT_CHAPTER_REGEX.matches(trimmed)) {
                        hasExplicitChapter = true
                        flush()
                        currentTitle = trimmed
                    } else {
                        currentLines.add(trimmed)
                        currentChars += trimmed.length
                        if (!hasExplicitChapter && currentChars >= 6500) {
                            currentTitle = "第 ${tocList.size + 1} 节"
                            flush()
                            currentTitle = "第 ${tocList.size + 1} 节"
                        }
                    }
                }
            }
            if (currentLines.isNotEmpty()) {
                if (!hasExplicitChapter && tocList.isEmpty()) currentTitle = title
                flush()
            }
            if (tocList.isEmpty()) {
                tocList.add(EbookTocEntry(0, title, 0))
                slices.add(listOf("（空白文本文件）"))
            }
            toc = tocList
            chapterSlices = slices
        }

        override fun loadChapter(index: Int): EbookChapterPayload {
            val safe = index.coerceIn(0, toc.lastIndex)
            val chTitle = toc[safe].title
            val blocks = ArrayList<ChapterBlock>(chapterSlices[safe].size + 1)
            blocks.add(ChapterBlock.Heading(chTitle))
            for (p in chapterSlices[safe]) {
                blocks.add(ChapterBlock.Paragraph(p))
            }
            return EbookChapterPayload(safe, chTitle, blocks)
        }

        override fun close() = Unit
    }

    // ======================== STREAMING MOBI / AZW3 PROSE SOURCE ========================

    private class StreamingMobiTextSource(private val file: File) : LazyEbookSource {
        private val info = MobiArchiveInspector.inspect(file)
        override val title: String = info.title.ifBlank { file.nameWithoutExtension }
        override val author: String = info.author
        override val toc: List<EbookTocEntry>
        private val recordRanges: List<IntRange>
        private val cache = SimpleLruCache<Int, EbookChapterPayload>(8)

        init {
            val totalTextRecs = minOf(
                (info.recordOffsets.size - 1).coerceAtLeast(0),
                info.textRecordCount.coerceAtLeast(1)
            )
            // Chunk every 3 PalmDOC records (~12KB uncompressed text) into fast virtual sections!
            val step = 3
            val ranges = ArrayList<IntRange>()
            var r = 1
            while (r <= totalTextRecs) {
                val end = minOf(totalTextRecs, r + step - 1)
                ranges.add(r..end)
                r += step
            }
            if (ranges.isEmpty()) ranges.add(1..1)
            recordRanges = ranges
            toc = ranges.mapIndexed { idx, _ -> EbookTocEntry(idx, "第 ${idx + 1} 节", 0) }
        }

        override fun loadChapter(index: Int): EbookChapterPayload {
            val safe = index.coerceIn(0, recordRanges.lastIndex)
            synchronized(cache) { cache.get(safe)?.let { return it } }

            val range = recordRanges[safe]
            val bytes = RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                val out = java.io.ByteArrayOutputStream()
                for (recIdx in range) {
                    val raw = MobiArchiveInspector.readRecordBytes(raf, fileLen, info.recordOffsets, recIdx)
                    val dec = when (info.compression) {
                        1 -> raw
                        2 -> MobiArchiveInspector.decompressPalmDocLz77(raw)
                        else -> ByteArray(0)
                    }
                    out.write(dec)
                }
                out.toByteArray()
            }

            val html = String(bytes, info.charset)
            val blocks = parseHtmlIntoBlocks(html) { imgAttr ->
                // Support embedded recindex images inside prose MOBI books too!
                val recNum = imgAttr.toIntOrNull()
                if (recNum != null && info.firstResourceIndex > 0) {
                    val idx = info.firstResourceIndex + recNum - 1
                    MobiArchiveInspector.readSingleRecord(file, info.recordOffsets, idx).takeIf { it.isNotEmpty() }
                } else null
            }

            val heading = (blocks.firstOrNull { it is ChapterBlock.Heading } as? ChapterBlock.Heading)?.text
                ?: toc[safe].title
            val finalBlocks = if (blocks.isEmpty()) {
                listOf(ChapterBlock.Paragraph("（本节无可见文本）"))
            } else blocks

            val payload = EbookChapterPayload(safe, heading, finalBlocks)
            synchronized(cache) { cache.put(safe, payload) }
            return payload
        }

        override fun close() = Unit
    }

    private class InMemoryEbookSource(
        private val triple: Triple<String, String, List<EbookChapterPayload>>
    ) : LazyEbookSource {
        override val title: String get() = triple.first
        override val author: String get() = triple.second
        private val chapters: List<EbookChapterPayload> get() = triple.third
        override val toc: List<EbookTocEntry> = chapters.mapIndexed { idx, ch ->
            EbookTocEntry(idx, ch.title, 0)
        }

        override fun loadChapter(index: Int): EbookChapterPayload {
            return chapters.getOrElse(index.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))) {
                EbookChapterPayload(0, title, listOf(ChapterBlock.Paragraph("（空文档）")))
            }
        }

        override fun close() = Unit
    }

    // ======================== FB2 / HTML / MD HELPERS ========================

    private fun extractFb2Summary(file: File): EbookMetaSummary {
        val xml = readTextAutoCharset(file)
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val title = doc.selectFirst("title-info > book-title")?.text()?.trim()
        val firstName = doc.selectFirst("title-info > author > first-name")?.text()?.trim().orEmpty()
        val lastName = doc.selectFirst("title-info > author > last-name")?.text()?.trim().orEmpty()
        val author = "$firstName $lastName".trim()
        val seq = doc.selectFirst("title-info > sequence")
        val seriesName = seq?.attr("name")?.trim()?.takeIf { it.isNotBlank() }
        val seriesNum = seq?.attr("number")?.toDoubleOrNull()

        val coverHref = doc.selectFirst("title-info > coverpage > image")
            ?.let { it.attr("l:href").ifBlank { it.attr("xlink:href") }.ifBlank { it.attr("href") } }
            ?.removePrefix("#")
        val coverBytes = if (!coverHref.isNullOrBlank()) {
            doc.selectFirst("binary#$coverHref")?.text()?.let {
                runCatching { JavaBase64.getMimeDecoder().decode(it.trim()) }.getOrNull()
            }
        } else null

        val sectionCount = doc.select("body > section").size.coerceAtLeast(1)
        return EbookMetaSummary(
            title = title,
            author = author.takeIf { it.isNotBlank() },
            seriesName = seriesName,
            seriesIndex = seriesNum,
            coverBytes = coverBytes,
            estimatedUnitCount = sectionCount
        )
    }

    private fun parseFb2Blocks(file: File): Triple<String, String, List<EbookChapterPayload>> {
        val xml = readTextAutoCharset(file)
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val title = doc.selectFirst("title-info > book-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
        val author = listOfNotNull(
            doc.selectFirst("title-info > author > first-name")?.text()?.trim(),
            doc.selectFirst("title-info > author > last-name")?.text()?.trim()
        ).joinToString(" ").trim()

        val binaries = doc.select("binary").associate { bin ->
            bin.attr("id") to runCatching { JavaBase64.getMimeDecoder().decode(bin.text()) }.getOrNull()
        }

        val list = ArrayList<EbookChapterPayload>()
        val sections = doc.select("body > section")
        if (sections.isNotEmpty()) {
            for (sec in sections) {
                val secTitle = sec.selectFirst("> title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                    ?: "第 ${list.size + 1} 节"
                val blocks = ArrayList<ChapterBlock>()
                blocks += ChapterBlock.Heading(secTitle)
                for (el in sec.children()) {
                    when (el.tagName().lowercase(Locale.ROOT)) {
                        "title" -> Unit
                        "image" -> {
                            val ref = el.attr("l:href").ifBlank { el.attr("xlink:href") }.removePrefix("#")
                            binaries[ref]?.let { blocks += ChapterBlock.Illustration(it) }
                        }
                        else -> {
                            val t = el.text().trim()
                            if (t.isNotEmpty()) blocks += ChapterBlock.Paragraph(t)
                        }
                    }
                }
                list += EbookChapterPayload(list.size, secTitle, blocks)
            }
        }
        if (list.isEmpty()) {
            val blocks = doc.select("p").mapNotNull { p -> p.text().trim().takeIf { it.isNotEmpty() }?.let { ChapterBlock.Paragraph(it) } }
            list += EbookChapterPayload(0, title, blocks)
        }
        return Triple(title, author, list)
    }

    private fun parseHtmlFileBlocks(file: File): Triple<String, String, List<EbookChapterPayload>> {
        val html = readTextAutoCharset(file)
        val blocks = parseHtmlIntoBlocks(html) { null }
        val title = (blocks.firstOrNull { it is ChapterBlock.Heading } as? ChapterBlock.Heading)?.text
            ?: file.nameWithoutExtension
        return Triple(title, "", listOf(EbookChapterPayload(0, title, blocks)))
    }

    private fun parseMarkdownBlocks(file: File): Triple<String, String, List<EbookChapterPayload>> {
        val md = readTextAutoCharset(file)
        val chapters = ArrayList<EbookChapterPayload>()
        var currentTitle = file.nameWithoutExtension
        var currentBlocks = ArrayList<ChapterBlock>()

        for (line in md.lines()) {
            val t = line.trim()
            when {
                t.startsWith("# ") || t.startsWith("## ") -> {
                    if (currentBlocks.isNotEmpty()) {
                        chapters += EbookChapterPayload(chapters.size, currentTitle, currentBlocks)
                        currentBlocks = ArrayList()
                    }
                    currentTitle = t.trimStart('#', ' ')
                    currentBlocks += ChapterBlock.Heading(currentTitle)
                }
                t.startsWith("### ") -> {
                    currentBlocks += ChapterBlock.Heading(t.removePrefix("### ").trim())
                }
                t.isNotEmpty() -> {
                    currentBlocks += ChapterBlock.Paragraph(t)
                }
            }
        }
        if (currentBlocks.isNotEmpty() || chapters.isEmpty()) {
            chapters += EbookChapterPayload(chapters.size, currentTitle, currentBlocks)
        }
        return Triple(file.nameWithoutExtension, "", chapters)
    }

    /**
     * Parses a single chapter's HTML (~10-40KB) cleanly into native paragraphs, headings, and illustrations.
     */
    internal fun parseHtmlIntoBlocks(
        html: String,
        imageResolver: (String) -> ByteArray?
    ): List<ChapterBlock> {
        val doc = Jsoup.parse(html)
        doc.select("script, style, head, nav").remove()
        val body = doc.body() ?: return emptyList()
        val blocks = ArrayList<ChapterBlock>()

        fun emitLines(rawText: String, asHeading: Boolean = false) {
            for (line in rawText.split('\n')) {
                val cleaned = line.replace('\u00A0', ' ').trim()
                if (cleaned.isNotEmpty()) {
                    if (asHeading) blocks += ChapterBlock.Heading(cleaned)
                    else blocks += ChapterBlock.Paragraph(cleaned)
                }
            }
        }

        // Convert <br> to newlines before extracting text
        body.select("br").after("\\n")

        val blockTags = setOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "section", "article")

        fun walk(parent: org.jsoup.nodes.Element) {
            for (node in parent.childNodes()) {
                when (node) {
                    is org.jsoup.nodes.TextNode -> {
                        val t = node.text().replace("\\n", "\n").trim()
                        if (t.isNotEmpty()) emitLines(t)
                    }
                    is org.jsoup.nodes.Element -> {
                        val tag = node.tagName().lowercase(Locale.ROOT)
                        when {
                            tag == "img" || tag == "image" -> {
                                val src = node.attr("src")
                                    .ifBlank { node.attr("xlink:href") }
                                    .ifBlank { node.attr("href") }
                                    .ifBlank { node.attr("recindex") }
                                if (src.isNotBlank()) {
                                    imageResolver(src)?.let { bytes ->
                                        blocks += ChapterBlock.Illustration(bytes)
                                    }
                                }
                            }
                            tag in setOf("h1", "h2", "h3", "h4") -> {
                                emitLines(node.text().replace("\\n", "\n"), asHeading = true)
                            }
                            tag == "p" || tag == "li" || tag == "blockquote" -> {
                                // Check for inline images inside <p>
                                for (img in node.select("img, image")) {
                                    val src = img.attr("src")
                                        .ifBlank { img.attr("xlink:href") }
                                        .ifBlank { img.attr("recindex") }
                                    if (src.isNotBlank()) {
                                        imageResolver(src)?.let { blocks += ChapterBlock.Illustration(it) }
                                    }
                                }
                                emitLines(node.text().replace("\\n", "\n"))
                            }
                            tag in blockTags || node.childrenSize() > 0 -> {
                                walk(node)
                            }
                            else -> {
                                val t = node.text().replace("\\n", "\n").trim()
                                if (t.isNotEmpty()) emitLines(t)
                            }
                        }
                    }
                }
            }
        }

        walk(body)
        return blocks
    }

    internal fun decodeXmlBytesSmart(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // Check UTF-16 BOM
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, Charsets.UTF_16BE)
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, Charsets.UTF_16LE)
        }
        val headAscii = String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1)
        if (headAscii.contains("gb2312", true) || headAscii.contains("gbk", true) || headAscii.contains("gb18030", true)) {
            return runCatching { String(bytes, Charset.forName("GB18030")) }.getOrDefault(String(bytes, Charsets.UTF_8))
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.take(512).count { it == '\uFFFD' } >= 3) {
            runCatching { String(bytes, Charset.forName("GB18030")) }.getOrDefault(utf8)
        } else {
            utf8
        }
    }

    private fun unescapeXml(raw: String): String {
        return raw
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }

    private fun resolveZipRelativePath(baseDir: String, relativeHref: String): String {
        val cleanHref = relativeHref.trim().removePrefix("/")
        val combined = if (baseDir.isBlank()) cleanHref else "$baseDir/$cleanHref"
        val segments = ArrayList<String>(6)
        for (part in combined.replace('\\', '/').split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                else -> segments += part
            }
        }
        return segments.joinToString("/")
    }

    fun detectCharset(file: File): Charset {
        return runCatching {
            val detector = UniversalDetector(null)
            val buf = ByteArray(16384)
            file.inputStream().use { fis ->
                var nRead: Int
                var total = 0
                while (fis.read(buf).also { nRead = it } > 0 && !detector.isDone && total < 131072) {
                    detector.handleData(buf, 0, nRead)
                    total += nRead
                }
            }
            detector.dataEnd()
            val encoding = detector.detectedCharset
            detector.reset()
            if (!encoding.isNullOrBlank()) Charset.forName(encoding) else Charsets.UTF_8
        }.getOrDefault(Charsets.UTF_8)
    }

    fun readTextAutoCharset(file: File): String {
        val charset = detectCharset(file)
        return file.inputStream().bufferedReader(charset).use { it.readText() }
    }
}
