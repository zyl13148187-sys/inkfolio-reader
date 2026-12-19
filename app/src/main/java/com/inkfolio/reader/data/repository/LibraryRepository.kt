package com.inkfolio.reader.data.repository

import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.local.BookmarkEntity
import com.inkfolio.reader.data.local.LibraryDao
import com.inkfolio.reader.data.local.SeriesEntity
import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.data.model.MediaCategory
import com.inkfolio.reader.domain.grouping.SeriesGroupingEngine
import com.inkfolio.reader.domain.parser.ContentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed interface ShelfItem {
    val uniqueKey: String
    val displayTitle: String
    val category: String
    val coverPath: String?
    val isPinned: Boolean
    val sortTimestamp: Long
    val progressPercent: Float

    data class SeriesFolder(
        val series: SeriesEntity,
        val books: List<BookEntity>,
        val activeBook: BookEntity
    ) : ShelfItem {
        override val uniqueKey: String get() = "series_${series.id}"
        override val displayTitle: String get() = series.title
        override val category: String get() = series.category
        override val coverPath: String? get() = series.coverPath
        override val isPinned: Boolean get() = series.isPinned
        override val sortTimestamp: Long
            get() = maxOf(series.lastReadAt, books.maxOfOrNull { maxOf(it.lastReadAt, it.addedAt) } ?: 0L)
        override val progressPercent: Float
            get() = if (books.isEmpty()) 0f else books.map { it.progressPercent }.average().toFloat()

        val secondaryCoverPaths: List<String?>
            get() = books.drop(1).take(2).map { it.coverPath }
    }

    data class SingleBook(
        val book: BookEntity
    ) : ShelfItem {
        override val uniqueKey: String get() = "book_${book.id}"
        override val displayTitle: String get() = book.title
        override val category: String get() = book.category
        override val coverPath: String? get() = book.coverPath
        override val isPinned: Boolean get() = book.isPinned
        override val sortTimestamp: Long get() = maxOf(book.lastReadAt, book.addedAt)
        override val progressPercent: Float get() = book.progressPercent
    }
}

class LibraryRepository(private val dao: LibraryDao) {

    private val bookVolumeComparator = Comparator<BookEntity> { a, b ->
        val volCmp = a.volumeIndex.compareTo(b.volumeIndex)
        if (volCmp != 0) {
            volCmp
        } else {
            SeriesGroupingEngine.compareNatural(a.fileName, b.fileName)
        }
    }

    val shelfItemsFlow: Flow<List<ShelfItem>> = combine(
        dao.observeAllSeries(),
        dao.observeAllBooks()
    ) { allSeries, allBooks ->
        val seriesMap = allSeries.associateBy { it.id }
        val groupedBySeries = allBooks.filter { it.seriesId != null }.groupBy { it.seriesId!! }
        val result = mutableListOf<ShelfItem>()

        for ((seriesId, rawBooks) in groupedBySeries) {
            val series = seriesMap[seriesId]
            val sortedBooks = rawBooks.sortedWith(bookVolumeComparator)
            if (series != null && (sortedBooks.size >= 2 || series.isManual)) {
                val activeBook = sortedBooks.firstOrNull { it.id == series.lastReadBookId }
                    ?: sortedBooks.firstOrNull { !it.isCompleted && it.progressPercent > 0f }
                    ?: sortedBooks.firstOrNull { !it.isCompleted }
                    ?: sortedBooks.first()
                result += ShelfItem.SeriesFolder(
                    series = series.copy(
                        bookCount = sortedBooks.size,
                        readBookCount = sortedBooks.count { it.isCompleted },
                        coverPath = series.coverPath ?: sortedBooks.firstNotNullOfOrNull { it.coverPath }
                    ),
                    books = sortedBooks,
                    activeBook = activeBook
                )
            } else {
                sortedBooks.forEach { result += ShelfItem.SingleBook(it) }
            }
        }

        allBooks.filter { it.seriesId == null }.forEach { book ->
            result += ShelfItem.SingleBook(book)
        }

        result.sortedWith(
            compareByDescending<ShelfItem> { it.isPinned }
                .thenByDescending { it.sortTimestamp }
                .thenBy(SeriesGroupingEngine.NATURAL_STRING_COMPARATOR) { it.displayTitle }
        )
    }

