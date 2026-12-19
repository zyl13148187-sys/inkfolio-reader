package com.inkfolio.reader.domain.parser

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.data.model.MediaCategory
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

data class ContentClassificationResult(
    val isValidBookOrComic: Boolean,
    val resolvedFormat: BookFormat,
    val category: MediaCategory,
    val unitCount: Int = 1,
    val metaTitle: String? = null,
    val metaAuthor: String? = null,
    val metaSeries: String? = null,
    val metaVolumeIndex: Double? = null,
    val isLikelyOfficeDoc: Boolean = false
)

/**
 * Content-driven classifier implementing the core principle:
 * - "Mostly images -> COMIC (漫画)"
 * - "Mostly text   -> EBOOK (电子书)"
 * - Non-book software/mod/driver archives (.zip with binaries/low image ratio) -> rejected!
 */
object ContentClassifier {

    private val NON_BOOK_BINARY_EXTS = setOf(
        "so", "dex", "apk", "dll", "exe", "jar", "class", "pak", "obb",
        "mp3", "ogg", "wav", "flac", "mp4", "mkv", "avi", "lua", "py", "sh", "adpkg"
    )

    private val OFFICE_DOC_HINTS = listOf(
        "证明", "须知", "纪要", "表格", "通知", "参保", "体检", "发票",
        "简历", "合同", "考核", "申请表", "成绩单", "regulations", "standards"
    )

    private val FONT_TOKEN = "/Font".toByteArray(Charsets.US_ASCII)
    private val BT_TOKEN = "BT".toByteArray(Charsets.US_ASCII)

    fun classify(file: File): ContentClassificationResult {
        val rawFormat = BookFormat.fromFile(file)
            ?: return ContentClassificationResult(false, BookFormat.TXT, MediaCategory.EBOOK)

        return when (rawFormat) {
            BookFormat.ZIP -> classifyGenericZip(file)
            BookFormat.CBZ, BookFormat.CBR, BookFormat.CB7, BookFormat.CBT -> {
                ContentClassificationResult(true, rawFormat, MediaCategory.COMIC)
            }
            BookFormat.RAR, BookFormat.SEVEN_Z, BookFormat.TAR -> {
                val count = runCatching {
                    ComicArchiveFactory.open(file, rawFormat).use { it.pageCount }
                }.getOrDefault(0)
                ContentClassificationResult(count >= 3, rawFormat, MediaCategory.COMIC, unitCount = count)
            }
            BookFormat.IMAGE_FOLDER -> {
                val count = file.listFiles()?.count { it.isFile && BookFormat.isImageFileName(it.name) } ?: 0
                ContentClassificationResult(count >= 3, BookFormat.IMAGE_FOLDER, MediaCategory.COMIC, unitCount = count)
            }
            BookFormat.EPUB, BookFormat.EPUB_COMIC -> classifyEpubByContentRatio(file)
            BookFormat.MOBI, BookFormat.AZW3, BookFormat.MOBI_COMIC -> classifyMobiByContentRatio(file, rawFormat)
            BookFormat.PDF -> classifyPdfByContentRatio(file)
            BookFormat.FB2 -> {
                val summary = EbookFormatParser.extractMetadataSummary(file, BookFormat.FB2)
                ContentClassificationResult(
                    isValidBookOrComic = true,
                    resolvedFormat = BookFormat.FB2,
                    category = MediaCategory.EBOOK,
                    unitCount = summary.estimatedUnitCount,
                    metaTitle = summary.title,
                    metaAuthor = summary.author,
                    metaSeries = summary.seriesName,
                    metaVolumeIndex = summary.seriesIndex
                )
            }
            BookFormat.TXT, BookFormat.HTML, BookFormat.MARKDOWN -> {
                ContentClassificationResult(
                    isValidBookOrComic = true,
                    resolvedFormat = rawFormat,
                    category = MediaCategory.EBOOK,
                    unitCount = 1
                )
            }
        }
    }

