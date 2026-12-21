package com.example.ledger.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import java.io.File

/**
 * 附件管理：分别管理「识物」与「账单」两个模块的图片文件。
 * 展示各目录下所有图片，标注是否被数据库引用；未被引用的是删除记录后残留的孤儿图片，可一键清理。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AttachmentManageScreen(vm: AppViewModel, nav: NavHostController) {
    var tab by remember { mutableIntStateOf(0) } // 0=识物 1=账单
    var itemFiles by remember { mutableStateOf<List<AttachmentFileInfo>>(emptyList()) }
    var billFiles by remember { mutableStateOf<List<AttachmentFileInfo>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<AttachmentFileInfo?>(null) }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pendingDelete by remember { mutableStateOf<AttachmentFileInfo?>(null) }
    var pendingCleanOrphans by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        scanning = true
        itemFiles = vm.scanAttachmentFiles("items")
        billFiles = vm.scanAttachmentFiles("attachments")
        scanning = false
    }

    LaunchedEffect(Unit) { refresh() }

    // 当前 Tab 的数据统计（提到 Scaffold 外，供内容区与底部弹窗共用）
    val files = if (tab == 0) itemFiles else billFiles
    val orphans = files.filter { !it.referenced }
    val totalSize = files.sumOf { it.size }
    val orphanSize = orphans.sumOf { it.size }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("附件管理") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { refresh() } }) {
                        Icon(Icons.Filled.Refresh, "重新扫描")
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 },
                    text = { Text("识物图片 (${itemFiles.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 },
                    text = { Text("账单图片 (${billFiles.size})") })
            }

            // 统计卡 + 清理孤儿图片
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        StatCell("图片数", "${files.size}")
                        StatCell("占用空间", formatSize(totalSize))
                        StatCell("可清理", "${orphans.size} 张")
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { pendingCleanOrphans = true },
                        enabled = orphans.isNotEmpty() && !scanning,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Filled.DeleteSweep, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (orphans.isNotEmpty()) "清理 ${orphans.size} 张孤儿图片（${formatSize(orphanSize)}）" else "没有可清理的孤儿图片")
                    }
                    Text(
                        "孤儿图片：删除物品/账单后残留、已无任何记录引用的图片，清理不影响现有数据。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            if (scanning) {
                Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (files.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
                    Text(
                        if (tab == 0) "暂无实物图片" else "暂无账单图片",
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(files, key = { it.path }) { info ->
                        ImageTile(
                            info = info,
                            onClick = { preview = info },
                            onDelete = { pendingDelete = info }
                        )
                    }
                }
            }
        }
    }

    // 大图预览
    preview?.let { info ->
        ImagePreviewDialog(
            info = info,
            onDismiss = { preview = null },
            onDelete = { preview = null; pendingDelete = info },
            onZoom = {
                zoomBitmap = runCatching { BitmapFactory.decodeFile(info.path) }.getOrNull()
            },
            onOpenOwner = {
                if (info.ownerId != 0L) {
                    preview = null
                    val route = if (info.ownerKind == 1) "itemDetail/${info.ownerId}"
                                else "recordDetail/${info.ownerId}"
                    nav.navigate(route)
                }
            }
        )
    }

    // 全屏放大查看（点击预览弹窗内图片触发）
    zoomBitmap?.let { bmp ->
        FullScreenImageDialog(bmp, "附件图片", onDismiss = { zoomBitmap = null })
    }

    // 单张删除确认
    pendingDelete?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这张图片？") },
            text = {
                Text(
                    if (info.referenced)
                        "注意：这张图片仍被「${info.ownerLabel}」引用，删除后该记录将失去图片（记录本身保留）。"
                    else "将删除孤儿图片 ${info.name}，不影响任何记录。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        vm.deleteImageFiles(listOf(info.path))
                        pendingDelete = null
                        refresh()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    // 批量清理孤儿图片确认
    if (pendingCleanOrphans) {
        AlertDialog(
            onDismissRequest = { pendingCleanOrphans = false },
            title = { Text("清理孤儿图片") },
            text = { Text("将删除 ${orphans.size} 张无引用的图片，释放 ${formatSize(orphanSize)} 空间。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        vm.deleteImageFiles(orphans.map { it.path })
                        pendingCleanOrphans = false
                        refresh()
                    }
                }) { Text("清理", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingCleanOrphans = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun ImageTile(info: AttachmentFileInfo, onClick: () -> Unit, onDelete: () -> Unit) {
    val bmp = remember(info.path) {
        runCatching { BitmapFactory.decodeFile(info.path) }.getOrNull()
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .clickable(onClick = onClick),
                Alignment.Center
            ) {
                if (bmp != null) {
                    Image(
                        bmp.asImageBitmap(), null,
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text("图片已损坏", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
                // 引用状态角标
                Surface(
                    Modifier.align(Alignment.TopStart).padding(6.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (info.referenced) androidx.compose.ui.graphics.Color(0xFF2E7D32)
                            else MaterialTheme.colorScheme.error
                ) {
                    Text(
                        if (info.referenced) "使用中" else "孤儿",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (info.referenced) info.ownerLabel else "无引用",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (info.referenced) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.outline
                    )
                    Text(formatSize(info.size), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Delete, "删除", Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImagePreviewDialog(
    info: AttachmentFileInfo,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onZoom: () -> Unit,
    onOpenOwner: () -> Unit
) {
    val bmp = remember(info.path) {
        runCatching { BitmapFactory.decodeFile(info.path) }.getOrNull()
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (info.referenced) info.ownerLabel else "孤儿图片（无引用）",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Box(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp)),
                    Alignment.Center
                ) {
                    if (bmp != null) {
                        Image(
                            bmp.asImageBitmap(), null,
                            Modifier.fillMaxWidth().clickable(onClick = onZoom),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text("图片无法预览", color = MaterialTheme.colorScheme.outline)
                    }
                }
                Text(
                    "点击图片可放大查看",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text("文件：${info.name} · ${formatSize(info.size)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左下角：跳转对应账单/物品（仅被引用时显示）
                    if (info.referenced && info.ownerId != 0L) {
                        TextButton(onClick = onOpenOwner) {
                            Icon(
                                Icons.Filled.OpenInNew, null,
                                Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (info.ownerKind == 1) "查看物品" else "查看账单")
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row {
                        TextButton(onClick = onDelete) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(onClick = onDismiss) { Text("关闭") }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
