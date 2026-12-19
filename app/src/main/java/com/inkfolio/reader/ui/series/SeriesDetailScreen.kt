package com.inkfolio.reader.ui.series

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.model.MediaCategory
import com.inkfolio.reader.data.repository.ShelfItem
import com.inkfolio.reader.ui.components.BookCoverThumb
import com.inkfolio.reader.ui.components.CoverReplacementSheet
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SeriesDetailScreen(
    container: AppContainer,
    seriesId: Long,
    onBack: () -> Unit,
    onOpenVolume: (Long) -> Unit
) {
    val context = LocalContext.current
    val series by container.libraryRepository.observeSeriesById(seriesId).collectAsState(initial = null)
    val sortedVolumes by container.libraryRepository.observeSortedBooksInSeries(seriesId).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var ascendingOrder by remember { mutableStateOf(true) }
    var useGridView by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var showTopMenu by remember { mutableStateOf(false) }
    var showSeriesCoverSheet by remember { mutableStateOf(false) }
    var singleVolumeCoverTarget by remember { mutableStateOf<BookEntity?>(null) }

    val displayedVolumes = remember(sortedVolumes, ascendingOrder) {
        if (ascendingOrder) sortedVolumes else sortedVolumes.asReversed()
    }

    val continueBook: BookEntity? = remember(sortedVolumes, series) {
        if (sortedVolumes.isEmpty()) null
        else {
            sortedVolumes.firstOrNull { it.id == series?.lastReadBookId }
                ?: sortedVolumes.firstOrNull { !it.isCompleted && it.progressPercent > 0f }
                ?: sortedVolumes.firstOrNull { !it.isCompleted }
                ?: sortedVolumes.first()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回书房")
            }
            Text(
                text = "合集卷帙",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showSeriesCoverSheet = true }) {
                Icon(Icons.Default.Image, contentDescription = "更换合集封面")
            }
            IconButton(
                onClick = {
                    renameInput = series?.title.orEmpty()
                    showRenameDialog = true
                }
            ) {
                Icon(Icons.Default.Edit, contentDescription = "重命名合集")
            }
            Box {
                IconButton(onClick = { showTopMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                }
                DropdownMenu(
                    expanded = showTopMenu,
                    onDismissRequest = { showTopMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("更换合集封面（本地 / 联网）") },
                        leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                        onClick = {
                            showTopMenu = false
                            showSeriesCoverSheet = true
                        }
                    )
                    val curSeries = series
                    if (curSeries != null && sortedVolumes.isNotEmpty()) {
                        val targetCat = if (curSeries.category == "COMIC") MediaCategory.EBOOK else MediaCategory.COMIC
                        DropdownMenuItem(
                            text = { Text("转为「${targetCat.label}」分类") },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                            onClick = {
                                showTopMenu = false
                                scope.launch {
                                    container.libraryRepository.switchShelfItemCategory(
                                        ShelfItem.SeriesFolder(curSeries, sortedVolumes, sortedVolumes.first()),
                                        targetCat
                                    )
                                    Toast.makeText(context, "已转为${targetCat.label}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("解散合集（恢复为独立单书）") },
                        leadingIcon = { Icon(Icons.Default.FolderOff, contentDescription = null) },
                        onClick = {
                            showTopMenu = false
                            scope.launch {
                                container.libraryRepository.dissolveSeries(seriesId)
                                onBack()
                            }
                        }
                    )
                }
            }
        }

        // Clean Flat Editorial Series Header (zero nested cards)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(84.dp)
                        .height(118.dp)
                        .shadow(3.dp, RoundedCornerShape(6.dp))
                        .clip(RoundedCornerShape(6.dp))
                        .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                        .clickable { showSeriesCoverSheet = true }
                ) {
                    BookCoverThumb(
                        coverPath = series?.coverPath ?: sortedVolumes.firstOrNull()?.coverPath,
                        titleFallback = series?.title.orEmpty(),
                        formatHint = sortedVolumes.firstOrNull()?.format.orEmpty(),
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color(0xB8141816))
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("换封面", color = Color(0xFFF7F4EC), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = series?.title ?: "多册合集",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val readDone = sortedVolumes.count { it.isCompleted }
                    val catLabel = if (series?.category == "COMIC") "漫画" else "电子书"
                    Text(
                        text = "$catLabel · 共 ${sortedVolumes.size} 册 · 已读毕 $readDone 册",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val parentFolder = sortedVolumes.firstOrNull()?.filePath?.let { File(it).parentFile?.name }
                    if (!parentFolder.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "目录：$parentFolder",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    if (continueBook != null) {
                        Button(
                            onClick = { onOpenVolume(continueBook.id) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            val label = continueBook.volumeLabel.takeIf { it.isNotBlank() && it != "全一册" }
                                ?: continueBook.title
                            Text(
                                text = "续读 · $label",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "全帙目录 (${sortedVolumes.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { ascendingOrder = !ascendingOrder }) {
                Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (ascendingOrder) "正序" else "倒序")
            }
            IconButton(onClick = { useGridView = !useGridView }) {
                Icon(
                    imageVector = if (useGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                    contentDescription = "切换排列",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (useGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(displayedVolumes, key = { _, b -> b.id }) { _, vol ->
                    val isContinueTarget = vol.id == continueBook?.id && vol.lastReadAt > 0L
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenVolume(vol.id) }
                            .padding(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.71f)
                                .shadow(2.dp, RoundedCornerShape(6.dp))
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (isContinueTarget) 1.8.dp else 0.8.dp,
                                    color = if (isContinueTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(6.dp)
                                )
                        ) {
                            BookCoverThumb(
                                coverPath = vol.coverPath,
                                titleFallback = vol.volumeLabel.ifBlank { vol.title },
                                formatHint = vol.format,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isContinueTarget) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    shape = RoundedCornerShape(bottomEnd = 6.dp),
                                    modifier = Modifier.align(Alignment.TopStart)
                                ) {
                                    Text(
                                        text = "在读",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                    )
                                }
                            }
                            if (!vol.isCompleted && vol.progressPercent > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .background(Color.Black.copy(alpha = 0.28f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(vol.progressPercent.coerceIn(0.04f, 1f))
                                            .fillMaxHeight()
                                            .background(Color(0xFFE07A4B))
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = vol.volumeLabel.takeIf { it.isNotBlank() && it != "全一册" } ?: vol.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                vol.isCompleted -> "已读毕"
                                vol.progressPercent > 0.01f -> "在读 ${(vol.progressPercent * 100).toInt()}%"
                                else -> "未读"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (vol.isCompleted) FontWeight.Bold else FontWeight.Medium,
                            color = if (vol.isCompleted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(displayedVolumes, key = { _, b -> b.id }) { index, vol ->
                    val displayOrder = if (ascendingOrder) index + 1 else sortedVolumes.size - index
                    VolumeRowCard(
                        orderNumber = displayOrder,
                        volume = vol,
                        isActiveTarget = vol.id == continueBook?.id && vol.lastReadAt > 0L,
                        onClick = { onOpenVolume(vol.id) },
                        onChangeCover = { singleVolumeCoverTarget = vol },
                        onDetachFromSeries = {
                            scope.launch { container.libraryRepository.detachBookFromSeries(vol.id) }
                        },
                        onToggleComplete = {
                            scope.launch { container.libraryRepository.markBookCompletion(vol.id, !vol.isCompleted) }
                        }
                    )
                }
            }
        }
    }

    if (showSeriesCoverSheet && series != null) {
        CoverReplacementSheet(
            container = container,
            initialQuery = series?.title.orEmpty(),
            targetPrefixKey = "series_$seriesId",
            onCoverSaved = { newPath ->
                container.libraryRepository.updateSeriesCover(seriesId, newPath)
            },
            onDismiss = { showSeriesCoverSheet = false }
        )
    }

    singleVolumeCoverTarget?.let { targetVol ->
        CoverReplacementSheet(
            container = container,
            initialQuery = "${series?.title.orEmpty()} ${targetVol.volumeLabel}".trim(),
            targetPrefixKey = "book_${targetVol.id}",
            onCoverSaved = { newPath ->
                container.libraryRepository.updateBookCover(targetVol.id, newPath)
            },
            onDismiss = { singleVolumeCoverTarget = null }
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("重命名合集") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("合集名称") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRenameDialog = false
                        scope.launch { container.libraryRepository.renameSeries(seriesId, renameInput) }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun VolumeRowCard(
    orderNumber: Int,
    volume: BookEntity,
    isActiveTarget: Boolean,
    onClick: () -> Unit,
    onChangeCover: () -> Unit,
    onDetachFromSeries: () -> Unit,
    onToggleComplete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val rowBg = if (isActiveTarget) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f)
    } else {
        Color.Transparent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(5.dp))
            ) {
                BookCoverThumb(
                    coverPath = volume.coverPath,
                    titleFallback = volume.volumeLabel,
                    formatHint = volume.format,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "%02d".format(orderNumber),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = volume.volumeLabel.takeIf { it.isNotBlank() && it != "全一册" } ?: volume.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                val sizeMb = "%.1f MB".format(volume.fileSize / (1024f * 1024f))
                val unitDesc = if (volume.category == "COMIC") "${volume.totalUnits} 页" else "${volume.totalUnits} 章"
                Text(
                    text = "${volume.format} · $unitDesc · $sizeMb",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!volume.isCompleted && volume.progressPercent > 0.01f) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(volume.progressPercent.coerceIn(0.04f, 1f))
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }

            if (volume.isCompleted) {
                Text(
                    text = "已读毕",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else if (volume.progressPercent > 0.01f) {
                Text(
                    text = "${(volume.progressPercent * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "单册选项",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("更换此册封面") },
                        onClick = {
                            menuExpanded = false
                            onChangeCover()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (volume.isCompleted) "标记为未读" else "标记为已读毕") },
                        onClick = {
                            menuExpanded = false
                            onToggleComplete()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("移出合集（独立展示）") },
                        onClick = {
                            menuExpanded = false
                            onDetachFromSeries()
                        }
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        )
    }
}