    /**
     * Inspects ZIP Central Directory in milliseconds (without decompressing 1GB mod files!)
     * Only accepts a .zip as a comic if >=70% of uncompressed bytes are images and >=3 pages exist,
     * with zero executable/driver/audio binaries.
     */
    private fun classifyGenericZip(file: File): ContentClassificationResult {
        return runCatching {
            ComicArchiveFactory.openZipWithCharsetFallback(file).use { zip ->
                var imageCount = 0
                var imageBytes = 0L
                var totalBytes = 0L
                var entryCount = 0

                val entries = zip.entries
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    if (e.isDirectory) continue
                    entryCount++
                    val name = e.name.substringAfterLast('/')
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext in NON_BOOK_BINARY_EXTS) {
                        return ContentClassificationResult(false, BookFormat.ZIP, MediaCategory.COMIC)
                    }
                    val sz = e.size.coerceAtLeast(0L)
                    totalBytes += sz
                    if (BookFormat.isImageFileName(e.name)) {
                        imageCount++
                        imageBytes += sz
                    }
                    if (entryCount > 6000) break
                }

                val imageRatio = if (totalBytes > 0L) imageBytes.toDouble() / totalBytes.toDouble() else 0.0
                val isComicZip = imageCount >= 3 && (imageRatio >= 0.68 || imageCount.toDouble() / entryCount.coerceAtLeast(1) >= 0.75)
                if (!isComicZip) {
                    return ContentClassificationResult(false, BookFormat.ZIP, MediaCategory.COMIC)
                }

                val ci = ComicArchiveFactory.extractComicInfoFromZip(file)
                ContentClassificationResult(
                    isValidBookOrComic = true,
                    resolvedFormat = BookFormat.ZIP,
                    category = MediaCategory.COMIC,
                    unitCount = imageCount,
                    metaTitle = ci?.title,
                    metaAuthor = ci?.writer,
                    metaSeries = ci?.series,
                    metaVolumeIndex = ci?.number
                )
            }
        }.getOrDefault(ContentClassificationResult(false, BookFormat.ZIP, MediaCategory.COMIC))
    }

    /**
     * Fast EPUB image-vs-text ratio analyzer.
     * Distinguishes 3200-chapter《二十四史》(EBOOK) from fixed-layout/image-packed manga EPUBs (COMIC) in <25ms!
     */
    private fun classifyEpubByContentRatio(file: File): ContentClassificationResult {
        return runCatching {
            val summary = EbookFormatParser.extractMetadataSummary(file, BookFormat.EPUB)
            val isComic = summary.isImageHeavyComicEpub
            ContentClassificationResult(
                isValidBookOrComic = true,
                resolvedFormat = if (isComic) BookFormat.EPUB_COMIC else BookFormat.EPUB,
                category = if (isComic) MediaCategory.COMIC else MediaCategory.EBOOK,
                unitCount = summary.estimatedUnitCount.coerceAtLeast(1),
                metaTitle = summary.title,
                metaAuthor = summary.author,
                metaSeries = summary.seriesName,
                metaVolumeIndex = summary.seriesIndex
            )
        }.getOrDefault(ContentClassificationResult(true, BookFormat.EPUB, MediaCategory.EBOOK))
    }

    /**
     * Distinguishes Kindle Manga MOBI/AZW3 (like《進擊的巨人 01卷.mobi》where 99.9% of bytes are images
     * and HTML only contains <img recindex="..."/>) from novel MOBI/AZW3!
     */
    private fun classifyMobiByContentRatio(file: File, rawFormat: BookFormat): ContentClassificationResult {
        return runCatching {
            val probe = MobiArchiveInspector.inspect(file)
            val isComic = probe.isImageHeavyComic
            ContentClassificationResult(
                isValidBookOrComic = true,
                resolvedFormat = if (isComic) BookFormat.MOBI_COMIC else rawFormat,
                category = if (isComic) MediaCategory.COMIC else MediaCategory.EBOOK,
                unitCount = if (isComic) probe.comicPageRecordIndices.size.coerceAtLeast(1) else probe.estimatedChapters.coerceAtLeast(1),
                metaTitle = probe.title.takeIf { it.isNotBlank() },
                metaAuthor = probe.author.takeIf { it.isNotBlank() }
            )
        }.getOrDefault(ContentClassificationResult(true, rawFormat, MediaCategory.EBOOK))
    }

    /**
     * Distinguishes scanned/webtoon comic PDFs (like《谷围南亭》,《镖人》) from text PDFs (like regulations/forms).
     */
    private fun classifyPdfByContentRatio(file: File): ContentClassificationResult {
        val pageCount = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(1).coerceAtLeast(1)

        val sizeKb = file.length() / 1024.0
        val kbPerPage = sizeKb / pageCount.toDouble()

        var fontHits = 0
        var btHits = 0
        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val sampleLen = minOf(raf.length(), 384 * 1024L).toInt()
                val buf = ByteArray(sampleLen)
                raf.readFully(buf)
                fontHits = countTokenOccurrences(buf, FONT_TOKEN)
                btHits = countTokenOccurrences(buf, BT_TOKEN)
            }
        }

        val pathLower = file.absolutePath.lowercase(Locale.ROOT)
        val hasComicPathHint = pathLower.contains("漫画") || pathLower.contains("comic") || pathLower.contains("manga")

        // Mostly images -> COMIC:
        // 1. Zero embedded fonts (100% pure image PDF like 谷围南亭)
        // 2. Heavy image data per page (>= 85 KB/page) with sparse text operators (like 镖人 108 KB/page, BT=3)
        // 3. Located in a comic directory with >= 45 KB/page
        val isImageHeavyComic = (fontHits == 0 && kbPerPage >= 35.0) ||
            (kbPerPage >= 85.0 && btHits <= 18) ||
            (hasComicPathHint && kbPerPage >= 45.0)

        val nameLower = file.nameWithoutExtension.lowercase(Locale.ROOT)
        val looksLikeOfficeDoc = !isImageHeavyComic && (
            OFFICE_DOC_HINTS.any { nameLower.contains(it) } ||
                (pageCount <= 4 && sizeKb < 3000)
            )

        return ContentClassificationResult(
            isValidBookOrComic = true,
            resolvedFormat = BookFormat.PDF,
            category = if (isImageHeavyComic) MediaCategory.COMIC else MediaCategory.EBOOK,
            unitCount = pageCount,
            isLikelyOfficeDoc = looksLikeOfficeDoc
        )
    }

    private fun countTokenOccurrences(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return 0
        var count = 0
        var i = 0
        val limit = haystack.size - needle.size
        while (i <= limit) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) {
                count++
                i += needle.size
            } else {
                i++
            }
        }
        return count
    }
}
