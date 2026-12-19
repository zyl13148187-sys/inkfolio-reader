package com.inkfolio.reader.ui.library

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.model.MediaCategory
import com.inkfolio.reader.data.repository.ShelfItem
import com.inkfolio.reader.data.repository.ShelfLayoutMode
import com.inkfolio.reader.domain.scanner.SampleLibraryGenerator
import com.inkfolio.reader.ui.components.BookCoverThumb
import com.inkfolio.reader.ui.components.CoverReplacementSheet
import com.inkfolio.reader.ui.components.ShelfListRowItem
import com.inkfolio.reader.ui.components.SingleBookShelfCard
import com.inkfolio.reader.ui.components.StackedSeriesFolderCard
import kotlinx.coroutines.launch

private enum class ShelfFilter(val label: String) {
    ALL("全部"),
    COMIC("漫画"),
    EBOOK("电子书"),
    READING("在读"),
    UNREAD("未读")
}

@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenBook: (Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
    onNavigateToScan: () -> Unit
) {
    val context = LocalContext.current
    val shelfItems by container.libraryRepository.shelfItemsFlow.collectAsState(initial = emptyList())
    val allBooks by container.libraryRepository.allBooksFlow.collectAsState(initial = emptyList())
    val prefs by container.preferencesRepository.preferencesFlow.collectAsState(
        initial = com.inkfolio.reader.data.repository.UserPreferences()
    )
    val scanState by container.scanner.scanState.collectAsState()
    val scope = rememberCoroutineScope()

    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ShelfFilter.ALL) }
    val selectedKeys = remember { mutableStateListOf<String>() }
    val isSelectionMode = selectedKeys.isNotEmpty()
    var showMergeDialog by remember { mutableStateOf(false) }
    var customFolderName by remember { mutableStateOf("") }
    var coverEditTarget by remember { mutableStateOf<ShelfItem?>(null) }

    val recentBook: BookEntity? = remember(allBooks) {
        allBooks.filter { it.lastReadAt > 0L }.maxByOrNull { it.lastReadAt }
    }

    val comicItemCount = remember(shelfItems) { shelfItems.count { it.category == "COMIC" } }
    val ebookItemCount = remember(shelfItems) { shelfItems.count { it.category == "EBOOK" } }
    val folderCount = remember(shelfItems) { shelfItems.count { it is ShelfItem.SeriesFolder } }

    val filteredItems = remember(shelfItems, searchQuery, activeFilter) {
        shelfItems.filter { item ->
            val matchesQuery = if (searchQuery.isBlank()) {
                true
            } else {
                val q = searchQuery.trim()
                item.displayTitle.contains(q, ignoreCase = true) ||
                    (item is ShelfItem.SeriesFolder && item.books.any { it.title.contains(q, true) || it.fileName.contains(q, true) }) ||
                    (item is ShelfItem.SingleBook && item.book.fileName.contains(q, true))
            }
            val matchesFilter = when (activeFilter) {
                ShelfFilter.ALL -> true
                ShelfFilter.COMIC -> item.category == "COMIC"
                ShelfFilter.EBOOK -> item.category == "EBOOK"
                ShelfFilter.READING -> item.progressPercent > 0.01f && item.progressPercent < 0.99f
                ShelfFilter.UNREAD -> item.progressPercent <= 0.01f
            }
            matchesQuery && matchesFilter
        }
    }

    fun toggleSelection(key: String) {
        if (key in selectedKeys) selectedKeys.remove(key) else selectedKeys.add(key)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // 1. Compact Editorial Masthead OR Multi-Select Contextual Toolbar
        if (isSelectionMode) {
            val selectedItems = shelfItems.filter { it.uniqueKey in selectedKeys }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selectedKeys.clear() }) {
                            Icon(Icons.Default.Close, contentDescription = "取消选择")
                        }
                        Text(
                            text = "已选 ${selectedKeys.size} 项",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (selectedItems.size == 1) {
                            TextButton(onClick = { coverEditTarget = selectedItems.first() }) {
                                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("换封面")
                            }
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    selectedItems.forEach { container.libraryRepository.togglePinItem(it) }
                                    selectedKeys.clear()
                                }
                            }
                        ) {
                            Icon(Icons.Default.PushPin, contentDescription = "置顶")
                        }
                        IconButton(
                            onClick = {
                                val bookIds = selectedItems.flatMap { item ->
                                    when (item) {
                                        is ShelfItem.SeriesFolder -> item.books.map { it.id }
                                        is ShelfItem.SingleBook -> listOf(item.book.id)
                                    }
                                }
                                scope.launch {
                                    container.libraryRepository.deleteBooksFromLibrary(bookIds)
                                    selectedKeys.clear()
                                }
                            }
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "移除")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                customFolderName = selectedItems.firstOrNull()?.displayTitle.orEmpty()
                                showMergeDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("合并合集")
                        }

                        val allCurrentlyComics = selectedItems.all { it.category == "COMIC" }
                        val targetCategory = if (allCurrentlyComics) MediaCategory.EBOOK else MediaCategory.COMIC
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    selectedItems.forEach { item ->
                                        container.libraryRepository.switchShelfItemCategory(item, targetCategory)
                                    }
                                    selectedKeys.clear()
                                    Toast.makeText(context, "已归入「${targetCategory.label}」", Toast.LENGTH_SHORT).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("转为${targetCategory.label}")
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "墨卷书房",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (allBooks.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (folderCount > 0) "${allBooks.size} 册 · $folderCount 帙" else "${allBooks.size} 册",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        if (searchExpanded && searchQuery.isNotEmpty()) {
                            searchQuery = ""
                        } else {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) searchQuery = ""
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (searchExpanded) "收起搜索" else "搜索藏书",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = {
                        val nextMode = when (prefs.shelfLayoutMode) {
                            ShelfLayoutMode.GRID_3 -> ShelfLayoutMode.GRID_2
                            ShelfLayoutMode.GRID_2 -> ShelfLayoutMode.LIST
                            ShelfLayoutMode.LIST -> ShelfLayoutMode.GRID_3
                        }
                        scope.launch { container.preferencesRepository.updateShelfLayout(nextMode) }
                    }
                ) {
                    Icon(
                        imageVector = if (prefs.shelfLayoutMode == ShelfLayoutMode.LIST) {
                            Icons.Default.ViewAgenda
                        } else {
                            Icons.Default.GridView
                        },
                        contentDescription = "切换书架布局",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Collapsible Search Input (On-demand progressive disclosure)
        AnimatedVisibility(
            visible = searchExpanded && !isSelectionMode,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索书名、合集或文件名...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "清空")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (scanState.isScanning || scanState.isImporting) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(
                        text = scanState.statusMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // 2. Borderless Bookmark Filter Strip (shown whenever library has books)
        if (allBooks.isNotEmpty()) {
            BookmarkFilterStrip(
                activeFilter = activeFilter,
                comicCount = comicItemCount,
                ebookCount = ebookItemCount,
                onSelectFilter = { activeFilter = it }
            )
        }

        // 3. Empty State or Optically Aligned Shelf Content
        if (filteredItems.isEmpty()) {
            EmptyShelfGuide(
                hasTotalBooks = allBooks.isNotEmpty(),
                onQuickScan = onNavigateToScan,
                onResetFilter = {
                    activeFilter = ShelfFilter.ALL
                    searchQuery = ""
                },
                onGenerateDemoWithContext = { ctx ->
                    scope.launch {
                        val demoDir = SampleLibraryGenerator.generateDemoBooks(ctx)
                        val demoFiles = demoDir.walkTopDown().filter { it.isFile }.toList()
                        container.scanner.importFilesDirectly(demoFiles)
                    }
                }
            )
        } else if (prefs.shelfLayoutMode == ShelfLayoutMode.LIST) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (recentBook != null && searchQuery.isBlank() && activeFilter == ShelfFilter.ALL) {
                    item(key = "recent_banner_list") {
                        DeskSpotlightResumeStrip(
                            book = recentBook,
                            onContinue = { onOpenBook(recentBook.id) },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
                items(filteredItems, key = { it.uniqueKey }, contentType = { "shelf_list_row" }) { item ->
                    ShelfListRowItem(
                        item = item,
                        isSelected = item.uniqueKey in selectedKeys,
                        onClick = {
                            if (isSelectionMode) {
                                toggleSelection(item.uniqueKey)
                            } else {
                                when (item) {
                                    is ShelfItem.SeriesFolder -> onOpenSeries(item.series.id)
                                    is ShelfItem.SingleBook -> onOpenBook(item.book.id)
                                }
                            }
                        },
                        onLongClick = { toggleSelection(item.uniqueKey) }
                    )
                }
            }
        } else {
            val cols = if (prefs.shelfLayoutMode == ShelfLayoutMode.GRID_2) 2 else 3
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (recentBook != null && searchQuery.isBlank() && activeFilter == ShelfFilter.ALL) {
                    item(key = "recent_banner_grid", span = { GridItemSpan(maxLineSpan) }) {
                        DeskSpotlightResumeStrip(
                            book = recentBook,
                            onContinue = { onOpenBook(recentBook.id) }
                        )
                    }
                }

                items(
                    items = filteredItems,
                    key = { it.uniqueKey },
                    contentType = { if (it is ShelfItem.SeriesFolder) "folder_card" else "book_card" }
                ) { item ->
                    when (item) {
                        is ShelfItem.SeriesFolder -> {
                            StackedSeriesFolderCard(
                                folder = item,
                                showFormatBadge = prefs.showFormatBadge,
                                isSelected = item.uniqueKey in selectedKeys,
                                onClick = {
                                    if (isSelectionMode) toggleSelection(item.uniqueKey)
                                    else onOpenSeries(item.series.id)
                                },
                                onLongClick = { toggleSelection(item.uniqueKey) }
                            )
                        }
                        is ShelfItem.SingleBook -> {
                            SingleBookShelfCard(
                                book = item.book,
                                showFormatBadge = prefs.showFormatBadge,
                                isSelected = item.uniqueKey in selectedKeys,
                                onClick = {
                                    if (isSelectionMode) toggleSelection(item.uniqueKey)
                                    else onOpenBook(item.book.id)
                                },
                                onLongClick = { toggleSelection(item.uniqueKey) }
                            )
                        }
                    }
                }
            }
        }
    }

    coverEditTarget?.let { target ->
        CoverReplacementSheet(
            container = container,
            initialQuery = target.displayTitle,
            targetPrefixKey = target.uniqueKey,
            onCoverSaved = { savedPath ->
                when (target) {
                    is ShelfItem.SeriesFolder -> {
                        container.libraryRepository.updateSeriesCover(target.series.id, savedPath)
                    }
                    is ShelfItem.SingleBook -> {
                        container.libraryRepository.updateBookCover(target.book.id, savedPath)
                    }
                }
                selectedKeys.clear()
            },
            onDismiss = { coverEditTarget = null }
        )
    }

    if (showMergeDialog) {
        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            title = { Text("合并为多册合集") },
            text = {
                Column {
                    Text(
                        "所选图书将归入同一书匣合集，支持在阅读器目录内一键切换册数与跨册连读：",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = customFolderName,
                        onValueChange = { customFolderName = it },
                        label = { Text("合集名称") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val bookIds = shelfItems
                            .filter { it.uniqueKey in selectedKeys }
                            .flatMap { item ->
                                when (item) {
                                    is ShelfItem.SeriesFolder -> item.books.map { it.id }
                                    is ShelfItem.SingleBook -> listOf(item.book.id)
                                }
                            }
                        showMergeDialog = false
                        scope.launch {
                            container.libraryRepository.mergeBooksIntoManualSeries(
                                bookIds = bookIds,
                                folderTitle = customFolderName
                            )
                            selectedKeys.clear()
                        }
                    }
                ) {
                    Text("确认合并")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMergeDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

/**
 * Borderless bookmark-style filter strip replacing heavy outlined M3 FilterChips.
 */
@Composable
private fun BookmarkFilterStrip(
    activeFilter: ShelfFilter,
    comicCount: Int,
    ebookCount: Int,
    onSelectFilter: (ShelfFilter) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            ShelfFilter.entries.forEach { filter ->
                val selected = activeFilter == filter
                val countSuffix = when (filter) {
                    ShelfFilter.COMIC -> if (comicCount > 0) " $comicCount" else ""
                    ShelfFilter.EBOOK -> if (ebookCount > 0) " $ebookCount" else ""
                    else -> ""
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent
                        )
                        .clickable { onSelectFilter(filter) }
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "${filter.label}$countSuffix",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = 0.7.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

/**
 * "案头展卷" — Flat, hairline-framed Desk Spotlight Resume Strip (zero nested cards).
 */
@Composable
private fun DeskSpotlightResumeStrip(
    book: BookEntity,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pct = (book.progressPercent.coerceIn(0f, 1f) * 100).toInt()
    val total = book.totalUnits.coerceAtLeast(1)
    val currentPos = (book.currentPosition + 1).coerceIn(1, total)
    val progressSubtitle = if (book.category == "COMIC") {
        "漫画 · 第 $currentPos / $total 页"
    } else {
        "电子书 · 第 $currentPos / $total 章"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onContinue)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(74.dp)
                    .shadow(3.dp, RoundedCornerShape(5.dp))
                    .clip(RoundedCornerShape(5.dp))
                    .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(5.dp))
            ) {
                BookCoverThumb(
                    coverPath = book.coverPath,
                    titleFallback = book.title,
                    formatHint = book.format,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = progressSubtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(9.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(book.progressPercent.coerceIn(0.03f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Button(
                        onClick = onContinue,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = "续读",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = 0.8.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun EmptyShelfGuide(
    hasTotalBooks: Boolean,
    onQuickScan: () -> Unit,
    onResetFilter: () -> Unit,
    onGenerateDemoWithContext: (android.content.Context) -> Unit
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (hasTotalBooks) "当前筛选下暂无藏书" else "案头尚无藏书",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (hasTotalBooks) {
                    "可重置筛选标签或清空搜索词查看全部馆藏"
                } else {
                    "支持本地漫画（CBZ/ZIP/RAR/7Z/PDF）与电子书（EPUB/MOBI/AZW3/TXT）智能分流，同名多册自动归入书匣合集。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(22.dp))
            if (hasTotalBooks) {
                OutlinedButton(
                    onClick = onResetFilter,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("显示全部藏书")
                }
            } else {
                Button(
                    onClick = onQuickScan,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("扫描或导入本地图书")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onGenerateDemoWithContext(context) },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("生成示例漫画与古籍体验")
                }
            }
        }
    }
}
