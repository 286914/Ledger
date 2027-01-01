package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.AppSettingsBackup
import com.example.ledger.data.FullBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** 全量备份：把记物、账单与应用设置打包成一个 Zip 文件，支持恢复与云端上传 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullBackupScreen(
    vm: AppViewModel,
    nav: NavHostController,
    onThemeRestored: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingBundle by remember { mutableStateOf<FullBackup.Bundle?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

    var includeItems by remember { mutableStateOf(true) }
    var includeBills by remember { mutableStateOf(true) }
    var includeSettings by remember { mutableStateOf(true) }
    var includeImages by remember { mutableStateOf(true) }

    val options = FullBackup.Options(includeItems, includeBills, includeSettings, includeImages)
    val atLeastOne = includeItems || includeBills || includeSettings
    val fileName = remember {
        "ledger-full-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".zip"
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (!atLeastOne) {
            resultText = "❌ 请至少选择一项备份内容"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            busy = true
            resultText = null
            val ok = runCatching {
                val bytes = buildFullBackupZip(vm, context, options)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ 全量备份 Zip 已导出到所选位置（$fileName）"
            else "❌ 导出失败，请重试"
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
            val r = runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取文件")
                }
                FullBackup.readZip(bytes)
            }
            busy = false
            r.fold(
                onSuccess = { pendingBundle = it },
                onFailure = { resultText = "❌ ${it.message ?: "不是有效的全量备份 Zip"}" }
            )
        }
    }

    fun doRestore(replace: Boolean) {
        val bundle = pendingBundle ?: return
        scope.launch {
            busy = true
            pendingBundle = null
            showReplaceConfirm = false
            resultText = restoreFullBackupBundle(vm, context, bundle, replace, onThemeRestored)
            busy = false
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("全量备份") },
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
                "把记物、账单与应用设置打包成一个 Zip 压缩文件，一次备份全部数据；可在「云同步」中上传到云端。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            if (includeSettings) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("⚠️ 含敏感信息，请妥善保管", style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(
                            "勾选「应用设置」时，Zip 内含 AI 密钥、WebDAV 应用密码、MCP 令牌等，请勿分享到公开位置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            WhiteCard {
                Column {
                    FullBackupCheckRow("记物数据", "物品、物品分类与主图", includeItems) { includeItems = it }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    FullBackupCheckRow("账单数据", "账本、分类、账户、转账、账单与附件", includeBills) { includeBills = it }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    FullBackupCheckRow("应用设置", "AI 密钥、自动分类规则与各项偏好", includeSettings) { includeSettings = it }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    AttachmentSwitchCard(
                        checked = includeImages,
                        onCheckedChange = { includeImages = it },
                        title = "备份包含图片"
                    )
                }
            }

            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "导出全量备份 Zip",
                desc = buildString {
                    append("打包 ")
                    append(listOfNotNull(
                        if (includeItems) "记物" else null,
                        if (includeBills) "账单" else null,
                        if (includeSettings) "应用设置" else null
                    ).joinToString("、").ifBlank { "（未选择内容）" })
                    if (includeImages) append("，含图片") else append("，不含图片")
                },
                enabled = !busy && atLeastOne,
                onClick = { exportLauncher.launch(fileName) }
            )
            BackupCard(
                icon = Icons.Filled.Download,
                title = "从全量备份 Zip 恢复",
                desc = "选择本 App 导出的 Zip，按包内内容恢复记物、账单与应用设置",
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
            Text(
                "Zip 内文件：manifest.json、bills.csv、items.csv、app-settings.json（按所选内容生成）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    FullBackupRestoreDialogs(
        bundle = pendingBundle,
        showReplaceConfirm = showReplaceConfirm,
        onDismiss = { pendingBundle = null },
        onShowReplace = { showReplaceConfirm = true },
        onDismissReplace = { showReplaceConfirm = false },
        onRestore = { doRestore(it) }
    )
}

/** 全量备份恢复确认弹窗（本地 Zip 与云端 Zip 共用） */
@Composable
fun FullBackupRestoreDialogs(
    bundle: FullBackup.Bundle?,
    showReplaceConfirm: Boolean,
    onDismiss: () -> Unit,
    onShowReplace: () -> Unit,
    onDismissReplace: () -> Unit,
    onRestore: (Boolean) -> Unit
) {
    if (bundle != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("恢复全量备份？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("备份包含：${bundle.moduleNames.joinToString("、")}" +
                        if (bundle.options.includeImages) "（含图片）" else "（不含图片）")
                    Text("追加：保留现有数据，只加入备份里没有的内容。", style = MaterialTheme.typography.bodySmall)
                    Text("覆盖：清空对应数据后完全恢复，不可撤销。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = { onRestore(false) }) { Text("追加") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onShowReplace) {
                        Text("覆盖", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        )
    }
    if (showReplaceConfirm) {
        AlertDialog(
            onDismissRequest = onDismissReplace,
            title = { Text("⚠️ 确认覆盖？") },
            text = { Text("当前记物、账单数据会被清空并替换成备份内容，应用设置也会覆盖，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = { onDismissReplace(); onRestore(true) }) {
                    Text("确认覆盖", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismissReplace) { Text("取消") } }
        )
    }
}

/** 恢复 Zip 中的记物、账单与应用设置（IO 线程调用） */
suspend fun restoreFullBackupBundle(
    vm: AppViewModel,
    context: android.content.Context,
    bundle: FullBackup.Bundle,
    replace: Boolean,
    onThemeRestored: (Int) -> Unit
): String {
    val parts = mutableListOf<String>()
    var failed = false
    runCatching {
        if (bundle.billsCsv != null) {
            val r = vm.importCsv(bundle.billsCsv, replace, ImportScope.BILLS)
            parts.add("账单 ${r.records} 笔")
        }
        if (bundle.itemsCsv != null) {
            val r = vm.importCsv(bundle.itemsCsv, replace, ImportScope.ITEMS)
            parts.add("记物 ${r.items} 件")
        }
        if (bundle.settingsJson != null) {
            val r = runCatching { AppSettingsBackup.importJson(context, bundle.settingsJson) }.getOrNull()
            if (r != null) {
                vm.reloadAppSettings()
                val theme = context.getSharedPreferences("ledger_prefs", android.content.Context.MODE_PRIVATE)
                    .getInt("theme_mode", 0)
                onThemeRestored(theme)
                parts.add("应用设置 ${r.keys} 项")
            } else {
                failed = true
                parts.add("应用设置恢复失败")
            }
        }
    }.onFailure { failed = true }
    val mode = if (replace) "覆盖" else "追加"
    return (if (failed) "⚠️ " else "✅ ") +
        "${mode}恢复完成：${parts.joinToString("、")}" +
        if (failed) "（部分内容失败，请检查文件）" else ""
}

@Composable
private fun FullBackupCheckRow(
    title: String,
    sub: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(sub, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** 生成全量备份 Zip 字节（IO 线程调用） */
suspend fun buildFullBackupZip(
    vm: AppViewModel,
    context: android.content.Context,
    options: FullBackup.Options
): ByteArray = withContext(Dispatchers.IO) {
    val bills = if (options.includeBills) vm.exportBillsCsv(options.includeImages) else null
    val items = if (options.includeItems) vm.exportItemsCsv(options.includeImages) else null
    val settings = if (options.includeSettings) AppSettingsBackup.exportJson(context) else null
    FullBackup.buildZip(options, bills, items, settings)
}
