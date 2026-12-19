package com.inkfolio.reader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.inkfolio.reader.data.local.BookEntity
import com.inkfolio.reader.data.repository.ShelfItem
import java.io.File
import kotlin.math.abs

private data class ClothCoverPalette(
    val clothBg: Color,
    val stitchColor: Color,
    val stampColor: Color,
    val slipBg: Color,
    val slipBorder: Color,
    val slipInk: Color
)

private val TraditionalClothPalettes = listOf(
    // 宣麻浅米 (Warm Flax Paper)
    ClothCoverPalette(
        clothBg = Color(0xFFE8DFCF),
        stitchColor = Color(0x471A1E1C),
        stampColor = Color(0xFF4B453C),
        slipBg = Color(0xFFFAF6EE),
        slipBorder = Color(0xFF8A7F6F),
        slipInk = Color(0xFF181B19)
    ),
    // 松烟靛青 (Indigo Book Cloth)
    ClothCoverPalette(
        clothBg = Color(0xFF263643),
        stitchColor = Color(0x52F2ECE1),
        stampColor = Color(0xFFD6CFC2),
        slipBg = Color(0xFFF8F4EB),
        slipBorder = Color(0xFF6B7780),
        slipInk = Color(0xFF172026)
    ),
    // 竹青古墨 (Deep Pine Cloth)
    ClothCoverPalette(
        clothBg = Color(0xFF233931),
        stitchColor = Color(0x4FF4EFE4),
        stampColor = Color(0xFFD5DED9),
        slipBg = Color(0xFFF8F4EB),
        slipBorder = Color(0xFF657870),
        slipInk = Color(0xFF15241E)
    ),
    // 素绢暖褐 (Ochre Hemp Paper)
    ClothCoverPalette(
        clothBg = Color(0xFFDCD0BC),
        stitchColor = Color(0x45221D18),
        stampColor = Color(0xFF4A4137),
        slipBg = Color(0xFFFAF6EE),
        slipBorder = Color(0xFF877B68),
        slipInk = Color(0xFF1E1A16)
    ),
    // 栗壳深褐 (Chestnut Cloth)
    ClothCoverPalette(
        clothBg = Color(0xFF3B2921),
        stitchColor = Color(0x4FF6ECE4),
        stampColor = Color(0xFFE0D2C7),
        slipBg = Color(0xFFF9F4EC),
        slipBorder = Color(0xFF7D6A60),
        slipInk = Color(0xFF241813)
    )
)

@Composable
fun BookCoverThumb(
    coverPath: String?,
    titleFallback: String,
    modifier: Modifier = Modifier,
    formatHint: String = ""
) {
    val file = coverPath?.let { File(it) }?.takeIf { it.exists() }
    if (file != null) {
        AsyncImage(
            model = file,
            contentDescription = titleFallback,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        ThreadBoundPaperCover(
            title = titleFallback,
            formatHint = formatHint,
            modifier = modifier
        )
    }
}

/**
 * Authentic Chinese Thread-Bound / Bunkobon Paper Cover ("线装文库本题签书衣")
 * Replaces generic linear-gradient fallback blocks with zero asset overhead.
 */
@Composable
private fun ThreadBoundPaperCover(
    title: String,
    formatHint: String,
    modifier: Modifier = Modifier
) {
    val palette = remember(title) {
        val idx = abs(title.ifBlank { "墨卷" }.hashCode()) % TraditionalClothPalettes.size
        TraditionalClothPalettes[idx]
    }
    val verticalSlipChars = remember(title) {
        val clean = title
            .replace(Regex("[（(【\\[].*?[）)】\\]]"), "")
            .trim()
            .ifBlank { title.trim().ifBlank { "无题藏书" } }
        clean.take(7).toCharArray().joinToString("\n")
    }

    Box(
        modifier = modifier
            .background(palette.clothBg)
    ) {
        // Left 4-hole traditional thread-binding spine
        Canvas(modifier = Modifier.fillMaxSize()) {
            val spineX = 9.dp.toPx()
            val strokePx = 1.dp.toPx()
            drawLine(
                color = palette.stitchColor,
                start = Offset(spineX, 0f),
                end = Offset(spineX, size.height),
                strokeWidth = strokePx
            )
            val knots = floatArrayOf(0.16f, 0.39f, 0.62f, 0.85f)
            for (ratio in knots) {
                val y = size.height * ratio
                drawLine(
                    color = palette.stitchColor,
                    start = Offset(0f, y),
                    end = Offset(spineX, y),
                    strokeWidth = strokePx
                )
            }
        }

        // Top-Right Title Slip (白宣题签框)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp, bottom = 24.dp)
                .background(palette.slipBg, RoundedCornerShape(2.dp))
                .border(0.8.dp, palette.slipBorder, RoundedCornerShape(2.dp))
                .padding(horizontal = 5.dp, vertical = 6.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Text(
                text = verticalSlipChars,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = palette.slipInk,
                textAlign = TextAlign.Center
            )
        }

        // Bottom-Left Subtle Stamp
        if (formatHint.isNotBlank()) {
            Text(
                text = formatHint.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = palette.stampColor,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 6.dp, end = 6.dp)
            )
        }
    }
}

