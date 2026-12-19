package com.inkfolio.reader.domain.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.local.LibraryDao
import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.data.model.MediaCategory
import com.inkfolio.reader.data.repository.LibraryRepository
import com.inkfolio.reader.domain.grouping.SeriesGroupingEngine
import com.inkfolio.reader.domain.parser.ComicArchiveFactory
import com.inkfolio.reader.domain.parser.ContentClassifier
import com.inkfolio.reader.domain.parser.EbookFormatParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

data class DiscoveredCandidate(
    val path: String,
    val fileName: String,
    val title: String,
    val seriesTitle: String,
    val seriesKey: String,
    val volumeLabel: String,
    val volumeIndex: Double,
    val author: String,
    val format: BookFormat,
    val category: MediaCategory,
    val unitCount: Int,
    val fileSize: Long,
    val isLikelyOfficeDoc: Boolean,
    val selected: Boolean
)

data class ScanProgressState(
    val isScanning: Boolean = false,
    val isImporting: Boolean = false,
    val scannedFilesCount: Int = 0,
    val discoveredCandidates: List<DiscoveredCandidate> = emptyList(),
    val importedBooksCount: Int = 0,
    val mergedSeriesCount: Int = 0,
    val currentPathHint: String = "",
    val statusMessage: String = "就绪"
)

