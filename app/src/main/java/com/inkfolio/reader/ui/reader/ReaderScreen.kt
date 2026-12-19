package com.inkfolio.reader.ui.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.local.BookmarkEntity
import com.inkfolio.reader.data.repository.AppThemeMode
import com.inkfolio.reader.data.repository.ComicReadMode
import com.inkfolio.reader.data.repository.EbookFontFamily
import com.inkfolio.reader.data.repository.EbookPageMode
import com.inkfolio.reader.data.repository.EbookPaperTheme
import com.inkfolio.reader.data.repository.UserPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ActiveReaderSheet {
    NONE,
    TOC_AND_VOLUMES,
    READ_MODE,
    APPEARANCE,
    MORE_SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    container: AppContainer,
    bookId: Long,
    onBack: () -> Unit
) {
    val vm: ReaderViewModel = viewModel(
        key = "reader_vm_$bookId",
        factory = ReaderViewModel.factory(container, bookId)
    )
    val state by vm.uiState.collectAsState()
    val prefs by vm.preferences.collectAsState()
    val bookmarks by vm.bookmarks.collectAsState()
    val scope = rememberCoroutineScope()

    var showControls by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(ActiveReaderSheet.NONE) }
    val ebookController = remember { NativeEbookController() }
    val focusRequester = remember { FocusRequester() }

    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val isEInkMode = prefs.appThemeMode == AppThemeMode.E_INK || prefs.ebookPaperTheme == EbookPaperTheme.EINK_CONTRAST

    DisposableEffect(activity, showControls, prefs.keepScreenOn) {
        val window = activity?.window
        if (window != null) {
            if (prefs.keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showControls) {
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            } else {
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            activity?.window?.let { win ->
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(win, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(state.toastHint) {
        if (state.toastHint != null) {
            delay(2000)
            vm.clearToast()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (prefs.volumeKeyPaging && event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_VOLUME_DOWN -> {
                            if (state.isComicEngine) {
                                if (state.currentPosition + 1 < state.totalUnits) {
                                    vm.jumpToPosition(state.currentPosition + 1)
                                } else if (prefs.autoContinueNextVolume && state.nextVolume != null) {
                                    vm.switchToNextVolume()
                                }
                            } else {
                                ebookController.stepForward()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_VOLUME_UP -> {
                            if (state.isComicEngine) {
                                if (state.currentPosition > 0) {
                                    vm.jumpToPosition(state.currentPosition - 1)
                                } else if (prefs.autoContinueNextVolume && state.prevVolume != null) {
                                    vm.switchToPrevVolume()
                                }
                            } else {
                                ebookController.stepBackward()
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        // 1. Primary Reader Surface
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF141817)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("正在秒速打开书卷...", color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
            state.errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF141817))
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.errorMessage ?: "打开失败",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        TextButton(onClick = onBack) {
                            Text("返回书架", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            state.isComicEngine && state.comicSource != null -> {
                val book = state.currentBook!!
                ComicReaderContent(
                    bookId = book.id,
                    source = state.comicSource!!,
                    currentPage = state.currentPosition,
                    readMode = prefs.comicReadMode,
                    doublePageCoverSolo = prefs.comicDoublePageCoverSolo,
                    autoTrimBorders = prefs.comicAutoTrimBorders,
                    nightDimAlpha = prefs.comicNightDimAlpha,
                    isEInkMode = prefs.appThemeMode == AppThemeMode.E_INK,
                    autoContinueNextVolume = prefs.autoContinueNextVolume,
                    nextVolumeTitle = state.nextVolume?.let { it.volumeLabel.ifBlank { it.title } },
                    prevVolumeTitle = state.prevVolume?.let { it.volumeLabel.ifBlank { it.title } },
                    bitmapCache = vm.bitmapCache,
                    externalJumpPageSignal = state.externalJumpSignal,
                    onPageChanged = { vm.onComicPageChanged(it) },
                    onCenterTap = { showControls = !showControls },
                    onSwitchToNextVolume = { vm.switchToNextVolume() },
                    onSwitchToPrevVolume = { vm.switchToPrevVolume() }
                )
            }
            !state.isComicEngine && state.activeChapter != null -> {
                val book = state.currentBook!!
                val chapter = state.activeChapter!!
                val hasPrev = state.currentPosition > 0 || (prefs.autoContinueNextVolume && state.prevVolume != null)
                val hasNext = (state.currentPosition + 1 < state.totalUnits) || (prefs.autoContinueNextVolume && state.nextVolume != null)
                val nextTitle = state.ebookToc.getOrNull(state.currentPosition + 1)?.title
                    ?: state.nextVolume?.volumeLabel

                EbookReaderContent(
                    bookId = book.id,
                    chapter = chapter,
                    hasPrevChapter = hasPrev,
                    hasNextChapter = hasNext,
                    nextChapterHint = nextTitle,
                    initialOffsetPermille = state.currentOffsetPermille,
                    paperTheme = prefs.ebookPaperTheme,
                    pageMode = prefs.ebookPageMode,
                    fontFamily = prefs.ebookFontFamily,
                    fontSizeSp = prefs.ebookFontSizeSp,
                    lineHeight = prefs.ebookLineHeight,
                    marginDp = prefs.ebookMarginDp,
                    isEInkMode = isEInkMode,
                    controller = ebookController,
                    onCenterTap = { showControls = !showControls },
                    onSubPageProgress = { sub, totalSub, permille ->
                        vm.onEbookSubPageProgress(sub, totalSub, permille)
                    },
                    onRequestNextChapter = {
                        vm.nextEbookChapterOrVolume(prefs.autoContinueNextVolume)
                    },
                    onRequestPrevChapter = { jumpEnd ->
                        vm.prevEbookChapterOrVolume(jumpEnd, prefs.autoContinueNextVolume)
                    }
                )
            }
        }

        // Determine theme-harmonized Floating HUD palette (Warm Paper / E-Ink light vs Pine Smoke dark)
        val useLightPaperHud = !state.isComicEngine && (
            prefs.ebookPaperTheme == EbookPaperTheme.PURE_WHITE ||
                prefs.ebookPaperTheme == EbookPaperTheme.WARM_PARCHMENT ||
                prefs.ebookPaperTheme == EbookPaperTheme.SAGE_GREEN ||
                prefs.ebookPaperTheme == EbookPaperTheme.EINK_CONTRAST
            )
        val hudBgColor = when {
            isEInkMode -> Color.White
            useLightPaperHud -> Color(0xF4FAF6EE)
            else -> Color(0xF0181D1B)
        }
        val hudInkColor = if (useLightPaperHud || isEInkMode) Color(0xFF1A1E1C) else Color(0xFFF4F1EA)
        val hudMutedColor = if (useLightPaperHud || isEInkMode) Color(0xFF535955) else Color(0xFFB3BCB7)
        val hudBorderColor = when {
            isEInkMode -> Color.Black
            useLightPaperHud -> Color(0x221A1E1C)
            else -> Color(0x26F4F1EA)
        }
        val hudAccentColor = when {
            isEInkMode -> Color.Black
            useLightPaperHud -> Color(0xFF1F4D3F)
            else -> Color(0xFF89C4B0)
        }
        val hudPillBgColor = when {
            isEInkMode -> Color(0xFFEAEAEA)
            useLightPaperHud -> Color(0xFFD6E8E0)
            else -> Color(0xFF1F4B3D)
        }
        val hudPillInkColor = when {
            isEInkMode -> Color.Black
            useLightPaperHud -> Color(0xFF0D2920)
            else -> Color(0xFFC8ECE0)
        }

        // 2. Subtle Bottom Corner Reading Status Micro-bar
        if (!showControls && !state.isLoading && state.currentBook != null) {
            val statusText = if (state.isComicEngine) {
                val vol = state.currentBook?.volumeLabel?.takeIf { it.isNotBlank() && it != "全一册" }
                val prefix = if (vol != null) "$vol · " else ""
                "${prefix}${state.currentPosition + 1} / ${state.totalUnits}"
            } else {
                val chTitle = state.ebookToc.getOrNull(state.currentPosition)?.title.orEmpty()
                "${chTitle.take(16)} · ${state.ebookSubPage}/${state.ebookTotalSubPages}"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (useLightPaperHud) Color(0x141A1E1C) else Color.Black.copy(alpha = 0.42f)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (useLightPaperHud) hudMutedColor else Color.White.copy(alpha = 0.86f)
                )
            }
        }

        // 3. Floating Top Control Pill
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Surface(
                    color = hudBgColor,
                    contentColor = hudInkColor,
                    shape = RoundedCornerShape(15.dp),
                    shadowElevation = if (isEInkMode) 0.dp else 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, hudBorderColor, RoundedCornerShape(15.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = hudInkColor
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            val topTitle = state.seriesTitle ?: state.currentBook?.title.orEmpty()
                            val subLabel = if (state.seriesTitle != null) {
                                val vol = state.currentBook?.volumeLabel?.takeIf { it.isNotBlank() }
                                    ?: state.currentBook?.title.orEmpty()
                                "$vol · 第 ${state.currentVolumeOrderIndex + 1}/${state.siblingVolumes.size} 册"
                            } else {
                                if (state.isComicEngine) {
                                    "第 ${state.currentPosition + 1} / ${state.totalUnits} 页"
                                } else {
                                    val totalCh = state.totalUnits.coerceAtLeast(1)
                                    val chName = state.ebookToc.getOrNull(state.currentPosition)?.title.orEmpty()
                                    if (chName.isNotBlank()) "第 ${state.currentPosition + 1}/$totalCh 章 · $chName"
                                    else "第 ${state.currentPosition + 1}/$totalCh 章"
                                }
                            }
                            Text(
                                text = topTitle,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = hudInkColor
                            )
                            if (subLabel.isNotBlank()) {
                                Text(
                                    text = subLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = hudMutedColor
                                )
                            }
                        }
                        if (state.siblingVolumes.size > 1) {
                            Surface(
                                color = hudPillBgColor,
                                contentColor = hudPillInkColor,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { activeSheet = ActiveReaderSheet.TOC_AND_VOLUMES }
                            ) {
                                Text(
                                    text = "选册 · ${state.siblingVolumes.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                        IconButton(onClick = { vm.addBookmarkAtCurrentPosition() }) {
                            Icon(
                                Icons.Default.BookmarkAdd,
                                contentDescription = "添加书签",
                                tint = hudInkColor
                            )
                        }
                    }
                }
            }
        }

        // 4. Floating Chapter Indicator + Bottom Control Dock
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val total = state.totalUnits.coerceAtLeast(1)
            var sliderValue by remember(state.currentPosition, total) {
                mutableFloatStateOf(state.currentPosition.toFloat())
            }
            val currentIdx = sliderValue.toInt().coerceIn(0, total - 1)
            val bubbleText = if (state.isComicEngine) {
                "第 ${currentIdx + 1} / $total 页" +
                    (state.nextVolume?.let { " · 下一册 ${it.volumeLabel.ifBlank { it.title }}" } ?: "")
            } else {
                val ch = state.ebookToc.getOrNull(currentIdx)?.title.orEmpty()
                val pct = (((currentIdx + 1).toFloat() / total.toFloat()) * 100).toInt()
                if (ch.isNotBlank()) "${ch.take(18)} · $pct%" else "第 ${currentIdx + 1} / $total 章 · $pct%"
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                // Floating Location Pill
                Surface(
                    color = hudBgColor,
                    contentColor = hudInkColor,
                    shape = RoundedCornerShape(999.dp),
                    shadowElevation = if (isEInkMode) 0.dp else 4.dp,
                    modifier = Modifier.border(1.dp, hudBorderColor, RoundedCornerShape(999.dp))
                ) {
                    Text(
                        text = bubbleText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Main Floating Control Dock
                Surface(
                    color = hudBgColor,
                    contentColor = hudInkColor,
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = if (isEInkMode) 0.dp else 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, hudBorderColor, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val canStepPrev = if (state.isComicEngine) {
                                state.prevVolume != null
                            } else {
                                state.currentPosition > 0 || state.prevVolume != null
                            }
                            TextButton(
                                onClick = {
                                    if (state.isComicEngine) vm.switchToPrevVolume()
                                    else vm.prevEbookChapterOrVolume(false, prefs.autoContinueNextVolume)
                                },
                                enabled = canStepPrev,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (state.isComicEngine) "上一册" else "上一章",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (canStepPrev) hudMutedColor else hudMutedColor.copy(alpha = 0.35f)
                                )
                            }

                            if (total > 1) {
                                Slider(
                                    value = sliderValue.coerceIn(0f, (total - 1).toFloat()),
                                    onValueChange = { sliderValue = it },
                                    onValueChangeFinished = {
                                        vm.jumpToPosition(sliderValue.toInt())
                                    },
                                    valueRange = 0f..(total - 1).toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = hudAccentColor,
                                        activeTrackColor = hudAccentColor,
                                        inactiveTrackColor = hudBorderColor
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (state.isComicEngine) "单页书卷" else "本页 ${state.ebookSubPage}/${state.ebookTotalSubPages}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = hudMutedColor
                                    )
                                }
                            }

                            val canStepNext = if (state.isComicEngine) {
                                state.nextVolume != null
                            } else {
                                state.currentPosition + 1 < state.totalUnits || state.nextVolume != null
                            }
                            TextButton(
                                onClick = {
                                    if (state.isComicEngine) vm.switchToNextVolume()
                                    else vm.nextEbookChapterOrVolume(prefs.autoContinueNextVolume)
                                },
                                enabled = canStepNext,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (state.isComicEngine) "下一册" else "下一章",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (canStepNext) hudMutedColor else hudMutedColor.copy(alpha = 0.35f)
                                )
                            }
                        }

                        HorizontalDivider(
                            thickness = 0.7.dp,
                            color = hudBorderColor,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        val tocSub = if (state.siblingVolumes.size > 1) {
                            "${state.siblingVolumes.size} 册"
                        } else if (state.isComicEngine) {
                            "$total 页"
                        } else {
                            "$total 章"
                        }
                        val modeSub = if (state.isComicEngine) {
                            prefs.comicReadMode.label.substringBefore(" ")
                        } else {
                            prefs.ebookPageMode.label
                        }
                        val styleSub = if (state.isComicEngine) {
                            if (prefs.comicNightDimAlpha > 0.02f) "护眼暗化" else "原画色彩"
                        } else {
                            "${prefs.ebookPaperTheme.label.take(4)} · ${prefs.ebookFontSizeSp}sp"
                        }
                        val moreSub = if (prefs.volumeKeyPaging) "音量键翻页" else "常规触控"

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ReaderBottomActionItem(
                                icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                label = "目录",
                                subLabel = tocSub,
                                inkColor = hudInkColor,
                                mutedColor = hudMutedColor,
                                onClick = { activeSheet = ActiveReaderSheet.TOC_AND_VOLUMES },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionItem(
                                icon = Icons.AutoMirrored.Filled.MenuBook,
                                label = "翻页",
                                subLabel = modeSub,
                                inkColor = hudInkColor,
                                mutedColor = hudMutedColor,
                                onClick = { activeSheet = ActiveReaderSheet.READ_MODE },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionItem(
                                icon = Icons.Default.Palette,
                                label = if (state.isComicEngine) "画面" else "纸墨",
                                subLabel = styleSub,
                                inkColor = hudInkColor,
                                mutedColor = hudMutedColor,
                                onClick = { activeSheet = ActiveReaderSheet.APPEARANCE },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionItem(
                                icon = Icons.Default.Tune,
                                label = "设置",
                                subLabel = moreSub,
                                inkColor = hudInkColor,
                                mutedColor = hudMutedColor,
                                onClick = { activeSheet = ActiveReaderSheet.MORE_SETTINGS },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 5. Floating Toast Hint Banner
        AnimatedVisibility(
            visible = state.toastHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp)
        ) {
            Surface(
                color = Color(0xE6252B29),
                contentColor = Color.White,
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = state.toastHint.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
        }
    }

    if (activeSheet != ActiveReaderSheet.NONE) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeSheet = ActiveReaderSheet.NONE },
            sheetState = sheetState
        ) {
            when (activeSheet) {
                ActiveReaderSheet.TOC_AND_VOLUMES -> {
                    TocAndVolumesDualTabSheet(
                        state = state,
                        bookmarks = bookmarks,
                        autoContinueNextVolume = prefs.autoContinueNextVolume,
                        bitmapCache = vm.bitmapCache,
                        onSelectVolume = { targetBookId ->
                            activeSheet = ActiveReaderSheet.NONE
                            showControls = false
                            if (targetBookId != state.currentBook?.id) {
                                vm.openVolume(targetBookId)
                            }
                        },
                        onSelectPosition = { pos, offset ->
                            activeSheet = ActiveReaderSheet.NONE
                            showControls = false
                            vm.jumpToPosition(pos, offset)
                        },
                        onDeleteBookmark = { vm.deleteBookmark(it) },
                        onToggleAutoNextVolume = { enabled ->
                            scope.launch { vm.prefsRepo.updateReaderGeneral(autoNextVol = enabled) }
                        }
                    )
                }

                ActiveReaderSheet.READ_MODE -> {
                    ReadModeAdaptiveSheet(
                        isComic = state.isComicEngine,
                        prefs = prefs,
                        onUpdateComic = { mode, coverSolo, autoTrim ->
                            scope.launch {
                                vm.prefsRepo.updateComicSettings(
                                    mode = mode,
                                    coverSolo = coverSolo,
                                    autoTrim = autoTrim
                                )
                            }
                        },
                        onUpdateEbookLayout = { pageMode, lineHeight, margin ->
                            scope.launch {
                                vm.prefsRepo.updateEbookSettings(
                                    pageMode = pageMode,
                                    lineHeight = lineHeight,
                                    marginDp = margin
                                )
                            }
                        }
                    )
                }

                ActiveReaderSheet.APPEARANCE -> {
                    AppearanceAdaptiveSheet(
                        isComic = state.isComicEngine,
                        prefs = prefs,
                        activity = activity,
                        onUpdateComicDim = { dim ->
                            scope.launch { vm.prefsRepo.updateComicSettings(nightDim = dim) }
                        },
                        onUpdateEbookStyle = { paper, font, sizeSp ->
                            scope.launch {
                                vm.prefsRepo.updateEbookSettings(
                                    paper = paper,
                                    fontFamily = font,
                                    fontSizeSp = sizeSp
                                )
                            }
                        }
                    )
                }

                ActiveReaderSheet.MORE_SETTINGS -> {
                    MoreReaderSettingsSheet(
                        state = state,
                        prefs = prefs,
                        onToggleVolumeKey = { enabled ->
                            scope.launch { vm.prefsRepo.updateReaderGeneral(volumeKeyPaging = enabled) }
                        },
                        onToggleKeepScreenOn = { enabled ->
                            scope.launch { vm.prefsRepo.updateReaderGeneral(keepScreenOn = enabled) }
                        },
                        onToggleAutoNextVol = { enabled ->
                            scope.launch { vm.prefsRepo.updateReaderGeneral(autoNextVol = enabled) }
                        },
                        onToggleOrientation = {
                            activity?.let { act ->
                                val isLandscape = act.resources.configuration.orientation ==
                                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                act.requestedOrientation = if (isLandscape) {
                                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            }
                        }
                    )
                }

                ActiveReaderSheet.NONE -> Unit
            }
        }
    }
}

@Composable
private fun ReaderBottomActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    subLabel: String,
    inkColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = inkColor, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
            maxLines = 1
        )
        Text(
            text = subLabel,
            style = MaterialTheme.typography.labelSmall,
            color = mutedColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TocAndVolumesDualTabSheet(
    state: ReaderUiState,
    bookmarks: List<BookmarkEntity>,
    autoContinueNextVolume: Boolean,
    bitmapCache: ComicBitmapMemoryCache,
    onSelectVolume: (Long) -> Unit,
    onSelectPosition: (Int, Int) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onToggleAutoNextVolume: (Boolean) -> Unit
) {
    val hasMultipleVolumes = state.siblingVolumes.size > 1
    var selectedTab by remember { mutableIntStateOf(if (hasMultipleVolumes) 0 else 1) }
    var chapterQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.76f)
    ) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("选册 (${state.siblingVolumes.size})") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(if (state.isComicEngine) "页码预览 (${state.totalUnits})" else "本册目录 (${state.totalUnits})") }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("书签 (${bookmarks.size})") }
            )
        }

        when (selectedTab) {
            0 -> {
                val activeIdx = state.currentVolumeOrderIndex.coerceAtLeast(0)
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (activeIdx - 2).coerceAtLeast(0))

                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(state.siblingVolumes, key = { _, b -> b.id }) { idx, vol ->
                            val isCurrent = vol.id == state.currentBook?.id
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectVolume(vol.id) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "%02d".format(idx + 1),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.width(34.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        val primaryLabel = vol.volumeLabel.takeIf { it.isNotBlank() && it != "全一册" }
                                            ?: vol.title
                                        Text(
                                            text = primaryLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = vol.fileName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val statusBadge = when {
                                        isCurrent -> "当前阅读"
                                        vol.isCompleted -> "已读完"
                                        vol.progressPercent > 0f -> "${(vol.progressPercent * 100).toInt()}%"
                                        else -> "未读"
                                    }
                                    Text(
                                        text = statusBadge,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent || vol.isCompleted) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    if (vol.isCompleted) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("读完本册自动无缝进入下一册", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "在末页继续向后翻页即可直接加载下一册",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoContinueNextVolume,
                            onCheckedChange = onToggleAutoNextVolume
                        )
                    }
                }
            }

            1 -> {
                if (state.isComicEngine && state.comicSource != null && state.currentBook != null) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(state.totalUnits) { pageIdx ->
                            ComicThumbnailTile(
                                bookId = state.currentBook.id,
                                source = state.comicSource,
                                pageIndex = pageIdx,
                                isCurrent = pageIdx == state.currentPosition,
                                bitmapCache = bitmapCache,
                                onClick = { onSelectPosition(pageIdx, 0) }
                            )
                        }
                    }
                } else {
                    val chapters = state.ebookToc
                    val filtered = remember(chapters, chapterQuery) {
                        if (chapterQuery.isBlank()) chapters
                        else chapters.filter { it.title.contains(chapterQuery.trim(), ignoreCase = true) }
                    }
                    val listState = rememberLazyListState(
                        initialFirstVisibleItemIndex = (state.currentPosition - 2).coerceAtLeast(0)
                    )

                    Column(modifier = Modifier.fillMaxSize()) {
                        OutlinedTextField(
                            value = chapterQuery,
                            onValueChange = { chapterQuery = it },
                            placeholder = { Text("在 ${chapters.size} 个章节中快速检索...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(bottom = 20.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.index }) { ch ->
                                val isCurrent = ch.index == state.currentPosition
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectPosition(ch.index, 0) }
                                        .background(
                                            if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                            else Color.Transparent
                                        )
                                        .padding(
                                            start = (18 + ch.level * 16).dp,
                                            end = 18.dp,
                                            top = 13.dp,
                                            bottom = 13.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isCurrent) {
                                        Text(
                                            text = "当前",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            }
                        }
                    }
                }
            }

            2 -> {
                if (bookmarks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "暂无书签，点击顶栏右上角书签图标即可添加",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectPosition(bm.position, bm.offset) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = bm.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除书签")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadModeAdaptiveSheet(
    isComic: Boolean,
    prefs: UserPreferences,
    onUpdateComic: (ComicReadMode?, Boolean?, Boolean?) -> Unit,
    onUpdateEbookLayout: (EbookPageMode?, Float?, Int?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .navigationBarsPadding()
    ) {
        Text(
            text = if (isComic) "漫画阅读模式" else "电子书 120Hz 原生翻页与版式",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (isComic) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ComicReadMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.comicReadMode == mode,
                        onClick = { onUpdateComic(mode, null, null) },
                        label = { Text(mode.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))

            if (prefs.comicReadMode == ComicReadMode.DOUBLE_PAGE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("首页封面单独成页", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "对齐跨页彩图，防止左右跨页错位",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.comicDoublePageCoverSolo,
                        onCheckedChange = { onUpdateComic(null, it, null) }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("智能裁切白边 / 黑边", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "自动去除扫描版漫画四周多余留白，放大有效画面",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = prefs.comicAutoTrimBorders,
                    onCheckedChange = { onUpdateComic(null, null, it) }
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EbookPageMode.entries.forEach { pm ->
                    FilterChip(
                        selected = prefs.ebookPageMode == pm,
                        onClick = { onUpdateEbookLayout(pm, null, null) },
                        label = { Text(pm.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            Text("行距倍率：${"%.2f".format(prefs.ebookLineHeight)}x", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = prefs.ebookLineHeight,
                onValueChange = { onUpdateEbookLayout(null, it, null) },
                valueRange = 1.3f..2.3f
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text("左右页边距：${prefs.ebookMarginDp} dp", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = prefs.ebookMarginDp.toFloat(),
                onValueChange = { onUpdateEbookLayout(null, null, it.toInt()) },
                valueRange = 10f..44f
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceAdaptiveSheet(
    isComic: Boolean,
    prefs: UserPreferences,
    activity: Activity?,
    onUpdateComicDim: (Float) -> Unit,
    onUpdateEbookStyle: (EbookPaperTheme?, EbookFontFamily?, Int?) -> Unit
) {
    var windowBrightness by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (current < 0f) 0.65f else current)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .navigationBarsPadding()
    ) {
        Text(
            text = if (isComic) "画面亮度与夜读护眼" else "纸张背景与字体排版",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(14.dp))

        Text("阅读器独立亮度", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = windowBrightness,
            onValueChange = { b ->
                windowBrightness = b
                activity?.window?.let { win ->
                    val lp = win.attributes
                    lp.screenBrightness = b.coerceIn(0.05f, 1f)
                    win.attributes = lp
                }
            },
            valueRange = 0.05f..1f
        )

        if (isComic) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "夜间暗角护眼滤镜：${(prefs.comicNightDimAlpha * 100).toInt()}%",
                style = MaterialTheme.typography.titleSmall
            )
            Slider(
                value = prefs.comicNightDimAlpha,
                onValueChange = onUpdateComicDim,
                valueRange = 0f..0.72f
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Text("纸张主题", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EbookPaperTheme.entries.forEach { theme ->
                    val selected = prefs.ebookPaperTheme == theme
                    val bg = Color(android.graphics.Color.parseColor(theme.bgHex))
                    val fg = Color(android.graphics.Color.parseColor(theme.fgHex))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(bg)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clickable { onUpdateEbookStyle(theme, null, null) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(fg)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(theme.label, color = fg, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("字号大小：${prefs.ebookFontSizeSp} sp", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { onUpdateEbookStyle(null, null, prefs.ebookFontSizeSp - 1) },
                        label = { Text("A-") }
                    )
                    AssistChip(
                        onClick = { onUpdateEbookStyle(null, null, prefs.ebookFontSizeSp + 1) },
                        label = { Text("A+") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("字体风格", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EbookFontFamily.entries.forEach { ff ->
                    FilterChip(
                        selected = prefs.ebookFontFamily == ff,
                        onClick = { onUpdateEbookStyle(null, ff, null) },
                        label = { Text(ff.label) }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
    }
}

@Composable
private fun MoreReaderSettingsSheet(
    state: ReaderUiState,
    prefs: UserPreferences,
    onToggleVolumeKey: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleAutoNextVol: (Boolean) -> Unit,
    onToggleOrientation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .navigationBarsPadding()
    ) {
        Text("阅读通用设置", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(12.dp))

        SettingSwitchRow(
            title = "音量键翻页",
            subtitle = "使用手机物理音量 +/- 键快速翻页",
            checked = prefs.volumeKeyPaging,
            onCheckedChange = onToggleVolumeKey
        )
        SettingSwitchRow(
            title = "阅读时屏幕常亮",
            subtitle = "防止长时间阅读时屏幕自动熄灭",
            checked = prefs.keepScreenOn,
            onCheckedChange = onToggleKeepScreenOn
        )
        SettingSwitchRow(
            title = "卷末无缝连读下一册",
            subtitle = "多册合集读完当前册末页后，继续翻页自动切入下一册",
            checked = prefs.autoContinueNextVolume,
            onCheckedChange = onToggleAutoNextVol
        )

        Spacer(modifier = Modifier.height(8.dp))
        AssistChip(
            onClick = onToggleOrientation,
            leadingIcon = { Icon(Icons.Default.ScreenRotation, contentDescription = null) },
            label = { Text("切换横屏 / 竖屏方向") }
        )

        state.currentBook?.let { book ->
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "文件格式：${book.format} · 路径：${book.filePath}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
