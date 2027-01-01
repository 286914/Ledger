package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.CsvUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** 本地备份入口：账单备份 / 记物备份，各自跳转到对应备份页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(nav: NavHostController) {
    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("本地备份") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "账单与记物分开备份，选择对应类型进入导出或恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            BackupCard(
                icon = Icons.Filled.Payments,
                title = "账单备份",
                desc = "导出或导入账单专用 CSV 备份，可选包含附件图片",
                enabled = true,
                onClick = { nav.navigate("localBackupBills") }
            )
            BackupCard(
                icon = Icons.Filled.Inventory2,
                title = "记物备份",
                desc = "导出或导入记物专用 CSV 备份，可选包含物品主图",
                enabled = true,
                onClick = { nav.navigate("localBackupItems") }
            )
            BackupCard(
                icon = Icons.Filled.SettingsBackupRestore,
                title = "应用设置备份",
                desc = "保存 AI 密钥、自动分类匹配规则及各项应用偏好",
                enabled = true,
                onClick = { nav.navigate("appSettingsBackup") }
            )
            BackupCard(
                icon = Icons.Filled.Archive,
                title = "全量备份",
                desc = "记物、账单与应用设置打包成 Zip，可选是否含图片，并支持云端上传",
                enabled = true,
                onClick = { nav.navigate("fullBackup") }
            )
        }
    }
}

/** 账单 / 记物本地备份详情：固定一种类型，提供导出与导入 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalBackupKindScreen(vm: AppViewModel, nav: NavHostController, kind: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }
    val includeAttachments by vm.includeAttachmentsInBackup.collectAsState()

    val scopeOfKind = if (kind == 0) ImportScope.BILLS else ImportScope.ITEMS
    val scopeLabel = if (kind == 0) "账单" else "记物"

    val fileName = remember(kind) {
        val prefix = if (kind == 0) "ledger-bills" else "ledger-items"
        "$prefix-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".csv"
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            resultText = null
            val ok = runCatching {
                val csv = if (kind == 0) vm.exportBillsCsv(includeAttachments)
                else vm.exportItemsCsv(includeAttachments)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ ${scopeLabel}备份已导出到所选位置" else "❌ 导出失败，请重试"
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            resultText = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            busy = false
            handlePickedBackup(
                text,
                if (kind == 0) CsvUtil.BackupKind.BILLS else CsvUtil.BackupKind.ITEMS,
                { pendingText = it },
                { resultText = it }
            )
        }
    }

    fun doImport(replace: Boolean) {
        val text = pendingText ?: return
        scope.launch {
            busy = true
            pendingText = null
            val r = runCatching { vm.importCsv(text, replace, scopeOfKind) }.getOrNull()
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认备份文件完整"
            } else {
                val mode = if (replace) "覆盖" else "追加"
                buildString {
                    if (kind == 0) {
                        append("✅ ${mode}导入完成：分类 ${r.categories} 个，账单 ${r.records} 笔")
                        if (r.attachments > 0) append("\n恢复附件图片 ${r.attachments} 张")
                        if (r.skippedRecords > 0) append("\n跳过 ${r.skippedRecords} 笔（分类缺失）")
                        if (r.catErrors + r.recErrors > 0) append("\n有 ${r.catErrors + r.recErrors} 行格式异常已忽略")
                    } else {
                        append("✅ ${mode}导入完成：物品分类 ${r.itemCategories} 个，物品 ${r.items} 件")
                    }
                }
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("${scopeLabel}备份") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "此处导出或导入${scopeLabel}专用 CSV 备份，${scopeLabel}与另一类数据互不混用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            AttachmentSwitchCard(
                checked = includeAttachments,
                onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                title = if (kind == 0) "备份包含附件图片" else "备份包含物品主图"
            )

            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "导出${scopeLabel}备份",
                desc = when {
                    kind == 0 && includeAttachments -> "把所有账单、分类和附件图片保存到一个 CSV 文件"
                    kind == 0 -> "把所有账单、分类保存到一个 CSV 文件（不含图片）"
                    includeAttachments -> "把所有物品、物品分类和主图保存到一个 CSV 文件"
                    else -> "把所有物品、物品分类保存到一个 CSV 文件（不含主图）"
                },
                enabled = !busy,
                onClick = { exportLauncher.launch(fileName) }
            )
            BackupCard(
                icon = Icons.Filled.Download,
                title = "导入${scopeLabel}备份",
                desc = "从本地${scopeLabel}备份文件恢复，可选择追加或覆盖",
                enabled = !busy,
                onClick = { importLauncher.launch("*/*") }
            )

            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "提示：账单与记物的备份文件不能混用；导入时请选择对应类型。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    ImportModeDialogs(
        pendingText = pendingText,
        scopeLabel = scopeLabel,
        showReplaceConfirm = showReplaceConfirm,
        onPendingClear = { pendingText = null },
        onShowReplace = { showReplaceConfirm = true },
        onDismissReplace = { showReplaceConfirm = false },
        onImport = { doImport(it) }
    )
}

