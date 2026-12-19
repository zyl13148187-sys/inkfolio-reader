package com.inkfolio.reader.ui.settings

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.repository.AppThemeMode
import com.inkfolio.reader.data.repository.ShelfItem
import com.inkfolio.reader.data.repository.UserPreferences
import kotlinx.coroutines.launch

@Composable
fun SettingsAndStatsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allBooks by container.libraryRepository.allBooksFlow.collectAsState(initial = emptyList())
    val shelfItems by container.libraryRepository.shelfItemsFlow.collectAsState(initial = emptyList())
    val prefs by container.preferencesRepository.preferencesFlow.collectAsState(initial = UserPreferences())

    var isReclassifying by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val comicCount = allBooks.count { it.category == "COMIC" }
    val ebookCount = allBooks.count { it.category == "EBOOK" }
    val completedCount = allBooks.count { it.isCompleted }
    val comicFolderCount = shelfItems.count { it is ShelfItem.SeriesFolder && it.category == "COMIC" }
    val ebookFolderCount = shelfItems.count { it is ShelfItem.SeriesFolder && it.category == "EBOOK" }
    val totalMinutes = allBooks.sumOf { it.readingTimeSeconds } / 60L

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // 1. Editorial Masthead
        item {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = "馆藏与设置",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "本地双核引擎",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }

        // 2. Ex-Libris Overview Section (flat hierarchy, zero nested cards)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = "累计沉浸阅读",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        if (totalMinutes >= 60L) {
                            val hoursText = "%.1f".format(totalMinutes / 60f)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = hoursText,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "小时 ($totalMinutes 分钟)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                        } else {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "$totalMinutes",
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "分钟",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "已读毕 / 总藏书",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "$completedCount",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = " / ${allBooks.size} 册",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 1.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(
                    thickness = 0.7.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Dual-color Collection Composition Bar
                val totalSafe = allBooks.size.coerceAtLeast(1)
                val comicWeight = if (allBooks.isEmpty()) 0.5f else (comicCount.toFloat() / totalSafe).coerceIn(0f, 1f)
                val ebookWeight = if (allBooks.isEmpty()) 0.5f else (1f - comicWeight).coerceIn(0f, 1f)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (allBooks.isNotEmpty()) {
                        if (comicWeight > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(comicWeight.coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        if (ebookWeight > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(ebookWeight.coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(9.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LegendDotLabel(
                        dotColor = MaterialTheme.colorScheme.primary,
                        text = if (comicFolderCount > 0) "漫画 $comicCount 册（$comicFolderCount 帙合集）" else "漫画 $comicCount 册"
                    )
                    LegendDotLabel(
                        dotColor = MaterialTheme.colorScheme.secondary,
                        text = if (ebookFolderCount > 0) "电子书 $ebookCount 册（$ebookFolderCount 帙）" else "电子书 $ebookCount 册"
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }

        // 3. Visual Paper & Ink Theme Swatch Selector
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = "纸墨主题",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(10.dp))

                val swatches = listOf(
                    Triple(AppThemeMode.WARM_PAPER, "宣纸", Color(0xFFF6F2EA)),
                    Triple(AppThemeMode.DARK_NIGHT, "松烟", Color(0xFF151918)),
                    Triple(AppThemeMode.E_INK, "水墨屏", Color(0xFFFFFFFF)),
                    Triple(AppThemeMode.DYNAMIC, "随系统", Color.Unspecified)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    swatches.forEach { (mode, shortName, previewColor) ->
                        val selected = prefs.appThemeMode == mode
                        val shape = RoundedCornerShape(9.dp)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else Color.Transparent
                                )
                                .border(
                                    width = if (selected) 1.8.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = shape
                                )
                                .clickable {
                                    scope.launch { container.preferencesRepository.updateAppTheme(mode) }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            ThemeSwatchCircle(mode = mode, solidColor = previewColor)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = shortName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }

        // 4. Clean Structured Setting & Maintenance Rows
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Row A: Format micro-badge toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "封面显示格式微标",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "在书架封面左下角展示 CBZ / EPUB / TXT 标签",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = prefs.showFormatBadge,
                        onCheckedChange = { show ->
                            scope.launch { container.preferencesRepository.updateShowFormatBadge(show) }
                        }
                    )
                }

                HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)

                // Row B: Content-ratio reclassification
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "图文占比分类校准",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "按图片与文字密度重分漫画/电子书并归并同名合集",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        OutlinedButton(
                            enabled = !isReclassifying,
                            onClick = {
                                scope.launch {
                                    isReclassifying = true
                                    val folders = container.libraryRepository.reclassifyAndRegroupExistingLibrary()
                                    isReclassifying = false
                                    Toast.makeText(
                                        context,
                                        "分类校准完成，当前共归并 $folders 帙合集",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (isReclassifying) "校准中..." else "重新校准",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (isReclassifying) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant)

                // Row C: Clear shelf index (non-destructive to files)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "清空书架索引",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "仅移除应用内记录，绝不删除手机本地原文件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.secondary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "清空记录",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空书架索引记录？") },
            text = {
                Text("仅清空应用内书架列表与索引记录，不会删除手机存储中的任何漫画或电子书原文件。清空后可前往「导入」自由挑选。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        scope.launch {
                            container.libraryRepository.clearEntireShelfRecords()
                            Toast.makeText(context, "已清空书架索引记录", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun LegendDotLabel(dotColor: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ThemeSwatchCircle(mode: AppThemeMode, solidColor: Color) {
    if (mode == AppThemeMode.DYNAMIC) {
        Canvas(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.dp, Color(0x44000000), CircleShape)
        ) {
            drawRect(color = Color(0xFFF6F2EA))
            val darkHalf = Path().apply {
                moveTo(size.width, 0f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path = darkHalf, color = Color(0xFF151918))
        }
    } else {
        val borderCol = if (mode == AppThemeMode.E_INK) Color.Black else Color(0x38000000)
        val borderW = if (mode == AppThemeMode.E_INK) 1.5.dp else 1.dp
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(solidColor)
                .border(borderW, borderCol, CircleShape)
        )
    }
}
