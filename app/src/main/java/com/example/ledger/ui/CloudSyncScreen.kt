package com.example.ledger.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSyncScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

    // 同步类型：账单 / 记物，云端用文件名前缀区分
    var kind by remember { mutableIntStateOf(0) } // 0=账单 1=记物
    val scopeOfKind = if (kind == 0) ImportScope.BILLS else ImportScope.ITEMS
    val scopeLabel = if (kind == 0) "账单" else "记物"
    val prefix = if (kind == 0) "ledger-bills" else "ledger-items"

    val fileName = remember(kind) {
        "$prefix-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".csv"
    }

    val cfg by vm.webDavConfig.collectAsState()
    var showCloudFiles by remember { mutableStateOf(false) }
    var cloudFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    val includeAttachments by vm.includeAttachmentsInBackup.collectAsState()

    // 自动同步设置（账单/记物各有：改动自动同步 + 退出前自动同步）
    val autoSyncBillsChange by vm.autoSyncBillsOnChange.collectAsState()
    val autoSyncBillsExit by vm.autoSyncBillsOnExit.collectAsState()
    val autoSyncItemsChange by vm.autoSyncItemsOnChange.collectAsState()
    val autoSyncItemsExit by vm.autoSyncItemsOnExit.collectAsState()
    val dailyLimit by vm.dailySyncLimit.collectAsState()
    val todayCount by vm.todaySyncCount.collectAsState()
    LaunchedEffect(Unit) { vm.refreshTodaySyncCount() }

    val configured = cfg.url.isNotBlank() && cfg.username.isNotBlank() && cfg.password.isNotBlank()

    fun uploadCloud() {
        if (!configured) {
            resultText = "❌ 请先点上方「连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true
            resultText = null
            val r = vm.uploadToCloud(cfg, fileName, includeAttachments, scopeOfKind)
            busy = false
            resultText = r.fold(
                onSuccess = { "✅ 已上传${scopeLabel}备份到云端：$fileName" },
                onFailure = { "❌ ${it.message ?: "上传失败"}" }
            )
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    fun loadCloudFiles() {
        if (!configured) {
            resultText = "❌ 请先点上方「连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true
            resultText = null
            val r = vm.listCloudBackups(cfg)
            busy = false
            r.fold(
                onSuccess = { all ->
                    // 只显示当前类型的备份（账单 ledger-bills / 记物 ledger-items）
                    cloudFiles = all.filter { it.startsWith("$prefix-backup-") }
                    if (cloudFiles.isEmpty()) resultText = "云端还没有${scopeLabel}备份文件"
                    else showCloudFiles = true
                },
                onFailure = { resultText = "❌ ${it.message ?: "读取云端失败"}" }
            )
        }
    }

    fun downloadCloud(name: String) {
        scope.launch {
            busy = true
            showCloudFiles = false
            val r = vm.downloadFromCloud(cfg, name)
            busy = false
            r.fold(
                onSuccess = { text -> handlePickedText(text, { pendingText = it }, { resultText = it }) },
                onFailure = { resultText = "❌ ${it.message ?: "下载失败"}" }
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
                if (kind == 0) {
                    buildString {
                        append("✅ ${mode}导入完成：分类 ${r.categories} 个，账单 ${r.records} 笔")
                        if (r.attachments > 0) append("，恢复附件 ${r.attachments} 张")
                    }
                } else {
                    "✅ ${mode}导入完成：物品分类 ${r.itemCategories} 个，物品 ${r.items} 件"
                }
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("云同步") },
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
                "通过 WebDAV 把账单、记物分别备份到坚果云，各自独立文件，可随时上传或恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            // 连接配置入口：点击跳转到独立配置页
            BackupCard(
                icon = Icons.Filled.CloudSync,
                title = "连接配置",
                desc = if (configured) "已配置：${cfg.url} · 点击修改" else "尚未配置，点击填写服务器、账号和应用密码",
                enabled = true,
                onClick = { nav.navigate("webDavConfig") }
            )

            // 类型切换
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = kind == 0,
                    onClick = { kind = 0; resultText = null },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Filled.Payments, null, Modifier.size(18.dp)) }
                ) { Text("账单") }
                SegmentedButton(
                    selected = kind == 1,
                    onClick = { kind = 1; resultText = null },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Filled.Inventory2, null, Modifier.size(18.dp)) }
                ) { Text("记物") }
            }

            // 账单附件 / 物品主图都可通过此开关选择是否随备份上传
            AttachmentSwitchCard(
                checked = includeAttachments,
                onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                title = if (kind == 0) "备份包含附件图片" else "备份包含物品主图"
            )
            BackupCard(
                icon = Icons.Filled.CloudUpload,
                title = "上传${scopeLabel}到云端",
                desc = when {
                    kind == 0 && includeAttachments -> "把账单（含附件图片）以 CSV 上传到 WebDAV 目录"
                    kind == 0 -> "把账单（不含图片）以 CSV 上传到 WebDAV 目录"
                    includeAttachments -> "把物品及主图以 CSV 上传到 WebDAV 目录"
                    else -> "把物品（不含主图）以 CSV 上传到 WebDAV 目录"
                },
                enabled = !busy,
                onClick = { uploadCloud() }
            )
            BackupCard(
                icon = Icons.Filled.CloudDownload,
                title = "从云端恢复${scopeLabel}",
                desc = "列出云端${scopeLabel}备份文件，下载后可选追加或覆盖",
                enabled = !busy,
                onClick = { loadCloudFiles() }
            )

            // 当前类型的两个自动同步开关：改动自动同步 + 退出前自动同步
            val changeChecked = if (kind == 0) autoSyncBillsChange else autoSyncItemsChange
            val exitChecked = if (kind == 0) autoSyncBillsExit else autoSyncItemsExit
            WhiteCard {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            Alignment.Center
                        ) {
                            Icon(Icons.Filled.AutoMode, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("改动自动同步", style = MaterialTheme.typography.bodyMedium)
                            Text("${scopeLabel}有变动后自动上传（每天受次数限制）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                        Switch(
                            checked = changeChecked,
                            onCheckedChange = {
                                if (kind == 0) vm.setAutoSyncBillsOnChange(it)
                                else vm.setAutoSyncItemsOnChange(it)
                            }
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.secondary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("退出前自动同步", style = MaterialTheme.typography.bodyMedium)
                            Text("每次退出或切到后台前自动上传${scopeLabel}（每天受次数限制）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                        Switch(
                            checked = exitChecked,
                            onCheckedChange = {
                                if (kind == 0) vm.setAutoSyncBillsOnExit(it)
                                else vm.setAutoSyncItemsOnExit(it)
                            }
                        )
                    }
                }
            }

            // 全局：每日同步次数限制
            var limitMenu by remember { mutableStateOf(false) }
            val limitOptions = listOf(
                0 to "无限制", 1 to "每天 1 次", 2 to "每天 2 次",
                3 to "每天 3 次", 5 to "每天 5 次", 10 to "每天 10 次"
            )
            val limitLabel = limitOptions.firstOrNull { it.first == dailyLimit }?.second ?: "无限制"
            WhiteCard {
                Box {
                    Row(
                        Modifier.fillMaxWidth().clickable { limitMenu = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Numbers, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("每日同步次数限制", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "仅限制自动同步 · 今日已同步 $todayCount 次 · 当前：$limitLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.outline)
                    }
                    DropdownMenu(expanded = limitMenu, onDismissRequest = { limitMenu = false }) {
                        limitOptions.forEach { (value, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { vm.setDailySyncLimit(value); limitMenu = false }
                            )
                        }
                    }
                }
            }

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

    if (showCloudFiles) {
        AlertDialog(
            onDismissRequest = { showCloudFiles = false },
            title = { Text("选择云端${scopeLabel}备份文件") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    cloudFiles.forEach { name ->
                        ListItem(
                            headlineContent = { Text(name) },
                            leadingContent = { Icon(Icons.Filled.Description, null) },
                            modifier = Modifier.clickable { downloadCloud(name) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCloudFiles = false }) { Text("关闭") } }
        )
    }
}
