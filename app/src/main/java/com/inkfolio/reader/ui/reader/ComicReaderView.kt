package com.inkfolio.reader.ui.reader

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.inkfolio.reader.data.repository.ComicReadMode
import com.inkfolio.reader.domain.parser.ComicPageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ComicBitmapMemoryCache {
    // 96 MB LRU memory cache for silky 120Hz pre-rendered pages
    private val cache = object : LruCache<String, Bitmap>(96 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun peekCached(
        bookId: Long,
        pageIndex: Int,
        maxDimension: Int,
        trimBorders: Boolean
    ): Bitmap? {
        val key = "${bookId}_${pageIndex}_${maxDimension}_$trimBorders"
        synchronized(cache) {
            return cache.get(key)?.takeIf { !it.isRecycled }
        }
    }

    suspend fun loadPage(
        source: ComicPageSource,
        bookId: Long,
        pageIndex: Int,
        maxDimension: Int,
        trimBorders: Boolean
    ): Bitmap? {
        peekCached(bookId, pageIndex, maxDimension, trimBorders)?.let { return it }
        val key = "${bookId}_${pageIndex}_${maxDimension}_$trimBorders"
        return withContext(Dispatchers.IO) {
            peekCached(bookId, pageIndex, maxDimension, trimBorders)?.let { return@withContext it }
            val bmp = runCatching { source.renderPage(pageIndex, maxDimension, trimBorders) }.getOrNull()
            if (bmp != null) {
                synchronized(cache) {
                    cache.put(key, bmp)
                }
            }
            bmp
        }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
    }
}

private data class DoublePageSlot(val pages: List<Int>)

private fun buildDoublePageSlots(totalPages: Int, coverSolo: Boolean): List<DoublePageSlot> {
    if (totalPages <= 0) return emptyList()
    val slots = mutableListOf<DoublePageSlot>()
    var idx = 0
    if (coverSolo) {
        slots += DoublePageSlot(listOf(0))
        idx = 1
    }
    while (idx < totalPages) {
        if (idx + 1 < totalPages) {
            slots += DoublePageSlot(listOf(idx, idx + 1))
            idx += 2
        } else {
            slots += DoublePageSlot(listOf(idx))
            idx += 1
        }
    }
    return slots
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComicReaderContent(
    bookId: Long,
    source: ComicPageSource,
    currentPage: Int,
    readMode: ComicReadMode,
    doublePageCoverSolo: Boolean,
    autoTrimBorders: Boolean,
    nightDimAlpha: Float,
    isEInkMode: Boolean,
    autoContinueNextVolume: Boolean,
    nextVolumeTitle: String?,
    prevVolumeTitle: String?,
    bitmapCache: ComicBitmapMemoryCache,
    externalJumpPageSignal: Int?,
    onPageChanged: (Int) -> Unit,
    onCenterTap: () -> Unit,
    onSwitchToNextVolume: () -> Unit,
    onSwitchToPrevVolume: () -> Unit
) {
    val totalPages = source.pageCount.coerceAtLeast(1)
    val coroutineScope = rememberCoroutineScope()

    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val targetDecodeDim = remember(config.screenWidthDp, config.screenHeightDp) {
        val maxScreenPx = with(density) {
            maxOf(config.screenWidthDp.dp.toPx(), config.screenHeightDp.dp.toPx())
        }
        (maxScreenPx * 1.18f).toInt().coerceIn(1360, 2100)
    }

    // Priority staggered preloading: give current page 50ms head-start so background preloads never contend for IO!
    LaunchedEffect(bookId, currentPage, autoTrimBorders, targetDecodeDim) {
        delay(50)
        listOf(currentPage + 1, currentPage + 2, currentPage - 1, currentPage + 3).forEach { neighbor ->
            if (neighbor in 0 until totalPages) {
                bitmapCache.loadPage(source, bookId, neighbor, targetDecodeDim, autoTrimBorders)
            }
        }
    }

    val pagerAnimSpec = remember {
        spring<Float>(stiffness = Spring.StiffnessMediumLow)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1011))
    ) {
        when (readMode) {
            ComicReadMode.WEBTOON -> {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = currentPage.coerceIn(0, totalPages - 1)
                )

                LaunchedEffect(externalJumpPageSignal) {
                    if (externalJumpPageSignal != null && externalJumpPageSignal in 0 until totalPages) {
                        listState.scrollToItem(externalJumpPageSignal)
                    }
                }

                val visiblePage by remember {
                    derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, totalPages - 1) }
                }
                LaunchedEffect(visiblePage) {
                    onPageChanged(visiblePage)
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    when {
                                        offset.y in (h * 0.28f)..(h * 0.72f) -> onCenterTap()
                                        offset.y > h * 0.72f -> {
                                            coroutineScope.launch {
                                                val step = (h * 0.82f)
                                                listState.animateScrollByIfPossible(step, isEInkMode) {
                                                    val target = (listState.firstVisibleItemIndex + 1).coerceAtMost(totalPages - 1)
                                                    listState.scrollToItem(target)
                                                }
                                            }
                                        }
                                        else -> {
                                            coroutineScope.launch {
                                                val step = -(h * 0.82f)
                                                listState.animateScrollByIfPossible(step, isEInkMode) {
                                                    val target = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                                    listState.scrollToItem(target)
                                                }
                                            }
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    items(
                        count = totalPages,
                        key = { "${bookId}_webtoon_$it" },
                        contentType = { "comic_strip_page" }
                    ) { pageIdx ->
                        WebtoonStripPageItem(
                            bookId = bookId,
                            source = source,
                            pageIndex = pageIdx,
                            targetDim = targetDecodeDim,
                            autoTrimBorders = autoTrimBorders,
                            bitmapCache = bitmapCache
                        )
                    }
                    if (nextVolumeTitle != null) {
                        item(key = "webtoon_next_vol_footer") {
                            NextVolumeTransitionCard(
                                nextVolumeTitle = nextVolumeTitle,
                                onContinue = onSwitchToNextVolume
                            )
                        }
                    }
                }
            }

            ComicReadMode.DOUBLE_PAGE -> {
                val slots = remember(totalPages, doublePageCoverSolo) {
                    buildDoublePageSlots(totalPages, doublePageCoverSolo)
                }
                val hasNextTransitionSlot = nextVolumeTitle != null && autoContinueNextVolume
                val pagerCount = slots.size + if (hasNextTransitionSlot) 1 else 0
                val initialSlot = slots.indexOfFirst { currentPage in it.pages }.coerceAtLeast(0)
                val pagerState = rememberPagerState(initialPage = initialSlot) { pagerCount.coerceAtLeast(1) }

                LaunchedEffect(externalJumpPageSignal, slots) {
                    if (externalJumpPageSignal != null) {
                        val targetSlot = slots.indexOfFirst { externalJumpPageSignal in it.pages }
                        if (targetSlot >= 0 && targetSlot != pagerState.currentPage) {
                            pagerState.scrollToPage(targetSlot)
                        }
                    }
                }

                LaunchedEffect(pagerState, slots) {
                    snapshotFlow { pagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { slotIdx ->
                            if (slotIdx in slots.indices) {
                                onPageChanged(slots[slotIdx].pages.first())
                            }
                        }
                }

                HorizontalPager(
                    state = pagerState,
                    beyondBoundsPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { slotIdx ->
                    if (slotIdx >= slots.size && nextVolumeTitle != null) {
                        FullScreenVolumeHandoffPage(
                            nextVolumeTitle = nextVolumeTitle,
                            onEnterNext = onSwitchToNextVolume,
                            onCenterTap = onCenterTap
                        )
                    } else {
                        val slot = slots[slotIdx]
                        ZoomableComicCanvas(
                            onTapZone = { zone ->
                                when (zone) {
                                    TapZone.LEFT -> coroutineScope.launch {
                                        if (slotIdx > 0) {
                                            if (isEInkMode) pagerState.scrollToPage(slotIdx - 1)
                                            else pagerState.animateScrollToPage(slotIdx - 1, animationSpec = pagerAnimSpec)
                                        } else if (prevVolumeTitle != null && autoContinueNextVolume) {
                                            onSwitchToPrevVolume()
                                        }
                                    }
                                    TapZone.CENTER -> onCenterTap()
                                    TapZone.RIGHT -> coroutineScope.launch {
                                        if (slotIdx + 1 < slots.size) {
                                            if (isEInkMode) pagerState.scrollToPage(slotIdx + 1)
                                            else pagerState.animateScrollToPage(slotIdx + 1, animationSpec = pagerAnimSpec)
                                        } else if (nextVolumeTitle != null && autoContinueNextVolume) {
                                            onSwitchToNextVolume()
                                        } else {
                                            onCenterTap()
                                        }
                                    }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                slot.pages.forEach { pIdx ->
                                    ComicSingleBitmapBox(
                                        bookId = bookId,
                                        source = source,
                                        pageIndex = pIdx,
                                        targetDim = targetDecodeDim,
                                        autoTrimBorders = autoTrimBorders,
                                        bitmapCache = bitmapCache,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ComicReadMode.LTR_COMIC, ComicReadMode.RTL_MANGA -> {
                val isRtl = readMode == ComicReadMode.RTL_MANGA
                val hasNextSlot = nextVolumeTitle != null && autoContinueNextVolume
                val pagerCount = totalPages + if (hasNextSlot) 1 else 0
                val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, totalPages - 1)) {
                    pagerCount.coerceAtLeast(1)
                }

                LaunchedEffect(externalJumpPageSignal) {
                    if (externalJumpPageSignal != null &&
                        externalJumpPageSignal in 0 until totalPages &&
                        externalJumpPageSignal != pagerState.currentPage
                    ) {
                        pagerState.scrollToPage(externalJumpPageSignal)
                    }
                }

                // Report settledPage instead of mid-gesture currentPage to avoid DB writes during 120Hz fling!
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { pageIdx ->
                            if (pageIdx in 0 until totalPages) {
                                onPageChanged(pageIdx)
                            }
                        }
                }

                val direction = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    HorizontalPager(
                        state = pagerState,
                        beyondBoundsPageCount = 1, // Pre-composes adjacent pages offscreen for zero-jank swipes!
                        modifier = Modifier.fillMaxSize()
                    ) { pageIdx ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            if (pageIdx >= totalPages && nextVolumeTitle != null) {
                                FullScreenVolumeHandoffPage(
                                    nextVolumeTitle = nextVolumeTitle,
                                    onEnterNext = onSwitchToNextVolume,
                                    onCenterTap = onCenterTap
                                )
                            } else {
                                ZoomableComicCanvas(
                                    onTapZone = { zone ->
                                        val forward = if (isRtl) zone == TapZone.LEFT else zone == TapZone.RIGHT
                                        val backward = if (isRtl) zone == TapZone.RIGHT else zone == TapZone.LEFT
                                        when {
                                            zone == TapZone.CENTER -> onCenterTap()
                                            forward -> coroutineScope.launch {
                                                if (pageIdx + 1 < totalPages) {
                                                    if (isEInkMode) pagerState.scrollToPage(pageIdx + 1)
                                                    else pagerState.animateScrollToPage(pageIdx + 1, animationSpec = pagerAnimSpec)
                                                } else if (nextVolumeTitle != null && autoContinueNextVolume) {
                                                    onSwitchToNextVolume()
                                                } else {
                                                    onCenterTap()
                                                }
                                            }
                                            backward -> coroutineScope.launch {
                                                if (pageIdx > 0) {
                                                    if (isEInkMode) pagerState.scrollToPage(pageIdx - 1)
                                                    else pagerState.animateScrollToPage(pageIdx - 1, animationSpec = pagerAnimSpec)
                                                } else if (prevVolumeTitle != null && autoContinueNextVolume) {
                                                    onSwitchToPrevVolume()
                                                }
                                            }
                                        }
                                    }
                                ) {
                                    ComicSingleBitmapBox(
                                        bookId = bookId,
                                        source = source,
                                        pageIndex = pageIdx,
                                        targetDim = targetDecodeDim,
                                        autoTrimBorders = autoTrimBorders,
                                        bitmapCache = bitmapCache,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (nightDimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = nightDimAlpha.coerceIn(0f, 0.78f)))
            )
        }
    }
}

private suspend fun androidx.compose.foundation.lazy.LazyListState.animateScrollByIfPossible(
    deltaPx: Float,
    instant: Boolean,
    fallback: suspend () -> Unit
) {
    try {
        if (instant) {
            this.scrollBy(deltaPx)
        } else {
            this.animateScrollBy(deltaPx)
        }
    } catch (_: Exception) {
        fallback()
    }
}

private enum class TapZone { LEFT, CENTER, RIGHT }

@Composable
private fun ZoomableComicCanvas(
    onTapZone: (TapZone) -> Unit,
    content: @Composable () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.4f
                        }
                    },
                    onTap = { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val zone = when {
                            pos.x < w * 0.30f -> TapZone.LEFT
                            pos.x > w * 0.70f -> TapZone.RIGHT
                            else -> TapZone.CENTER
                        }
                        onTapZone(zone)
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || scale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val newScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                            scale = newScale
                            if (newScale > 1.01f) {
                                val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                                    y = (offset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY)
                                )
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun ComicSingleBitmapBox(
    bookId: Long,
    source: ComicPageSource,
    pageIndex: Int,
    targetDim: Int,
    autoTrimBorders: Boolean,
    bitmapCache: ComicBitmapMemoryCache,
    modifier: Modifier = Modifier
) {
    // Synchronously check LruCache first so preloaded pages render on Frame 0 without spinner flash!
    val initialCached = remember(bookId, pageIndex, targetDim, autoTrimBorders) {
        bitmapCache.peekCached(bookId, pageIndex, targetDim, autoTrimBorders)
    }
    var bitmap by remember(bookId, pageIndex, targetDim, autoTrimBorders) { mutableStateOf(initialCached) }
    var isLoading by remember(bookId, pageIndex, targetDim, autoTrimBorders) {
        mutableStateOf(initialCached == null)
    }

    LaunchedEffect(bookId, pageIndex, targetDim, autoTrimBorders) {
        if (bitmap == null || bitmap?.isRecycled == true) {
            isLoading = true
            bitmap = bitmapCache.loadPage(source, bookId, pageIndex, targetDim, autoTrimBorders)
            isLoading = false
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLoading) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp),
                strokeWidth = 2.2.dp
            )
        } else {
            Text(
                text = "第 ${pageIndex + 1} 页加载失败",
                color = Color.White.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
private fun WebtoonStripPageItem(
    bookId: Long,
    source: ComicPageSource,
    pageIndex: Int,
    targetDim: Int,
    autoTrimBorders: Boolean,
    bitmapCache: ComicBitmapMemoryCache
) {
    val cached = remember(bookId, pageIndex, targetDim, autoTrimBorders) {
        bitmapCache.peekCached(bookId, pageIndex, targetDim, autoTrimBorders)
    }
    var bitmap by remember(bookId, pageIndex, targetDim, autoTrimBorders) { mutableStateOf(cached) }

    LaunchedEffect(bookId, pageIndex, targetDim, autoTrimBorders) {
        if (bitmap == null || bitmap?.isRecycled == true) {
            bitmap = bitmapCache.loadPage(source, bookId, pageIndex, targetDim, autoTrimBorders)
        }
    }

    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
        val ratio = (bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)).coerceIn(0.12f, 3.2f)
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Strip ${pageIndex + 1}",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
fun ComicThumbnailTile(
    bookId: Long,
    source: ComicPageSource,
    pageIndex: Int,
    isCurrent: Boolean,
    bitmapCache: ComicBitmapMemoryCache,
    onClick: () -> Unit
) {
    val cached = remember(bookId, pageIndex) {
        bitmapCache.peekCached(bookId, pageIndex, 320, false)
    }
    var thumb by remember(bookId, pageIndex) { mutableStateOf(cached) }

    LaunchedEffect(bookId, pageIndex) {
        if (thumb == null || thumb?.isRecycled == true) {
            thumb = bitmapCache.loadPage(source, bookId, pageIndex, 320, trimBorders = false)
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        tonalElevation = if (isCurrent) 4.dp else 1.dp,
        border = if (isCurrent) {
            androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else null,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val bmp = thumb
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "P.${pageIndex + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${pageIndex + 1}", style = MaterialTheme.typography.labelMedium)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "P.${pageIndex + 1}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun FullScreenVolumeHandoffPage(
    nextVolumeTitle: String,
    onEnterNext: () -> Unit,
    onCenterTap: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF141817))
            .clickable(onClick = onCenterTap),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = "本册已读完",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.7f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = nextVolumeTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onEnterNext) {
                Text("立即无缝阅读下一册")
                Spacer(modifier = Modifier.size(6.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            }
        }
    }
}

@Composable
private fun NextVolumeTransitionCard(
    nextVolumeTitle: String,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF171B1A))
            .padding(vertical = 36.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("本册条漫已到底部", color = Color.White.copy(alpha = 0.7f))
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = onContinue) {
            Text("继续阅读：$nextVolumeTitle", color = Color.White)
        }
    }
}
