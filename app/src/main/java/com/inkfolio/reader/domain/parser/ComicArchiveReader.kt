package com.inkfolio.reader.domain.parser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.github.junrar.Archive
import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.domain.grouping.SeriesGroupingEngine
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.max

data class ComicInfoMeta(
    val series: String? = null,
    val title: String? = null,
    val number: Double? = null,
    val writer: String? = null
)

/**
 * Unified high-throughput random-access comic & page-bitmap reader.
 * Supports CBZ, ZIP, CBR, RAR, CB7, 7Z, CBT, TAR, IMAGE_FOLDER, EPUB_COMIC, MOBI_COMIC (Kindle Manga!), and PDF.
 */
interface ComicPageSource : Closeable {
    val pageCount: Int
    val pageTitles: List<String>
    fun renderPage(index: Int, maxDimension: Int = 1800, trimBorders: Boolean = false): Bitmap?
}

object ComicArchiveFactory {

    fun open(file: File, format: BookFormat): ComicPageSource {
        return when (format) {
            BookFormat.CBZ, BookFormat.ZIP -> ZipComicPageSource(file)
            BookFormat.EPUB_COMIC, BookFormat.EPUB -> EpubImageComicPageSource(file)
            BookFormat.MOBI_COMIC, BookFormat.MOBI, BookFormat.AZW3 -> MobiComicPageSource(file)
            BookFormat.CBR, BookFormat.RAR -> RarComicPageSource(file)
            BookFormat.CB7, BookFormat.SEVEN_Z -> SevenZComicPageSource(file)
            BookFormat.CBT, BookFormat.TAR -> TarComicPageSource(file)
            BookFormat.IMAGE_FOLDER -> FolderComicPageSource(file)
            BookFormat.PDF -> PdfComicPageSource(file)
            else -> throw IllegalArgumentException("Unsupported bitmap page format: $format")
        }
    }

    fun extractComicInfoFromZip(file: File): ComicInfoMeta? {
        return runCatching {
            openZipWithCharsetFallback(file).use { zip ->
                val entries = zip.entries
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && entry.name.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true)) {
                        val xml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                        val series = doc.selectFirst("Series")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                        val title = doc.selectFirst("Title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                        val numStr = doc.selectFirst("Number")?.text()?.trim()
                            ?: doc.selectFirst("Volume")?.text()?.trim()
                        val number = numStr?.toDoubleOrNull()
                        val writer = doc.selectFirst("Writer")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                        return ComicInfoMeta(series = series, title = title, number = number, writer = writer)
                    }
                }
                null
            }
        }.getOrNull()
    }

    internal fun openZipWithCharsetFallback(file: File): ZipFile {
        return try {
            val utf8Zip = ZipFile.builder().setFile(file).setCharset("UTF-8").get()
            val sampleHasReplacement = utf8Zip.entries.asSequence().take(15).any { it.name.contains('\uFFFD') }
            if (sampleHasReplacement) {
                utf8Zip.close()
                ZipFile.builder().setFile(file).setCharset("GBK").get()
            } else {
                utf8Zip
            }
        } catch (_: Exception) {
            ZipFile.builder().setFile(file).setCharset("GBK").get()
        }
    }

    /**
     * Fast RGB_565 bitmap decoder: cuts memory footprint by 50% and doubles GPU texture upload speed
     * for 120Hz silky-smooth manga paging!
     */
    internal fun decodeSampledBitmap(bytes: ByteArray, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val longest = max(bounds.outWidth, bounds.outHeight)
        while (longest / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            // RGB_565 halves RAM usage & texture upload latency for opaque comic images
            inPreferredConfig = if (bounds.outMimeType == "image/png") {
                Bitmap.Config.ARGB_8888
            } else {
                Bitmap.Config.RGB_565
            }
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        return if (trimBorders) trimUniformBorders(raw) else raw
    }

    fun trimUniformBorders(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 60 || h < 60) return src

        val bgCorner = src.getPixel(2, 2)
        val bgR = Color.red(bgCorner)
        val bgG = Color.green(bgCorner)
        val bgB = Color.blue(bgCorner)
        val isNearWhite = bgR > 230 && bgG > 230 && bgB > 230
        val isNearBlack = bgR < 25 && bgG < 25 && bgB < 25
        if (!isNearWhite && !isNearBlack) return src

        val tolerance = 24
        fun isMarginPixel(px: Int): Boolean {
            return abs(Color.red(px) - bgR) <= tolerance &&
                abs(Color.green(px) - bgG) <= tolerance &&
                abs(Color.blue(px) - bgB) <= tolerance
        }

        val maxTrimX = (w * 0.16f).toInt()
        val maxTrimY = (h * 0.16f).toInt()
        val stepX = (w / 40).coerceAtLeast(2)
        val stepY = (h / 40).coerceAtLeast(2)

        var top = 0
        while (top < maxTrimY) {
            var allMargin = true
            var x = 4
            while (x < w - 4) {
                if (!isMarginPixel(src.getPixel(x, top))) {
                    allMargin = false
                    break
                }
                x += stepX
            }
            if (!allMargin) break
            top += 2
        }

        var bottom = h - 1
        while (h - 1 - bottom < maxTrimY) {
            var allMargin = true
            var x = 4
            while (x < w - 4) {
                if (!isMarginPixel(src.getPixel(x, bottom))) {
                    allMargin = false
                    break
                }
                x += stepX
            }
            if (!allMargin) break
            bottom -= 2
        }

        var left = 0
        while (left < maxTrimX) {
            var allMargin = true
            var y = top
            while (y <= bottom) {
                if (!isMarginPixel(src.getPixel(left, y))) {
                    allMargin = false
                    break
                }
                y += stepY
            }
            if (!allMargin) break
            left += 2
        }

        var right = w - 1
        while (w - 1 - right < maxTrimX) {
            var allMargin = true
            var y = top
            while (y <= bottom) {
                if (!isMarginPixel(src.getPixel(right, y))) {
                    allMargin = false
                    break
                }
                y += stepY
            }
            if (!allMargin) break
            right -= 2
        }

        val newW = right - left + 1
        val newH = bottom - top + 1
        if (newW >= w - 8 && newH >= h - 8) return src
        if (newW < w / 2 || newH < h / 2) return src

        return runCatching {
            val cropped = Bitmap.createBitmap(src, left, top, newW, newH)
            if (cropped != src) src.recycle()
            cropped
        }.getOrDefault(src)
    }
}