class LocalLibraryScanner(
    private val context: Context,
    private val dao: LibraryDao,
    private val repository: LibraryRepository
) {
    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    private val coversDir: File by lazy {
        File(context.filesDir, "covers").apply { mkdirs() }
    }

    private val importedFilesDir: File by lazy {
        File(context.filesDir, "imported_books").apply { mkdirs() }
    }

    private val ignoredDirectoryNames = setOf(
        "android", ".thumbnails", ".cache", "cache", "code_cache", ".git",
        ".trash", "temp", "tmp", "lost+found", "dcim", "alarms", "notifications",
        "ringtones", "movies", "music", "podcasts", "audiobooks", "stickers", "emoji"
    )

    private val ignoredPathFragments = listOf(
        "/Android/data",
        "/Android/obb",
        "/tencent/MicroMsg/image2",
        "/Pictures/WeiXin",
        "/Pictures/Screenshots"
    )

    /**
     * Phase 1: Scan storage and present discovered books/comics for user selection!
     * Already-imported books are skipped; non-book mod/driver zips are automatically filtered out;
     * suspected small office documents default to unselected!
     */
    suspend fun scanForCandidates(
        minFileSizeKb: Int = 15,
        scanImageFoldersAsComic: Boolean = true,
        customRoots: List<File>? = null
    ) = withContext(Dispatchers.IO) {
        if (_scanState.value.isScanning || _scanState.value.isImporting) return@withContext

        _scanState.value = ScanProgressState(
            isScanning = true,
            statusMessage = "正在高速检索本地漫画与电子书..."
        )

        try {
            val existingPaths = dao.getAllBookPaths().toHashSet()
            val roots = customRoots ?: buildDefaultScanRoots()
            var scannedCount = 0
            var alreadyOnShelfSkipped = 0
            val discovered = ArrayList<DiscoveredCandidate>()

            fun updateLiveStatus(hint: String) {
                if (scannedCount % 15 == 0) {
                    _scanState.value = _scanState.value.copy(
                        scannedFilesCount = scannedCount,
                        currentPathHint = hint,
                        statusMessage = "已检索 $scannedCount 项 · 待选新书 ${discovered.size} 册"
                    )
                }
            }

            fun inspectCandidate(file: File, minKb: Int) {
                if (file.absolutePath in existingPaths) {
                    alreadyOnShelfSkipped++
                    return
                }
                val sizeBytes = if (file.isDirectory) {
                    file.listFiles()?.sumOf { it.length() } ?: 0L
                } else {
                    file.length()
                }
                if (!file.isDirectory && sizeBytes < minKb * 1024L) return

                val cls = ContentClassifier.classify(file)
                if (!cls.isValidBookOrComic) return

                val naming = SeriesGroupingEngine.parseBookNaming(
                    file = file,
                    metaSeries = cls.metaSeries,
                    metaVolumeIndex = cls.metaVolumeIndex,
                    metaTitle = cls.metaTitle
                )

                discovered += DiscoveredCandidate(
                    path = file.absolutePath,
                    fileName = file.name,
                    title = naming.cleanTitle,
                    seriesTitle = naming.seriesTitle,
                    seriesKey = naming.seriesKey,
                    volumeLabel = naming.volumeLabel,
                    volumeIndex = naming.volumeIndex,
                    author = cls.metaAuthor.orEmpty(),
                    format = cls.resolvedFormat,
                    category = cls.category,
                    unitCount = cls.unitCount,
                    fileSize = sizeBytes,
                    isLikelyOfficeDoc = cls.isLikelyOfficeDoc,
                    selected = !cls.isLikelyOfficeDoc
                )
            }

            fun walkDirectory(dir: File, depth: Int) {
                if (depth > 9 || !dir.exists() || !dir.canRead()) return
                val dirNameLower = dir.name.lowercase(Locale.ROOT)
                if (depth > 0 && (dir.name.startsWith(".") || dirNameLower in ignoredDirectoryNames)) return
                val absPath = dir.absolutePath
                if (ignoredPathFragments.any { absPath.contains(it, ignoreCase = true) }) return

                val children = dir.listFiles() ?: return
                val childFiles = ArrayList<File>()
                val childDirs = ArrayList<File>()
                for (child in children) {
                    if (child.isDirectory) childDirs += child else if (child.isFile) childFiles += child
                }

                if (scanImageFoldersAsComic && depth >= 1 && dir != coversDir && dir != importedFilesDir) {
                    val imageFiles = childFiles.filter { BookFormat.isImageFileName(it.name) }
                    val hasBookArchives = childFiles.any {
                        it.extension.lowercase(Locale.ROOT) in BookFormat.ALL_SUPPORTED_FILE_EXTENSIONS
                    }
                    if (imageFiles.size >= 3 && !hasBookArchives && childDirs.isEmpty()) {
                        scannedCount++
                        updateLiveStatus(dir.name)
                        inspectCandidate(dir, minKb = 0)
                        return
                    }
                }

                for (file in childFiles) {
                    scannedCount++
                    val ext = file.extension.lowercase(Locale.ROOT)
                    if (ext in BookFormat.ALL_SUPPORTED_FILE_EXTENSIONS) {
                        updateLiveStatus(file.name)
                        inspectCandidate(file, minFileSizeKb)
                    } else if (scannedCount % 50 == 0) {
                        updateLiveStatus(dir.name)
                    }
                }

                for (subDir in childDirs) {
                    walkDirectory(subDir, depth + 1)
                }
            }

            for (root in roots.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }) {
                walkDirectory(root, depth = 0)
            }

            // Sort candidates: valid comics & ebooks first grouped cleanly by seriesKey & volumeIndex, office docs at bottom
            val sortedCandidates = discovered.sortedWith(
                compareBy<DiscoveredCandidate> { it.isLikelyOfficeDoc }
                    .thenBy { it.category.ordinal }
                    .thenBy(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR) { it.seriesTitle }
                    .thenBy { it.volumeIndex }
                    .thenBy(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR) { it.fileName }
            )

            val comicCnt = sortedCandidates.count { it.category == MediaCategory.COMIC }
            val ebookCnt = sortedCandidates.count { it.category == MediaCategory.EBOOK }
            val msg = if (sortedCandidates.isEmpty()) {
                if (alreadyOnShelfSkipped > 0) {
                    "扫描完成：发现的 $alreadyOnShelfSkipped 册图书已全部在书架中，无新增文件"
                } else {
                    "扫描完成：未发现新图书文件"
                }
            } else {
                "发现 ${sortedCandidates.size} 册可导入新书（漫画 $comicCnt · 电子书 $ebookCnt），请勾选后导入"
            }

            _scanState.value = ScanProgressState(
                isScanning = false,
                scannedFilesCount = scannedCount,
                discoveredCandidates = sortedCandidates,
                statusMessage = msg
            )
        } catch (e: Exception) {
            _scanState.value = _scanState.value.copy(
                isScanning = false,
                statusMessage = "扫描结束：${e.localizedMessage ?: "已完成"}"
            )
        }
    }

    // Candidate selection controls for user picking UI
    fun toggleCandidateSelection(path: String) {
        _scanState.value = _scanState.value.copy(
            discoveredCandidates = _scanState.value.discoveredCandidates.map {
                if (it.path == path) it.copy(selected = !it.selected) else it
            }
        )
    }

    fun toggleGroupSelection(paths: Set<String>, targetSelected: Boolean) {
        _scanState.value = _scanState.value.copy(
            discoveredCandidates = _scanState.value.discoveredCandidates.map {
                if (it.path in paths) it.copy(selected = targetSelected) else it
            }
        )
    }

    fun batchSelectByFilter(mode: String) {
        _scanState.value = _scanState.value.copy(
            discoveredCandidates = _scanState.value.discoveredCandidates.map { c ->
                val sel = when (mode) {
                    "ALL" -> true
                    "NONE" -> false
                    "COMIC" -> c.category == MediaCategory.COMIC
                    "EBOOK" -> c.category == MediaCategory.EBOOK && !c.isLikelyOfficeDoc
                    else -> c.selected
                }
                c.copy(selected = sel)
            }
        )
    }

    fun flipCandidateCategory(path: String) {
        _scanState.value = _scanState.value.copy(
            discoveredCandidates = _scanState.value.discoveredCandidates.map { c ->
                if (c.path == path) {
                    val newCat = if (c.category == MediaCategory.COMIC) MediaCategory.EBOOK else MediaCategory.COMIC
                    val newFmt = when {
                        newCat == MediaCategory.COMIC && c.format == BookFormat.EPUB -> BookFormat.EPUB_COMIC
                        newCat == MediaCategory.EBOOK && c.format == BookFormat.EPUB_COMIC -> BookFormat.EPUB
                        newCat == MediaCategory.COMIC && (c.format == BookFormat.MOBI || c.format == BookFormat.AZW3) -> BookFormat.MOBI_COMIC
                        newCat == MediaCategory.EBOOK && c.format == BookFormat.MOBI_COMIC -> BookFormat.MOBI
                        else -> c.format
                    }
                    c.copy(category = newCat, format = newFmt, selected = true)
                } else c
            }
        )
    }

    /**
     * Phase 2: Import ONLY user-selected candidates into Room DB, extract covers, and auto-group folders!
     */
    suspend fun confirmImportSelectedCandidates(): Int = withContext(Dispatchers.IO) {
        val currentList = _scanState.value.discoveredCandidates
        val chosen = currentList.filter { it.selected }
        if (chosen.isEmpty()) return@withContext 0

        _scanState.value = _scanState.value.copy(
            isImporting = true,
            importedBooksCount = 0,
            statusMessage = "正在导入所选 ${chosen.size} 册图书并生成书封..."
        )

        var imported = 0
        for ((idx, candidate) in chosen.withIndex()) {
            val file = File(candidate.path)
            if (file.exists()) {
                val coverPath = extractOrGenerateCover(file, candidate)
                dao.insertBook(
                    BookEntity(
                        filePath = candidate.path,
                        fileName = candidate.fileName,
                        title = candidate.title,
                        volumeLabel = candidate.volumeLabel,
                        volumeIndex = candidate.volumeIndex,
                        seriesCandidateKey = candidate.seriesKey,
                        seriesCandidateTitle = candidate.seriesTitle,
                        author = candidate.author,
                        format = candidate.format.name,
                        category = candidate.category.name,
                        fileSize = candidate.fileSize,
                        lastModified = file.lastModified(),
                        coverPath = coverPath,
                        totalUnits = candidate.unitCount.coerceAtLeast(1)
                    )
                )
                imported++
            }
            if (idx % 5 == 0 || idx == chosen.lastIndex) {
                _scanState.value = _scanState.value.copy(
                    importedBooksCount = imported,
                    currentPathHint = candidate.title,
                    statusMessage = "正在导入 ($imported/${chosen.size})：${candidate.title}"
                )
            }
        }

        val mergedFolders = repository.recomputeAutoSeriesGrouping()
        val remainingUnselected = currentList.filter { !it.selected }

        _scanState.value = _scanState.value.copy(
            isImporting = false,
            discoveredCandidates = remainingUnselected,
            importedBooksCount = imported,
            mergedSeriesCount = mergedFolders,
            currentPathHint = "",
            statusMessage = "已成功导入 $imported 册图书，自动合并为 $mergedFolders 个多册合集"
        )
        imported
    }

    /**
     * Direct import for explicit user-picked SAF files or Demo generator.
     */
    suspend fun importFilesDirectly(files: List<File>): Int = withContext(Dispatchers.IO) {
        var imported = 0
        for (file in files) {
            if (!file.exists()) continue
            val cls = ContentClassifier.classify(file)
            if (!cls.isValidBookOrComic) continue
            val naming = SeriesGroupingEngine.parseBookNaming(
                file = file,
                metaSeries = cls.metaSeries,
                metaVolumeIndex = cls.metaVolumeIndex,
                metaTitle = cls.metaTitle
            )
            val candidate = DiscoveredCandidate(
                path = file.absolutePath,
                fileName = file.name,
                title = naming.cleanTitle,
                seriesTitle = naming.seriesTitle,
                seriesKey = naming.seriesKey,
                volumeLabel = naming.volumeLabel,
                volumeIndex = naming.volumeIndex,
                author = cls.metaAuthor.orEmpty(),
                format = cls.resolvedFormat,
                category = cls.category,
                unitCount = cls.unitCount,
                fileSize = if (file.isDirectory) file.listFiles()?.sumOf { it.length() } ?: 0L else file.length(),
                isLikelyOfficeDoc = false,
                selected = true
            )
            val coverPath = extractOrGenerateCover(file, candidate)
            dao.insertBook(
                BookEntity(
                    filePath = candidate.path,
                    fileName = candidate.fileName,
                    title = candidate.title,
                    volumeLabel = candidate.volumeLabel,
                    volumeIndex = candidate.volumeIndex,
                    seriesCandidateKey = candidate.seriesKey,
                    seriesCandidateTitle = candidate.seriesTitle,
                    author = candidate.author,
                    format = candidate.format.name,
                    category = candidate.category.name,
                    fileSize = candidate.fileSize,
                    lastModified = file.lastModified(),
                    coverPath = coverPath,
                    totalUnits = candidate.unitCount.coerceAtLeast(1)
                )
            )
            imported++
        }
        val merged = repository.recomputeAutoSeriesGrouping()
        _scanState.value = _scanState.value.copy(
            importedBooksCount = imported,
            mergedSeriesCount = merged,
            statusMessage = "已导入 $imported 册图书，当前共 $merged 个多册合集"
        )
        imported
    }

    suspend fun importFromSafUris(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext 0
        val copiedFiles = ArrayList<File>()
        for (uri in uris) {
            runCatching {
                val displayName = queryUriDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.epub"
                val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext in BookFormat.ALL_SUPPORTED_FILE_EXTENSIONS) {
                    val destFile = File(importedFilesDir, displayName)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (destFile.exists()) copiedFiles += destFile
                }
            }
        }
        importFilesDirectly(copiedFiles)
    }

    private fun buildDefaultScanRoots(): List<File> {
        val roots = mutableListOf<File>()
        val extRoot = Environment.getExternalStorageDirectory()
        if (extRoot != null && extRoot.exists() && extRoot.canRead()) {
            roots += extRoot
        } else {
            listOf(
                Environment.DIRECTORY_DOWNLOADS,
                Environment.DIRECTORY_DOCUMENTS
            ).forEach { type ->
                Environment.getExternalStoragePublicDirectory(type)?.takeIf { it.exists() }?.let { roots += it }
            }
        }
        roots += importedFilesDir
        File(context.filesDir, "sample_library").takeIf { it.exists() }?.let { roots += it }
        return roots
    }

    private fun extractOrGenerateCover(file: File, candidate: DiscoveredCandidate): String {
        val hash = MessageDigest.getInstance("MD5")
            .digest(file.absolutePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val cachedCover = File(coversDir, "cov_$hash.webp")
        if (cachedCover.exists() && cachedCover.length() > 100) {
            return cachedCover.absolutePath
        }

        var coverPath: String? = null
        runCatching {
            when {
                candidate.format.usesBitmapPageEngine -> {
                    ComicArchiveFactory.open(file, candidate.format).use { source ->
                        if (source.pageCount > 0) {
                            source.renderPage(0, maxDimension = 480, trimBorders = false)?.let { bmp ->
                                coverPath = saveCoverBitmap(cachedCover, bmp)
                                bmp.recycle()
                            }
                        }
                    }
                }
                else -> {
                    val summary = EbookFormatParser.extractMetadataSummary(file, candidate.format)
                    if (summary.coverBytes != null) {
                        BitmapFactory.decodeByteArray(summary.coverBytes, 0, summary.coverBytes.size)?.let { bmp ->
                            coverPath = saveCoverBitmap(cachedCover, bmp)
                            bmp.recycle()
                        }
                    }
                }
            }
        }

        if (coverPath == null) {
            val generated = generateTypographicCover(
                title = candidate.seriesTitle.ifBlank { candidate.title },
                subtitle = candidate.volumeLabel,
                badge = candidate.format.displayName,
                category = candidate.category
            )
            coverPath = saveCoverBitmap(cachedCover, generated)
            generated.recycle()
        }
        return coverPath!!
    }

    private fun saveCoverBitmap(outFile: File, bmp: Bitmap): String {
        val maxSide = 480f
        val scale = (maxSide / maxOf(bmp.width, bmp.height).coerceAtLeast(1)).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bmp

        FileOutputStream(outFile).use { fos ->
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            scaled.compress(format, 84, fos)
        }
        if (scaled != bmp) scaled.recycle()
        return outFile.absolutePath
    }

    private fun generateTypographicCover(
        title: String,
        subtitle: String,
        badge: String,
        category: MediaCategory
    ): Bitmap {
        val w = 360
        val h = 500
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val palettes = if (category == MediaCategory.COMIC) {
            listOf(
                intArrayOf(0xFF264653.toInt(), 0xFF2A9D8F.toInt()),
                intArrayOf(0xFF5F372B.toInt(), 0xFFC66B3D.toInt()),
                intArrayOf(0xFF2C3E50.toInt(), 0xFF4CA1AF.toInt())
            )
        } else {
            listOf(
                intArrayOf(0xFF2D4A43.toInt(), 0xFF48756A.toInt()),
                intArrayOf(0xFF4A3B32.toInt(), 0xFF7D6352.toInt()),
                intArrayOf(0xFF2E3A59.toInt(), 0xFF516395.toInt())
            )
        }
        val pair = palettes[(title.hashCode() and 0x7FFFFFFF) % palettes.size]
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), pair[0], pair[1], Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        canvas.drawRect(0f, 0f, 26f, h.toFloat(), spinePaint)

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFBF7F0.toInt() }
        canvas.drawRoundRect(RectF(48f, 54f, w - 34f, 330f), 10f, 10f, framePaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1F2421.toInt()
            textSize = 32f
            isFakeBoldText = true
        }
        title.chunked(7).take(4).forEachIndexed { idx, line ->
            canvas.drawText(line, 68f, 118f + idx * 44f, titlePaint)
        }

        if (subtitle.isNotBlank() && subtitle != "全一册") {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFA45A2A.toInt()
                textSize = 23f
                isFakeBoldText = true
            }
            canvas.drawText(subtitle.take(11), 68f, 304f, subPaint)
        }

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 20f
        }
        canvas.drawText("${category.label} · $badge", 50f, h - 38f, badgePaint)
        return bmp
    }

    private fun queryUriDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}