    val allBooksFlow: Flow<List<BookEntity>> = dao.observeAllBooks()
    val allSeriesFlow: Flow<List<SeriesEntity>> = dao.observeAllSeries()

    fun observeSeriesById(seriesId: Long): Flow<SeriesEntity?> = dao.observeSeriesById(seriesId)

    fun observeSortedBooksInSeries(seriesId: Long): Flow<List<BookEntity>> =
        dao.observeBooksInSeries(seriesId).combine(dao.observeSeriesById(seriesId)) { books, _ ->
            books.sortedWith(bookVolumeComparator)
        }

    suspend fun getSortedBooksInSeries(seriesId: Long): List<BookEntity> =
        dao.getBooksInSeries(seriesId).sortedWith(bookVolumeComparator)

    suspend fun getBookById(bookId: Long): BookEntity? = dao.getBookById(bookId)

    fun observeBookById(bookId: Long): Flow<BookEntity?> = dao.observeBookById(bookId)

    fun observeBookmarks(bookId: Long): Flow<List<BookmarkEntity>> = dao.observeBookmarksForBook(bookId)

    suspend fun addBookmark(bookId: Long, title: String, position: Int, offset: Int = 0, snippet: String = "") {
        dao.insertBookmark(
            BookmarkEntity(
                bookId = bookId,
                title = title,
                position = position,
                offset = offset,
                snippet = snippet
            )
        )
    }

    suspend fun removeBookmark(bookmarkId: Long) {
        dao.deleteBookmark(bookmarkId)
    }

    /**
     * Replace cover image for a standalone book or a multi-volume series folder!
     */
    suspend fun updateBookCover(bookId: Long, newCoverPath: String) {
        val book = dao.getBookById(bookId) ?: return
        dao.updateBook(book.copy(coverPath = newCoverPath))
    }

    suspend fun updateSeriesCover(seriesId: Long, newCoverPath: String) {
        val series = dao.getSeriesById(seriesId) ?: return
        dao.updateSeries(series.copy(coverPath = newCoverPath, updatedAt = System.currentTimeMillis()))
    }