/**
 * Lock-free concurrent MOBI/AZW3 Comic reader!
 * Opens its own lightweight RandomAccessFile handle per page read so preloading adjacent pages
 * never blocks the currently displayed page!
 */
private class MobiComicPageSource(private val file: File) : ComicPageSource {
    private val inspection = MobiArchiveInspector.inspect(file)
    private val pageRecords: List<Int> = inspection.comicPageRecordIndices

    override val pageCount: Int get() = pageRecords.size
    override val pageTitles: List<String> get() = List(pageRecords.size) { "第 ${it + 1} 页" }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in pageRecords.indices) return null
        val recIdx = pageRecords[index]
        val bytes = MobiArchiveInspector.readSingleRecord(file, inspection.recordOffsets, recIdx)
        return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
    }

    override fun close() = Unit
}

private class ZipComicPageSource(file: File) : ComicPageSource {
    private val zipFile: ZipFile = ComicArchiveFactory.openZipWithCharsetFallback(file)
    private val imageEntryNames: List<String> = zipFile.entries.asSequence()
        .filter { !it.isDirectory && BookFormat.isImageFileName(it.name) }
        .map { it.name }
        .sortedWith(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR)
        .toList()

    override val pageCount: Int get() = imageEntryNames.size
    override val pageTitles: List<String> get() = imageEntryNames.map { it.substringAfterLast('/') }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in imageEntryNames.indices) return null
        val bytes = synchronized(zipFile) {
            val entry = zipFile.getEntry(imageEntryNames[index]) ?: return null
            zipFile.getInputStream(entry).use { it.readBytes() }
        }
        // Bitmap decoding runs OUTSIDE the zipFile lock for parallel multi-core decoding!
        return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
    }

    override fun close() {
        runCatching { zipFile.close() }
    }
}

private class EpubImageComicPageSource(file: File) : ComicPageSource {
    private val zipFile: ZipFile = ComicArchiveFactory.openZipWithCharsetFallback(file)
    private val orderedImageEntries: List<String>

    init {
        val spineImages = EbookFormatParser.extractOrderedComicImagesFromEpub(zipFile)
        orderedImageEntries = if (spineImages.isNotEmpty()) {
            spineImages
        } else {
            zipFile.entries.asSequence()
                .filter { !it.isDirectory && BookFormat.isImageFileName(it.name) }
                .map { it.name }
                .sortedWith(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR)
                .toList()
        }
    }

    override val pageCount: Int get() = orderedImageEntries.size
    override val pageTitles: List<String> get() = orderedImageEntries.mapIndexed { idx, _ -> "第 ${idx + 1} 页" }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in orderedImageEntries.indices) return null
        val bytes = synchronized(zipFile) {
            val entry = zipFile.getEntry(orderedImageEntries[index]) ?: return null
            zipFile.getInputStream(entry).use { it.readBytes() }
        }
        return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
    }

    override fun close() {
        runCatching { zipFile.close() }
    }
}

