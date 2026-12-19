package com.inkfolio.reader.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.local.BookmarkEntity
import com.inkfolio.reader.data.model.BookFormat
import com.inkfolio.reader.domain.parser.ComicArchiveFactory
import com.inkfolio.reader.domain.parser.ComicPageSource
import com.inkfolio.reader.domain.parser.EbookChapterPayload
import com.inkfolio.reader.domain.parser.EbookFormatParser
import com.inkfolio.reader.domain.parser.EbookTocEntry
import com.inkfolio.reader.domain.parser.LazyEbookSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ReaderUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val currentBook: BookEntity? = null,
    val seriesTitle: String? = null,
    val siblingVolumes: List<BookEntity> = emptyList(),
    val isComicEngine: Boolean = true,
    val comicSource: ComicPageSource? = null,
    val ebookToc: List<EbookTocEntry> = emptyList(),
    val activeChapter: EbookChapterPayload? = null,
    val currentPosition: Int = 0,
    val currentOffsetPermille: Int = 0,
    val ebookSubPage: Int = 1,
    val ebookTotalSubPages: Int = 1,
    val totalUnits: Int = 1,
    val externalJumpSignal: Int? = null,
    val toastHint: String? = null
) {
    val currentVolumeOrderIndex: Int
        get() = siblingVolumes.indexOfFirst { it.id == currentBook?.id }

    val prevVolume: BookEntity?
        get() {
            val idx = currentVolumeOrderIndex
            return if (idx > 0) siblingVolumes[idx - 1] else null
        }

    val nextVolume: BookEntity?
        get() {
            val idx = currentVolumeOrderIndex
            return if (idx >= 0 && idx + 1 < siblingVolumes.size) siblingVolumes[idx + 1] else null
        }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val container: AppContainer,
    initialBookId: Long
) : ViewModel() {

    private val repo = container.libraryRepository
    val prefsRepo = container.preferencesRepository

    val preferences = prefsRepo.preferencesFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.inkfolio.reader.data.repository.UserPreferences()
    )

    private val _activeBookId = MutableStateFlow(initialBookId)
    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val bookmarks: StateFlow<List<BookmarkEntity>> = _activeBookId
        .flatMapLatest { id -> if (id > 0) repo.observeBookmarks(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bitmapCache = ComicBitmapMemoryCache()
    private var activeComicSource: ComicPageSource? = null
    private var activeEbookSource: LazyEbookSource? = null
    private var loadJob: Job? = null
    private var chapterJob: Job? = null
    private var readingTimerJob: Job? = null

    init {
        openVolume(initialBookId)
        startReadingSessionTimer()
    }

    private fun startReadingSessionTimer() {
        readingTimerJob?.cancel()
        readingTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val state = _uiState.value
                val book = state.currentBook
                if (!state.isLoading && book != null) {
                    repo.updateReadingProgress(
                        bookId = book.id,
                        currentPosition = state.currentPosition,
                        totalUnits = state.totalUnits,
                        currentOffset = state.currentOffsetPermille,
                        addedReadingSeconds = 15L
                    )
                }
            }
        }
    }

    fun openVolume(bookId: Long, startFromEnd: Boolean = false, forceStartFromBeginning: Boolean = false) {
        loadJob?.cancel()
        chapterJob?.cancel()
        loadJob = viewModelScope.launch {
            _activeBookId.value = bookId
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                errorMessage = null,
                externalJumpSignal = null
            )

            val book = repo.getBookById(bookId)
            if (book == null) {
                _uiState.value = _uiState.value.copy(isLoading = false, errorMessage = "未找到该图书记录")
                return@launch
            }

            val file = File(book.filePath)
            if (!file.exists()) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    currentBook = book,
                    errorMessage = "本地文件不存在或已被移动：\n${book.filePath}"
                )
                return@launch
            }

            val siblings = if (book.seriesId != null) {
                repo.getSortedBooksInSeries(book.seriesId)
            } else {
                listOf(book)
            }
            val seriesName = book.seriesId?.let { id ->
                container.database.libraryDao().getSeriesById(id)?.title
            }

            // Auto-detect on open if an old MOBI/EPUB comic hadn't been remapped yet!
            var format = runCatching { BookFormat.valueOf(book.format) }.getOrDefault(BookFormat.CBZ)
            if (format == BookFormat.MOBI || format == BookFormat.AZW3 || format == BookFormat.EPUB) {
                val quickCheck = withContext(Dispatchers.IO) {
                    com.inkfolio.reader.domain.parser.ContentClassifier.classify(file)
                }
                if (quickCheck.resolvedFormat != format) {
                    format = quickCheck.resolvedFormat
                    container.database.libraryDao().updateBook(
                        book.copy(format = format.name, category = quickCheck.category.name)
                    )
                }
            }

            val useBitmapPageEngine = format.usesBitmapPageEngine

            withContext(Dispatchers.IO) {
                activeComicSource?.let { runCatching { it.close() } }
                activeComicSource = null
                activeEbookSource?.let { runCatching { it.close() } }
                activeEbookSource = null
                bitmapCache.clear()

                if (useBitmapPageEngine) {
                    runCatching {
                        val source = ComicArchiveFactory.open(file, format)
                        activeComicSource = source
                        val total = source.pageCount.coerceAtLeast(1)
                        val initPage = when {
                            forceStartFromBeginning -> 0
                            startFromEnd -> (total - 1).coerceAtLeast(0)
                            book.isCompleted && book.currentPosition >= total - 1 -> 0
                            else -> book.currentPosition.coerceIn(0, total - 1)
                        }
                        _uiState.value = ReaderUiState(
                            isLoading = false,
                            currentBook = book,
                            seriesTitle = seriesName,
                            siblingVolumes = siblings,
                            isComicEngine = true,
                            comicSource = source,
                            currentPosition = initPage,
                            totalUnits = total
                        )
                        repo.updateReadingProgress(book.id, initPage, total)
                    }.onFailure { err ->
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            currentBook = book,
                            seriesTitle = seriesName,
                            siblingVolumes = siblings,
                            errorMessage = "打开页面失败：${err.localizedMessage ?: "格式异常"}"
                        )
                    }
                } else {
                    runCatching {
                        val lazySource = EbookFormatParser.openLazySource(file, format)
                        activeEbookSource = lazySource
                        val totalCh = lazySource.chapterCount.coerceAtLeast(1)
                        val initChapter = when {
                            forceStartFromBeginning -> 0
                            startFromEnd -> (totalCh - 1).coerceAtLeast(0)
                            else -> book.currentPosition.coerceIn(0, totalCh - 1)
                        }
                        val initOffset = when {
                            forceStartFromBeginning -> 0
                            startFromEnd -> 995
                            else -> book.currentOffset
                        }
                        val firstPayload = lazySource.loadChapter(initChapter)
                        _uiState.value = ReaderUiState(
                            isLoading = false,
                            currentBook = book,
                            seriesTitle = seriesName,
                            siblingVolumes = siblings,
                            isComicEngine = false,
                            ebookToc = lazySource.toc,
                            activeChapter = firstPayload,
                            currentPosition = initChapter,
                            currentOffsetPermille = initOffset,
                            totalUnits = totalCh
                        )
                        repo.updateReadingProgress(book.id, initChapter, totalCh, initOffset)
                        preloadNeighborChapters(lazySource, initChapter)
                    }.onFailure { err ->
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            currentBook = book,
                            seriesTitle = seriesName,
                            siblingVolumes = siblings,
                            errorMessage = "解析电子书失败：${err.localizedMessage ?: "未知错误"}"
                        )
                    }
                }
            }
        }
    }

    private fun preloadNeighborChapters(source: LazyEbookSource, centerIdx: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            listOf(centerIdx + 1, centerIdx - 1).forEach { idx ->
                if (idx in 0 until source.chapterCount) {
                    runCatching { source.loadChapter(idx) }
                }
            }
        }
    }

    fun onComicPageChanged(pageIndex: Int) {
        val state = _uiState.value
        val book = state.currentBook ?: return
        if (pageIndex == state.currentPosition) return
        _uiState.value = state.copy(currentPosition = pageIndex)
        viewModelScope.launch {
            repo.updateReadingProgress(
                bookId = book.id,
                currentPosition = pageIndex,
                totalUnits = state.totalUnits
            )
        }
    }

    fun jumpToPosition(position: Int, offsetPermille: Int = 0) {
        val state = _uiState.value
        val book = state.currentBook ?: return
        val clamped = position.coerceIn(0, (state.totalUnits - 1).coerceAtLeast(0))

        if (state.isComicEngine) {
            _uiState.value = state.copy(
                currentPosition = clamped,
                currentOffsetPermille = offsetPermille,
                externalJumpSignal = clamped
            )
            viewModelScope.launch {
                repo.updateReadingProgress(book.id, clamped, state.totalUnits, offsetPermille)
            }
        } else {
            val source = activeEbookSource ?: return
            chapterJob?.cancel()
            chapterJob = viewModelScope.launch {
                val payload = withContext(Dispatchers.IO) { source.loadChapter(clamped) }
                _uiState.value = _uiState.value.copy(
                    currentPosition = clamped,
                    currentOffsetPermille = offsetPermille,
                    activeChapter = payload,
                    ebookSubPage = 1
                )
                repo.updateReadingProgress(book.id, clamped, state.totalUnits, offsetPermille)
                preloadNeighborChapters(source, clamped)
            }
        }
    }

    fun onEbookSubPageProgress(subPage: Int, totalSubPages: Int, permille: Int) {
        val state = _uiState.value
        val book = state.currentBook ?: return
        val totalChapters = state.totalUnits.coerceAtLeast(1)
        val overallProgress = ((state.currentPosition.toFloat() + (permille / 1000f)) / totalChapters.toFloat())
            .coerceIn(0f, 1f)

        _uiState.value = state.copy(
            ebookSubPage = subPage,
            ebookTotalSubPages = totalSubPages,
            currentOffsetPermille = permille
        )
        viewModelScope.launch {
            repo.updateReadingProgress(
                bookId = book.id,
                currentPosition = state.currentPosition,
                totalUnits = totalChapters,
                currentOffset = permille,
                explicitProgress = overallProgress
            )
        }
    }

    fun nextEbookChapterOrVolume(autoContinueVolume: Boolean) {
        val state = _uiState.value
        if (state.currentPosition + 1 < state.totalUnits) {
            jumpToPosition(state.currentPosition + 1, offsetPermille = 0)
        } else {
            val nextVol = state.nextVolume
            if (nextVol != null && autoContinueVolume) {
                showToast("正在无缝进入下一册：${nextVol.volumeLabel.ifBlank { nextVol.title }}")
                openVolume(nextVol.id, forceStartFromBeginning = true)
            } else {
                showToast("已读完本册最后一章")
            }
        }
    }

    fun prevEbookChapterOrVolume(jumpToEnd: Boolean, autoContinueVolume: Boolean) {
        val state = _uiState.value
        if (state.currentPosition > 0) {
            jumpToPosition(state.currentPosition - 1, offsetPermille = if (jumpToEnd) 995 else 0)
        } else {
            val prevVol = state.prevVolume
            if (prevVol != null && autoContinueVolume) {
                showToast("已返回上一册：${prevVol.volumeLabel.ifBlank { prevVol.title }}")
                openVolume(prevVol.id, startFromEnd = true)
            } else {
                showToast("已是本册第一章")
            }
        }
    }

    fun switchToNextVolume() {
        val next = _uiState.value.nextVolume ?: return
        showToast("已切换至：${next.volumeLabel.ifBlank { next.title }}")
        openVolume(next.id, forceStartFromBeginning = true)
    }

    fun switchToPrevVolume() {
        val prev = _uiState.value.prevVolume ?: return
        showToast("已切换至：${prev.volumeLabel.ifBlank { prev.title }}")
        openVolume(prev.id, startFromEnd = false, forceStartFromBeginning = true)
    }

    fun addBookmarkAtCurrentPosition() {
        val state = _uiState.value
        val book = state.currentBook ?: return
        val label = if (state.isComicEngine) {
            "第 ${state.currentPosition + 1} 页 / 共 ${state.totalUnits} 页"
        } else {
            val chTitle = state.ebookToc.getOrNull(state.currentPosition)?.title
                ?: "第 ${state.currentPosition + 1} 章"
            "$chTitle (${state.ebookSubPage}/${state.ebookTotalSubPages}页)"
        }
        viewModelScope.launch {
            repo.addBookmark(
                bookId = book.id,
                title = label,
                position = state.currentPosition,
                offset = state.currentOffsetPermille
            )
            showToast("已添加书签：$label")
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { repo.removeBookmark(id) }
    }

    fun clearToast() {
        _uiState.value = _uiState.value.copy(toastHint = null)
    }

    private fun showToast(msg: String) {
        _uiState.value = _uiState.value.copy(toastHint = msg)
    }

    override fun onCleared() {
        super.onCleared()
        readingTimerJob?.cancel()
        activeComicSource?.let { runCatching { it.close() } }
        activeComicSource = null
        activeEbookSource?.let { runCatching { it.close() } }
        activeEbookSource = null
        bitmapCache.clear()
    }

    companion object {
        fun factory(container: AppContainer, bookId: Long): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ReaderViewModel(container, bookId) as T
                }
            }
    }
}