    /**
     * Manually switch category between COMIC (漫画) and EBOOK (电子书) for any book or series!
     * Also adjusts dual-nature formats (EPUB <-> EPUB_COMIC, MOBI/AZW3 <-> MOBI_COMIC) automatically.
     */
    suspend fun switchShelfItemCategory(item: ShelfItem, targetCategory: MediaCategory) {
        when (item) {
            is ShelfItem.SingleBook -> {
                val updated = remapBookToCategory(item.book, targetCategory)
                dao.updateBook(updated)
            }
            is ShelfItem.SeriesFolder -> {
                val updatedBooks = item.books.map { remapBookToCategory(it, targetCategory) }
                dao.updateBooks(updatedBooks)
                dao.updateSeries(
                    item.series.copy(
                        category = targetCategory.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        recomputeAutoSeriesGrouping()
    }

    private fun remapBookToCategory(book: BookEntity, targetCategory: MediaCategory): BookEntity {
        val curFmt = runCatching { BookFormat.valueOf(book.format) }.getOrNull()
        val newFmt = when {
            targetCategory == MediaCategory.COMIC && curFmt == BookFormat.EPUB -> BookFormat.EPUB_COMIC.name
            targetCategory == MediaCategory.EBOOK && curFmt == BookFormat.EPUB_COMIC -> BookFormat.EPUB.name
            targetCategory == MediaCategory.COMIC && (curFmt == BookFormat.MOBI || curFmt == BookFormat.AZW3) -> BookFormat.MOBI_COMIC.name
            targetCategory == MediaCategory.EBOOK && curFmt == BookFormat.MOBI_COMIC -> {
                if (book.fileName.endsWith(".azw3", true)) BookFormat.AZW3.name else BookFormat.MOBI.name
            }
            else -> book.format
        }
        return book.copy(category = targetCategory.name, format = newFmt)
    }

    /**
     * Re-analyze existing books in the database using the new Content-Ratio Classifier & Naming Engine!
     * Automatically fixes previously misclassified MOBI/EPUB comics (like 進擊的巨人 01卷.mobi),
     * text PDFs, and removes non-book game mod/driver .zip archives!
     */
    suspend fun reclassifyAndRegroupExistingLibrary(): Int = withContext(Dispatchers.IO) {
        val allBooks = dao.getAllBooks()
        val toDeleteIds = mutableListOf<Long>()
        val toUpdate = mutableListOf<BookEntity>()

        for (book in allBooks) {
            val file = File(book.filePath)
            if (!file.exists()) {
                toDeleteIds += book.id
                continue
            }
            val cls = ContentClassifier.classify(file)
            if (!cls.isValidBookOrComic) {
                toDeleteIds += book.id
                continue
            }
            val naming = SeriesGroupingEngine.parseBookNaming(
                file = file,
                metaSeries = cls.metaSeries,
                metaVolumeIndex = cls.metaVolumeIndex,
                metaTitle = cls.metaTitle ?: book.title
            )
            toUpdate += book.copy(
                title = naming.cleanTitle,
                volumeLabel = naming.volumeLabel,
                volumeIndex = naming.volumeIndex,
                seriesCandidateKey = naming.seriesKey,
                seriesCandidateTitle = naming.seriesTitle,
                format = cls.resolvedFormat.name,
                category = cls.category.name,
                totalUnits = if (cls.unitCount > 0) cls.unitCount else book.totalUnits
            )
        }

        if (toDeleteIds.isNotEmpty()) {
            dao.deleteBooksByIds(toDeleteIds)
        }
        if (toUpdate.isNotEmpty()) {
            dao.updateBooks(toUpdate)
        }
        // Clear old auto-generated series so clean regrouping rebuilds accurate series titles & categories
        val nonManualSeries = dao.getAllSeries().filter { !it.isManual }
        for (s in nonManualSeries) {
            dao.deleteSeriesById(s.id)
        }
        val remaining = dao.getAllBooks()
        val manualIds = dao.getAllSeries().filter { it.isManual }.map { it.id }.toSet()
        dao.updateBooks(
            remaining.filter { it.seriesId != null && it.seriesId !in manualIds }
                .map { it.copy(seriesId = null) }
        )

        recomputeAutoSeriesGrouping()
    }

    /**
     * Clear all shelf records (without deleting any files on phone storage!) so user can re-pick cleanly.
     */
    suspend fun clearEntireShelfRecords() {
        dao.deleteAllBooks()
        dao.deleteAllSeries()
    }

    suspend fun recomputeAutoSeriesGrouping(): Int {
        val allBooks = dao.getAllBooks()
        val allSeries = dao.getAllSeries()
        val manualSeriesIds = allSeries.filter { it.isManual }.map { it.id }.toSet()

        val eligibleBooks = allBooks.filter { book ->
            !book.isSeriesDetached &&
                book.seriesCandidateKey.isNotBlank() &&
                (book.seriesId == null || book.seriesId !in manualSeriesIds)
        }

        val grouped = eligibleBooks.groupBy { "${it.category}::${it.seriesCandidateKey}" }

        var activeFolderCount = manualSeriesIds.size
        val booksToUpdate = mutableListOf<BookEntity>()

        for ((compositeKey, booksInGroup) in grouped) {
            if (booksInGroup.size >= 2) {
                activeFolderCount++
                val sorted = booksInGroup.sortedWith(bookVolumeComparator)
                val existingSeries = dao.getSeriesByKey(compositeKey)
                val preferredTitle = existingSeries?.title
                    ?: sorted.firstOrNull { it.seriesCandidateTitle.isNotBlank() }?.seriesCandidateTitle
                    ?: sorted.first().title
                val cover = existingSeries?.coverPath ?: sorted.firstNotNullOfOrNull { it.coverPath }
                val latestReadBook = sorted.filter { it.lastReadAt > 0L }.maxByOrNull { it.lastReadAt }

                val seriesId = if (existingSeries == null) {
                    dao.insertSeries(
                        SeriesEntity(
                            seriesKey = compositeKey,
                            title = preferredTitle,
                            coverPath = cover,
                            category = sorted.first().category,
                            isManual = false,
                            bookCount = sorted.size,
                            readBookCount = sorted.count { it.isCompleted },
                            lastReadBookId = latestReadBook?.id ?: sorted.first().id,
                            lastReadAt = latestReadBook?.lastReadAt ?: 0L,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                } else {
                    dao.updateSeries(
                        existingSeries.copy(
                            category = sorted.first().category,
                            coverPath = existingSeries.coverPath ?: cover,
                            bookCount = sorted.size,
                            readBookCount = sorted.count { it.isCompleted },
                            lastReadBookId = latestReadBook?.id ?: existingSeries.lastReadBookId ?: sorted.first().id,
                            lastReadAt = maxOf(existingSeries.lastReadAt, latestReadBook?.lastReadAt ?: 0L),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    existingSeries.id
                }

                sorted.forEach { book ->
                    if (book.seriesId != seriesId) {
                        booksToUpdate += book.copy(seriesId = seriesId)
                    }
                }
            } else {
                val single = booksInGroup.first()
                if (single.seriesId != null && single.seriesId !in manualSeriesIds) {
                    booksToUpdate += single.copy(seriesId = null)
                }
            }
        }

        if (booksToUpdate.isNotEmpty()) {
            dao.updateBooks(booksToUpdate)
        }

        for (manualId in manualSeriesIds) {
            val manualSeries = dao.getSeriesById(manualId) ?: continue
            val books = dao.getBooksInSeries(manualId)
            if (books.isEmpty()) {
                dao.deleteSeriesById(manualId)
            } else {
                dao.updateSeries(
                    manualSeries.copy(
                        bookCount = books.size,
                        readBookCount = books.count { it.isCompleted },
                        coverPath = manualSeries.coverPath ?: books.firstNotNullOfOrNull { it.coverPath }
                    )
                )
            }
        }

        dao.deleteEmptySeries()
        return activeFolderCount
    }

    suspend fun mergeBooksIntoManualSeries(bookIds: List<Long>, folderTitle: String): Long {
        val allBooks = bookIds.mapNotNull { dao.getBookById(it) }
        if (allBooks.isEmpty()) return -1L
        val sorted = allBooks.sortedWith(bookVolumeComparator)
        val key = "manual::${UUID.randomUUID()}"
        val latestRead = sorted.filter { it.lastReadAt > 0L }.maxByOrNull { it.lastReadAt }
        val seriesId = dao.insertSeries(
            SeriesEntity(
                seriesKey = key,
                title = folderTitle.trim().ifBlank { sorted.first().seriesCandidateTitle.ifBlank { sorted.first().title } },
                coverPath = sorted.firstNotNullOfOrNull { it.coverPath },
                category = sorted.first().category,
                isManual = true,
                bookCount = sorted.size,
                readBookCount = sorted.count { it.isCompleted },
                lastReadBookId = latestRead?.id ?: sorted.first().id,
                lastReadAt = latestRead?.lastReadAt ?: 0L
            )
        )
        dao.updateBooks(
            sorted.map { it.copy(seriesId = seriesId, isSeriesDetached = false) }
        )
        dao.deleteEmptySeries()
        return seriesId
    }

    suspend fun renameSeries(seriesId: Long, newTitle: String) {
        val series = dao.getSeriesById(seriesId) ?: return
        dao.updateSeries(
            series.copy(
                title = newTitle.trim().ifBlank { series.title },
                isManual = true,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun detachBookFromSeries(bookId: Long) {
        val book = dao.getBookById(bookId) ?: return
        val oldSeriesId = book.seriesId
        dao.updateBook(book.copy(seriesId = null, isSeriesDetached = true))
        if (oldSeriesId != null) {
            recomputeAutoSeriesGrouping()
        }
    }

    suspend fun dissolveSeries(seriesId: Long) {
        val books = dao.getBooksInSeries(seriesId)
        dao.updateBooks(books.map { it.copy(seriesId = null, isSeriesDetached = true) })
        dao.deleteSeriesById(seriesId)
    }

    suspend fun togglePinItem(item: ShelfItem) {
        when (item) {
            is ShelfItem.SeriesFolder -> {
                dao.updateSeries(item.series.copy(isPinned = !item.series.isPinned))
            }
            is ShelfItem.SingleBook -> {
                dao.updateBook(item.book.copy(isPinned = !item.book.isPinned))
            }
        }
    }

    suspend fun deleteBooksFromLibrary(bookIds: List<Long>) {
        dao.deleteBooksByIds(bookIds)
        recomputeAutoSeriesGrouping()
    }

    suspend fun markBookCompletion(bookId: Long, completed: Boolean) {
        val book = dao.getBookById(bookId) ?: return
        val updated = book.copy(
            isCompleted = completed,
            progressPercent = if (completed) 1f else 0f,
            currentPosition = if (completed) (book.totalUnits - 1).coerceAtLeast(0) else 0
        )
        dao.updateBook(updated)
        book.seriesId?.let { refreshSeriesStats(it, bookId) }
    }

    suspend fun updateReadingProgress(
        bookId: Long,
        currentPosition: Int,
        totalUnits: Int,
        currentOffset: Int = 0,
        explicitProgress: Float? = null,
        addedReadingSeconds: Long = 0L
    ) {
        val book = dao.getBookById(bookId) ?: return
        val safeTotal = if (totalUnits > 0) totalUnits else book.totalUnits.coerceAtLeast(1)
        val safePos = currentPosition.coerceIn(0, (safeTotal - 1).coerceAtLeast(0))
        val computedProgress = explicitProgress?.coerceIn(0f, 1f)
            ?: if (safeTotal <= 1) {
                (currentOffset / 1000f).coerceIn(0.05f, 1f)
            } else {
                ((safePos + 1).toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
            }
        val isDone = computedProgress >= 0.985f || (safeTotal > 1 && safePos >= safeTotal - 1 && currentOffset >= 950)
        val now = System.currentTimeMillis()

        dao.updateBook(
            book.copy(
                currentPosition = safePos,
                totalUnits = safeTotal,
                currentOffset = currentOffset,
                progressPercent = if (isDone) 1f else computedProgress,
                isCompleted = isDone || book.isCompleted,
                readingTimeSeconds = book.readingTimeSeconds + addedReadingSeconds.coerceAtLeast(0L),
                lastReadAt = now
            )
        )
        book.seriesId?.let { refreshSeriesStats(it, bookId, now) }
    }

    private suspend fun refreshSeriesStats(seriesId: Long, activeBookId: Long, timestamp: Long = System.currentTimeMillis()) {
        val series = dao.getSeriesById(seriesId) ?: return
        val books = dao.getBooksInSeries(seriesId)
        dao.updateSeries(
            series.copy(
                bookCount = books.size,
                readBookCount = books.count { it.isCompleted },
                lastReadBookId = activeBookId,
                lastReadAt = maxOf(series.lastReadAt, timestamp),
                updatedAt = timestamp
            )
        )
    }
}