/**
 * Slipcase-stepped series folder card optically baseline-aligned with SingleBookShelfCard.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StackedSeriesFolderCard(
    folder: ShelfItem.SeriesFolder,
    showFormatBadge: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coverShape = RoundedCornerShape(6.dp)
    val progress = folder.progressPercent.coerceIn(0f, 1f)
    val isCompleted = folder.books.isNotEmpty() && folder.series.readBookCount >= folder.books.size

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(2.dp)
    ) {
        // Shared bounding slot (0.71 aspect ratio; primary cover occupies [top=6dp, end=6dp])
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.71f)
        ) {
            // Slipcase Step Layer 2 (outermost top-right paper edge)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 6.dp, bottom = 6.dp)
                    .clip(coverShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.9.dp, MaterialTheme.colorScheme.outlineVariant, coverShape)
            )

            // Slipcase Step Layer 1 (middle stepped paper edge)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 3.dp, top = 3.dp, end = 3.dp, bottom = 3.dp)
                    .clip(coverShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.9.dp, MaterialTheme.colorScheme.outlineVariant, coverShape)
            )

            // Primary Front Cover (exact same bounds as SingleBookShelfCard)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 6.dp, end = 6.dp)
                    .shadow(2.5.dp, coverShape)
                    .clip(coverShape)
                    .border(
                        width = if (isSelected) 2.2.dp else 0.8.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = coverShape
                    )
            ) {
                BookCoverThumb(
                    coverPath = folder.series.coverPath,
                    titleFallback = folder.series.title,
                    formatHint = if (showFormatBadge) folder.activeBook.format else "",
                    modifier = Modifier.fillMaxSize()
                )

                // Restrained Dark Translucent Volume Count Pill
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xD1141816))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${folder.books.size} 册",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF7F4EC)
                    )
                }

                if (folder.isPinned) {
                    PinnedCornerDot(Modifier.align(Alignment.TopStart))
                }

                if (showFormatBadge && folder.series.coverPath != null) {
                    FormatMicroTag(
                        text = folder.activeBook.format,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                }

                // Edge-integrated active reading progress bar (hidden when 0% or completed)
                if (!isCompleted && progress > 0.01f) {
                    CoverEdgeProgressStrip(
                        progress = progress,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                if (isSelected) {
                    SelectionCheckOverlay(Modifier.align(Alignment.Center))
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = folder.series.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(1.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isCompleted) {
                Text(
                    text = "已读毕",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "全 ${folder.books.size} 册",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (folder.series.readBookCount > 0 || progress > 0.01f) {
                val activeLabel = folder.activeBook.volumeLabel
                    .takeIf { it.isNotBlank() && it != "全一册" }
                    ?: "读至 ${(progress * 100).toInt()}%"
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "${folder.series.readBookCount}/${folder.books.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "未读 · 共 ${folder.books.size} 册",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SingleBookShelfCard(
    book: BookEntity,
    showFormatBadge: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coverShape = RoundedCornerShape(6.dp)
    val progress = book.progressPercent.coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(2.dp)
    ) {
        // Exact same 0.71 slot & [top=6dp, end=6dp] inset as StackedSeriesFolderCard!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.71f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 6.dp, end = 6.dp)
                    .shadow(2.dp, coverShape)
                    .clip(coverShape)
                    .border(
                        width = if (isSelected) 2.2.dp else 0.8.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = coverShape
                    )
            ) {
                BookCoverThumb(
                    coverPath = book.coverPath,
                    titleFallback = book.title,
                    formatHint = if (showFormatBadge) book.format else "",
                    modifier = Modifier.fillMaxSize()
                )

                if (book.isPinned) {
                    PinnedCornerDot(Modifier.align(Alignment.TopStart))
                }

                if (showFormatBadge && book.coverPath != null) {
                    FormatMicroTag(
                        text = book.format,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                }

                if (!book.isCompleted && progress > 0.01f) {
                    CoverEdgeProgressStrip(
                        progress = progress,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                if (isSelected) {
                    SelectionCheckOverlay(Modifier.align(Alignment.Center))
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(1.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val unitText = if (book.category == "COMIC") "${book.totalUnits} 页" else "${book.totalUnits} 章"
            when {
                book.isCompleted -> {
                    Text(
                        text = "已读毕",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (book.totalUnits > 0) {
                        Text(
                            text = unitText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                progress > 0.01f -> {
                    Text(
                        text = "在读 ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (book.totalUnits > 0) {
                        Text(
                            text = unitText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    Text(
                        text = if (book.totalUnits > 0) "未读 · $unitText" else "未读",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfListRowItem(
    item: ShelfItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        Color.Transparent
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val coverPath = when (item) {
                is ShelfItem.SeriesFolder -> item.series.coverPath
                is ShelfItem.SingleBook -> item.book.coverPath
            }
            val fmt = when (item) {
                is ShelfItem.SeriesFolder -> item.activeBook.format
                is ShelfItem.SingleBook -> item.book.format
            }
            Box(
                modifier = Modifier
                    .width(50.dp)
                    .height(70.dp)
                    .shadow(1.5.dp, RoundedCornerShape(5.dp))
                    .clip(RoundedCornerShape(5.dp))
                    .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(5.dp))
            ) {
                BookCoverThumb(
                    coverPath = coverPath,
                    titleFallback = item.displayTitle,
                    formatHint = fmt,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item is ShelfItem.SeriesFolder) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            Text(
                                text = "${item.books.size} 册",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val detail = when (item) {
                    is ShelfItem.SeriesFolder -> {
                        if (item.series.readBookCount >= item.books.size && item.books.isNotEmpty()) {
                            "已读毕 · 全 ${item.books.size} 册"
                        } else {
                            "${item.activeBook.volumeLabel.ifBlank { item.activeBook.title }} · 已读 ${item.series.readBookCount}/${item.books.size} 册"
                        }
                    }
                    is ShelfItem.SingleBook -> {
                        when {
                            item.book.isCompleted -> "${item.book.format} · 已读毕"
                            item.book.progressPercent > 0.01f -> "${item.book.format} · 已读 ${(item.book.progressPercent * 100).toInt()}%"
                            else -> "${item.book.format} · 未读"
                        }
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "已选",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun CoverEdgeProgressStrip(
    progress: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(Color.Black.copy(alpha = 0.28f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0.04f, 1f))
                .fillMaxHeight()
                .background(Color(0xFFE07A4B))
        )
    }
}

@Composable
private fun PinnedCornerDot(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(5.dp)
            .size(19.dp)
            .clip(CircleShape)
            .background(Color(0xBA141816)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.PushPin,
            contentDescription = "已置顶",
            tint = Color(0xFFF7F4EC),
            modifier = Modifier.size(11.dp)
        )
    }
}

@Composable
private fun FormatMicroTag(
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .padding(start = 5.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xBA141816))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            color = Color(0xFFF7F4EC),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun SelectionCheckOverlay(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = "选中",
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}