private class FolderComicPageSource(folder: File) : ComicPageSource {
    private val imageFiles: List<File> = folder.listFiles()
        ?.filter { it.isFile && BookFormat.isImageFileName(it.name) }
        ?.sortedWith { a, b -> SeriesGroupingEngine.compareNatural(a.name, b.name) }
        ?: emptyList()

    override val pageCount: Int get() = imageFiles.size
    override val pageTitles: List<String> get() = imageFiles.map { it.name }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in imageFiles.indices) return null
        val bytes = runCatching { imageFiles[index].readBytes() }.getOrNull() ?: return null
        return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
    }

    override fun close() = Unit
}

private class RarComicPageSource(file: File) : ComicPageSource {
    private val archive: Archive = Archive(file)
    private val headers = archive.fileHeaders
        .filter { !it.isDirectory && BookFormat.isImageFileName(it.fileName.replace('\\', '/')) }
        .sortedWith { a, b ->
            SeriesGroupingEngine.compareNatural(
                a.fileName.replace('\\', '/'),
                b.fileName.replace('\\', '/')
            )
        }

    override val pageCount: Int get() = headers.size
    override val pageTitles: List<String> get() = headers.map { it.fileName.replace('\\', '/').substringAfterLast('/') }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in headers.indices) return null
        val bytes = synchronized(archive) {
            val out = ByteArrayOutputStream()
            archive.extractFile(headers[index], out)
            out.toByteArray()
        }
        return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
    }

    override fun close() {
        runCatching { archive.close() }
    }
}

private class SevenZComicPageSource(private val file: File) : ComicPageSource {
    private val entryNames: List<String>

    init {
        val names = mutableListOf<String>()
        SevenZFile.builder().setFile(file).get().use { sz ->
            for (entry in sz.entries) {
                if (!entry.isDirectory && BookFormat.isImageFileName(entry.name)) {
                    names += entry.name
                }
            }
        }
        entryNames = names.sortedWith(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR)
    }

    override val pageCount: Int get() = entryNames.size
    override val pageTitles: List<String> get() = entryNames.map { it.substringAfterLast('/') }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in entryNames.indices) return null
        val target = entryNames[index]
        SevenZFile.builder().setFile(file).get().use { sz ->
            var entry = sz.nextEntry
            while (entry != null) {
                if (entry.name == target) {
                    val size = entry.size.toInt().coerceAtLeast(0)
                    val buffer = ByteArray(size)
                    var offset = 0
                    while (offset < size) {
                        val read = sz.read(buffer, offset, size - offset)
                        if (read <= 0) break
                        offset += read
                    }
                    return ComicArchiveFactory.decodeSampledBitmap(buffer, maxDimension, trimBorders)
                }
                entry = sz.nextEntry
            }
        }
        return null
    }

    override fun close() = Unit
}

private class TarComicPageSource(private val file: File) : ComicPageSource {
    private val entryNames: List<String>

    init {
        val names = mutableListOf<String>()
        TarArchiveInputStream(BufferedInputStream(FileInputStream(file))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && BookFormat.isImageFileName(entry.name)) {
                    names += entry.name
                }
                entry = tar.nextEntry
            }
        }
        entryNames = names.sortedWith(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR)
    }

    override val pageCount: Int get() = entryNames.size
    override val pageTitles: List<String> get() = entryNames.map { it.substringAfterLast('/') }

    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index !in entryNames.indices) return null
        val target = entryNames[index]
        TarArchiveInputStream(BufferedInputStream(FileInputStream(file))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (entry.name == target) {
                    val bytes = tar.readBytes()
                    return ComicArchiveFactory.decodeSampledBitmap(bytes, maxDimension, trimBorders)
                }
                entry = tar.nextEntry
            }
        }
        return null
    }

    override fun close() = Unit
}

private class PdfComicPageSource(file: File) : ComicPageSource {
    private val pfd: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(pfd)

    override val pageCount: Int get() = renderer.pageCount
    override val pageTitles: List<String> get() = List(renderer.pageCount) { "第 ${it + 1} 页" }

    @Synchronized
    override fun renderPage(index: Int, maxDimension: Int, trimBorders: Boolean): Bitmap? {
        if (index < 0 || index >= renderer.pageCount) return null
        renderer.openPage(index).use { page ->
            val longest = max(page.width, page.height).coerceAtLeast(1)
            val scale = (maxDimension.toFloat() / longest.toFloat()).coerceIn(0.6f, 2.6f)
            val bmpW = (page.width * scale).toInt().coerceAtLeast(1)
            val bmpH = (page.height * scale).toInt().coerceAtLeast(1)
            // Note: Android PdfRenderer.Page.render REQUIRES ARGB_8888 destination bitmap!
            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return if (trimBorders) ComicArchiveFactory.trimUniformBorders(bitmap) else bitmap
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}