/** 校验文本是否为记账本备份，合法则交给回调进入导入流程，否则回传错误信息。 */
fun handlePickedText(
    text: String?,
    onValid: (String) -> Unit,
    onError: (String) -> Unit
) {
    if (text.isNullOrBlank()) {
        onError("❌ 文件为空或无法读取")
    } else if (CsvUtil.detectKind(text) == CsvUtil.BackupKind.UNKNOWN) {
        onError("❌ 不是记账本备份文件（缺少文件头）")
    } else {
        onValid(text)
    }
}

/** 校验备份文件类型是否与目标页面一致，避免账单/记物备份混用。 */
fun handlePickedBackup(
    text: String?,
    expected: CsvUtil.BackupKind,
    onValid: (String) -> Unit,
    onError: (String) -> Unit
) {
    val label = if (expected == CsvUtil.BackupKind.BILLS) "账单" else "记物"
    if (text.isNullOrBlank()) {
        onError("❌ 文件为空或无法读取")
    } else if (CsvUtil.detectKind(text) == CsvUtil.BackupKind.UNKNOWN) {
        onError("❌ 不是记账本备份文件（缺少文件头）")
    } else if (CsvUtil.detectKind(text) != expected) {
        onError("❌ 这不是${label}备份文件，请选择对应的${label}备份导入")
    } else {
        onValid(text)
    }
}

/** 选择导入方式 + 覆盖二次确认，本地备份与云同步共用 */
@Composable
fun ImportModeDialogs(
    pendingText: String?,
    scopeLabel: String,
    showReplaceConfirm: Boolean,
    onPendingClear: () -> Unit,
    onShowReplace: () -> Unit,
    onDismissReplace: () -> Unit,
    onImport: (Boolean) -> Unit
) {
    if (pendingText != null) {
        AlertDialog(
            onDismissRequest = onPendingClear,
            title = { Text("选择导入方式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("追加：保留现有${scopeLabel}数据，只加入备份里没有的内容（同名分类会合并）。",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("覆盖：清空当前所有${scopeLabel}数据，完全恢复成备份里的状态（含备份中的图片），不可撤销。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = { onImport(false) }) { Text("追加") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onShowReplace) {
                        Text("覆盖", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onPendingClear) { Text("取消") }
                }
            }
        )
    }
    if (showReplaceConfirm) {
        AlertDialog(
            onDismissRequest = onDismissReplace,
            title = { Text("⚠️ 确认覆盖？") },
            text = { Text("当前所有${scopeLabel}数据会被清空，替换成备份里的数据，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = { onDismissReplace(); onImport(true) }) {
                    Text("确认覆盖", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismissReplace) { Text("取消") } }
        )
    }
}

/** 本地备份与云同步共用的「包含图片」开关。title 可区分账单附件 / 物品主图 */
@Composable
fun AttachmentSwitchCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String = "备份包含附件图片"
) {
    WhiteCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                Alignment.Center
            ) {
                Icon(Icons.Filled.Image, null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (checked) "图片写入备份文件，体积更大、上传更慢"
                    else "仅文字数据，文件小、速度快",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

/** 备份/同步操作入口：与其他页面的设置行风格一致（白卡 + 图标 + 箭头） */
@Composable
fun BackupCard(
    icon: ImageVector,
    title: String,
    desc: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    WhiteCard {
        Row(
            Modifier.fillMaxWidth().clickable(enabled) { onClick() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                Alignment.Center
            ) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(desc, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
            Icon(Icons.Filled.ChevronRight, null, Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.outline)
        }
    }
}
