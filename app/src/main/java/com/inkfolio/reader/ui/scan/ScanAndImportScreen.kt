package com.inkfolio.reader.ui.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.inkfolio.reader.AppContainer
import com.inkfolio.reader.data.model.MediaCategory
import com.inkfolio.reader.domain.scanner.DiscoveredCandidate
import com.inkfolio.reader.domain.scanner.SampleLibraryGenerator
import kotlinx.coroutines.launch
import java.io.File

private fun hasFullStorageAccess(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

private sealed interface CandidateDisplayNode {
    val key: String
    data class SeriesGroupNode(
        val groupKey: String,
        val seriesTitle: String,
        val category: MediaCategory,
        val members: List<DiscoveredCandidate>
    ) : CandidateDisplayNode {
        override val key: String get() = "grp_$groupKey"
    }

    data class StandaloneNode(
        val item: DiscoveredCandidate
    ) : CandidateDisplayNode {
        override val key: String get() = "item_${item.path}"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScanAndImportScreen(
    container: AppContainer,
    onJumpToShelf: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val scanState by container.scanner.scanState.collectAsState()
    val prefs by container.preferencesRepository.preferencesFlow.collectAsState(
        initial = com.inkfolio.reader.data.repository.UserPreferences()
    )
    var hasStoragePerm by remember { mutableStateOf(hasFullStorageAccess(context)) }
    var candidateFilterQuery by remember { mutableStateOf("") }
    val expandedSeriesGroups = remember { mutableStateMapOf<String, Boolean>() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStoragePerm = hasFullStorageAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val legacyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasStoragePerm = granted
        if (granted) {
            scope.launch {
                container.scanner.scanForCandidates(
                    minFileSizeKb = prefs.minScanFileSizeKb,
                    scanImageFoldersAsComic = prefs.scanImageFoldersAsComic
                )
            }
        }
    }

    val multiFilePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val count = container.scanner.importFromSafUris(uris)
                Toast.makeText(context, "已导入所选 $count 册图书", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun requestAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = runCatching {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            }.getOrElse {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }
            runCatching { context.startActivity(intent) }
                .onFailure {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
        } else {
            legacyPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val quickFolders = remember {
        val ext = Environment.getExternalStorageDirectory()
        listOf(
            "Download (下载)" to File(ext, "Download"),
            "Quark (夸克下载)" to File(ext, "Download/QuarkDownloads"),
            "BaiduNetdisk (百度网盘)" to File(ext, "BaiduNetdisk"),
            "Books (电子书)" to File(ext, "Books"),
            "Comics (漫画)" to File(ext, "Comics"),
            "Documents (文档)" to File(ext, "Documents")
        )
    }

    val candidates = scanState.discoveredCandidates
    val selectedCount = remember(candidates) { candidates.count { it.selected } }

    // Group >=2 volumes of same series together so 36 volumes of 進擊的巨人 or 106 eps of 谷围南亭
    // can be checked/unchecked with 1 tap or expanded to pick individual volumes!
    val displayNodes = remember(candidates, candidateFilterQuery) {
        val filtered = if (candidateFilterQuery.isBlank()) {
            candidates
        } else {
            val q = candidateFilterQuery.trim()
            candidates.filter {
                it.title.contains(q, true) || it.fileName.contains(q, true) || it.seriesTitle.contains(q, true)
            }
        }
        val byGroup = filtered.groupBy { "${it.category.name}::${it.seriesKey}" }
        val nodes = ArrayList<CandidateDisplayNode>()
        for ((gk, list) in byGroup) {
            if (list.size >= 2 && list.first().seriesKey.isNotBlank() && !list.first().isLikelyOfficeDoc) {
                nodes += CandidateDisplayNode.SeriesGroupNode(
                    groupKey = gk,
                    seriesTitle = list.first().seriesTitle,
                    category = list.first().category,
                    members = list
                )
            } else {
                list.forEach { nodes += CandidateDisplayNode.StandaloneNode(it) }
            }
        }
        nodes
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 14.dp,
                bottom = if (candidates.isNotEmpty()) 96.dp else 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("本地导入", style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "图文智能分流 · 同名自动归帙",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }

            if (!hasStoragePerm) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "开启「本地文件访问权限」即可全盘扫描挑选",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "纯本地离线检索，自动排除系统缓存与游戏模组包。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(onClick = { requestAllFilesPermission() }) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("前往开启存储权限")
                            }
                        }
                    }
                }
            }

            // Scan Control Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.70f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Button(
                            enabled = !scanState.isScanning && !scanState.isImporting,
                            onClick = {
                                if (!hasStoragePerm) {
                                    requestAllFilesPermission()
                                } else {
                                    scope.launch {
                                        container.scanner.scanForCandidates(
                                            minFileSizeKb = prefs.minScanFileSizeKb,
                                            scanImageFoldersAsComic = prefs.scanImageFoldersAsComic
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (scanState.isScanning) "正在高速检索..." else "一键扫描全盘（扫描后自行挑选导入）")
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickFolders.forEach { (label, folder) ->
                                AssistChip(
                                    enabled = !scanState.isScanning && !scanState.isImporting,
                                    onClick = {
                                        if (!hasStoragePerm) {
                                            requestAllFilesPermission()
                                        } else {
                                            scope.launch {
                                                container.scanner.scanForCandidates(
                                                    minFileSizeKb = prefs.minScanFileSizeKb,
                                                    scanImageFoldersAsComic = prefs.scanImageFoldersAsComic,
                                                    customRoots = listOf(folder)
                                                )
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }

                        if (scanState.isScanning || scanState.isImporting || scanState.scannedFilesCount > 0 || scanState.importedBooksCount > 0) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = scanState.statusMessage,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (scanState.isScanning || scanState.isImporting) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    } else if (scanState.importedBooksCount > 0 && candidates.isEmpty()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        FilledTonalButton(onClick = onJumpToShelf) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("前往书架开始阅读")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ======================== PICK-AND-CHOOSE CANDIDATE LIST ========================
            if (candidates.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "挑选要导入的图书（共发现 ${candidates.size} 册，已勾选 $selectedCount 册）",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "提示：点击右侧「漫画/电子书」胶囊标签可在导入前直接修改分类",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = false,
                                    onClick = { container.scanner.batchSelectByFilter("ALL") },
                                    label = { Text("全选") }
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = { container.scanner.batchSelectByFilter("NONE") },
                                    label = { Text("全不选") }
                                )
                                val comicTotal = candidates.count { it.category == MediaCategory.COMIC }
                                FilterChip(
                                    selected = false,
                                    onClick = { container.scanner.batchSelectByFilter("COMIC") },
                                    label = { Text("仅选漫画 ($comicTotal)") }
                                )
                                val ebookTotal = candidates.count { it.category == MediaCategory.EBOOK && !it.isLikelyOfficeDoc }
                                FilterChip(
                                    selected = false,
                                    onClick = { container.scanner.batchSelectByFilter("EBOOK") },
                                    label = { Text("仅选电子书 ($ebookTotal)") }
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = candidateFilterQuery,
                                onValueChange = { candidateFilterQuery = it },
                                placeholder = { Text("在扫描结果中筛选书名...") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                items(displayNodes, key = { it.key }) { node ->
                    when (node) {
                        is CandidateDisplayNode.SeriesGroupNode -> {
                            val isExpanded = expandedSeriesGroups[node.groupKey] == true
                            val selInGroup = node.members.count { it.selected }
                            val toggleState = when (selInGroup) {
                                0 -> ToggleableState.Off
                                node.members.size -> ToggleableState.On
                                else -> ToggleableState.Indeterminate
                            }
                            val groupPaths = remember(node.members) { node.members.map { it.path }.toSet() }

                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 1.dp,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedSeriesGroups[node.groupKey] = !isExpanded
                                            }
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TriStateCheckbox(
                                            state = toggleState,
                                            onClick = {
                                                val target = toggleState != ToggleableState.On
                                                container.scanner.toggleGroupSelection(groupPaths, target)
                                            }
                                        )
                                        Icon(
                                            Icons.Default.FolderCopy,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${node.seriesTitle}（自动合并合集）",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val totalMb = node.members.sumOf { it.fileSize } / (1024.0 * 1024.0)
                                            Text(
                                                text = "已选 $selInGroup / ${node.members.size} 册 · 共 ${"%.1f".format(totalMb)} MB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        CategoryBadgePill(
                                            category = node.category,
                                            onClick = {
                                                node.members.forEach { m ->
                                                    container.scanner.flipCandidateCategory(m.path)
                                                }
                                            }
                                        )
                                        IconButton(
                                            onClick = { expandedSeriesGroups[node.groupKey] = !isExpanded }
                                        ) {
                                            Icon(
                                                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = "展开分册"
                                            )
                                        }
                                    }

                                    if (isExpanded) {
                                        HorizontalDivider()
                                        Column(modifier = Modifier.padding(start = 20.dp, end = 8.dp, bottom = 8.dp)) {
                                            node.members.forEach { member ->
                                                CandidateSingleRow(
                                                    item = member,
                                                    onToggle = { container.scanner.toggleCandidateSelection(member.path) },
                                                    onFlipCategory = { container.scanner.flipCandidateCategory(member.path) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        is CandidateDisplayNode.StandaloneNode -> {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 1.dp,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CandidateSingleRow(
                                    item = node.item,
                                    onToggle = { container.scanner.toggleCandidateSelection(node.item.path) },
                                    onFlipCategory = { container.scanner.flipCandidateCategory(node.item.path) }
                                )
                            }
                        }
                    }
                }
            }

            // Secondary Manual Import & Demo Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("系统文件选择器 / 示例合集", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            enabled = !scanState.isScanning && !scanState.isImporting,
                            onClick = { multiFilePickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("手动从系统文件管理器多选文件直接导入")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FilledTonalButton(
                            enabled = !scanState.isScanning && !scanState.isImporting,
                            onClick = {
                                scope.launch {
                                    val root = SampleLibraryGenerator.generateDemoBooks(context)
                                    val files = root.walkTopDown().filter { it.isFile }.toList()
                                    container.scanner.importFilesDirectly(files)
                                    Toast.makeText(context, "已生成并导入多册示例书库", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("生成多册漫画(CBZ) + 多册电子书(EPUB)示例合集")
                        }
                    }
                }
            }
        }

        // Sticky Bottom Confirm Import Bar when candidates are present!
        if (candidates.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 10.dp,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已勾选 $selectedCount 册",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "未勾选文件不会进入书架",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        enabled = selectedCount > 0 && !scanState.isImporting,
                        onClick = {
                            scope.launch {
                                val count = container.scanner.confirmImportSelectedCandidates()
                                if (count > 0) {
                                    Toast.makeText(context, "已成功导入 $count 册所选图书！", Toast.LENGTH_SHORT).show()
                                    onJumpToShelf()
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (scanState.isImporting) "导入中..." else "确认导入 ($selectedCount)")
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateSingleRow(
    item: DiscoveredCandidate,
    onToggle: () -> Unit,
    onFlipCategory: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = item.selected, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val mb = "%.1f MB".format(item.fileSize / (1024.0 * 1024.0))
            val unitStr = if (item.category == MediaCategory.COMIC) "${item.unitCount}页" else "${item.unitCount}章/页"
            val officeTag = if (item.isLikelyOfficeDoc) " · 疑似文档(默认未选)" else ""
            Text(
                text = "${item.format.displayName} · $unitStr · $mb$officeTag",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        CategoryBadgePill(category = item.category, onClick = onFlipCategory)
    }
}

@Composable
private fun CategoryBadgePill(
    category: MediaCategory,
    onClick: () -> Unit
) {
    val isComic = category == MediaCategory.COMIC
    Surface(
        color = if (isComic) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (isComic) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = category.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
