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
import com.example.ledger.data.AppSettingsBackup
import com.example.ledger.data.FullBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** 云同步总入口：连接配置、账单同步、记物同步、应用设置同步、全量备份同步 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSyncScreen(vm: AppViewModel, nav: NavHostController) {
    val cfg by vm.webDavConfig.collectAsState()
    val configured = cfg.url.isNotBlank() && cfg.username.isNotBlank() && cfg.password.isNotBlank()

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
                "通过 WebDAV 把备份上传到坚果云，各类同步各自独立。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            BackupCard(
                icon = Icons.Filled.CloudSync,
                title = "连接配置",
                desc = if (configured) "已配置：${cfg.url} · 点击修改" else "尚未配置，点击填写服务器、账号和应用密码",
                enabled = true,
                onClick = { nav.navigate("webDavConfig") }
            )
            BackupCard(
                icon = Icons.Filled.Payments,
                title = "账单同步",
                desc = "账单与附件的云端上传、恢复及自动同步设置",
                enabled = true,
                onClick = { nav.navigate("cloudSyncBills") }
            )
            BackupCard(
                icon = Icons.Filled.Inventory2,
                title = "记物同步",
                desc = "物品、物品分类与主图的云端上传、恢复及自动同步设置",
                enabled = true,
                onClick = { nav.navigate("cloudSyncItems") }
            )
            BackupCard(
                icon = Icons.Filled.SettingsBackupRestore,
                title = "应用设置同步",
                desc = "AI 密钥、自动分类规则与偏好设置的云端上传、恢复及退出前自动备份",
                enabled = true,
                onClick = { nav.navigate("cloudSyncSettings") }
            )
            BackupCard(
                icon = Icons.Filled.FolderZip,
                title = "全量备份同步",
                desc = "全量备份 Zip 的云端生成上传、下载与恢复，可选是否含图片",
                enabled = true,
                onClick = { nav.navigate("cloudSyncFull") }
            )
        }
    }
}

/**
 * 应用设置同步：云端上传 / 恢复应用设置 JSON，
 * 并提供「有修改后退出应用前自动备份」开关。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSyncSettingsScreen(
    vm: AppViewModel,
    nav: NavHostController,
    onThemeRestored: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }

    val cfg by vm.webDavConfig.collectAsState()
    val configured = cfg.url.isNotBlank() && cfg.username.isNotBlank() && cfg.password.isNotBlank()
    val autoBackupOnExit by vm.autoSyncSettingsOnExit.collectAsState()
    val cloudFile = "ledger-app-settings-auto.json"

    fun uploadSettings() {
        if (!configured) {
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true; resultText = null
            val r = runCatching { vm.uploadAppSettingsToCloud(cfg) }
            busy = false
            resultText = r.fold(
                onSuccess = { "✅ 应用设置已上传到云端：$it" },
                onFailure = { "❌ ${it.message ?: "上传失败"}" }
            )
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    fun downloadSettings() {
        if (!configured) {
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true; resultText = null
            val r = vm.downloadFromCloud(cfg, cloudFile)
            busy = false
            r.fold(
                onSuccess = { text ->
                    pendingText = text
                },
                onFailure = { resultText = "❌ ${it.message ?: "下载失败，云端可能还没有应用设置备份"}" }
            )
        }
    }

    fun confirmRestore() {
        val text = pendingText ?: return
        scope.launch {
            busy = true
            pendingText = null
            val r = runCatching { AppSettingsBackup.importJson(context, text) }.getOrNull()
            if (r != null) {
                vm.markAppSettingsSynced()
                vm.reloadAppSettings()
                val theme = context.getSharedPreferences("ledger_prefs", android.content.Context.MODE_PRIVATE)
                    .getInt("theme_mode", 0)
                onThemeRestored(theme)
            }
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认云端是有效的「应用设置备份」JSON 文件"
            } else {
                "✅ 已从云端恢复 ${r.files} 组设置、共 ${r.keys} 项（AI 密钥、匹配规则与偏好已生效）"
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("应用设置同步") },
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
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("⚠️ 含敏感信息，请妥善保管云端账号", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        "此同步包含 AI 服务密钥、WebDAV 应用密码、MCP 令牌与应用密码哈希，请仅上传到自己可信任的 WebDAV 目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            if (!configured) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.navigate("webDavConfig") }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("尚未配置 WebDAV，点此前往「连接配置」", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }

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
                        Icon(Icons.Filled.AutoMode, null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("有修改后退出应用前自动备份", style = MaterialTheme.typography.bodyMedium)
                        Text("应用设置有改动时，退出或切到后台前自动上传云端；无改动不重复上传",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    Switch(checked = autoBackupOnExit, onCheckedChange = { vm.setAutoSyncSettingsOnExit(it) })
                }
            }

            BackupCard(
                icon = Icons.Filled.CloudUpload,
                title = "上传应用设置到云端",
                desc = "把 AI 密钥、自动分类匹配规则与各项偏好上传为 JSON（$cloudFile）",
                enabled = !busy,
                onClick = { uploadSettings() }
            )
            BackupCard(
                icon = Icons.Filled.CloudDownload,
                title = "从云端恢复应用设置",
                desc = "下载云端应用设置 JSON，恢复后覆盖相同设置项，可选择确认",
                enabled = !busy,
                onClick = { downloadSettings() }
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
        }
    }

    pendingText?.let {
        AlertDialog(
            onDismissRequest = { pendingText = null },
            title = { Text("确认恢复云端应用设置？") },
            text = {
                Text("将用云端备份中的 AI 密钥、自动分类匹配规则及各项偏好覆盖当前相同设置项；账单与记物数据不受影响。")
            },
            confirmButton = { TextButton(onClick = { confirmRestore() }) { Text("恢复") } },
            dismissButton = { TextButton(onClick = { pendingText = null }) { Text("取消") } }
        )
    }
}

/** 全量备份同步：全量备份 Zip 的云端上传、下载与恢复 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSyncFullScreen(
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
    var showCloudZips by remember { mutableStateOf(false) }
    var cloudZipFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var includeImages by remember { mutableStateOf(true) }

    val cfg by vm.webDavConfig.collectAsState()
    val configured = cfg.url.isNotBlank() && cfg.username.isNotBlank() && cfg.password.isNotBlank()

    val zipUploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (!configured) {
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            busy = true
            resultText = null
            val r = runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取 Zip 文件")
                }
                // 校验是否为全量备份 Zip，避免上传错误文件
                FullBackup.readZip(bytes)
                val name = "ledger-full-backup-" +
                    SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".zip"
                vm.uploadZipToCloud(cfg, name, bytes).getOrThrow()
                name
            }
            busy = false
            resultText = r.fold(
                onSuccess = { "✅ 全量备份 Zip 已上传到云端：$it" },
                onFailure = { "❌ ${it.message ?: "上传失败"}" }
            )
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    fun uploadCurrentFull() {
        if (!configured) {
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true
            resultText = null
            val r = runCatching {
                val bytes = buildFullBackupZip(
                    vm, context, FullBackup.Options(includeImages = includeImages)
                )
                val name = "ledger-full-backup-" +
                    SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".zip"
                vm.uploadZipToCloud(cfg, name, bytes).getOrThrow()
                name
            }
            busy = false
            resultText = r.fold(
                onSuccess = { "✅ 全量备份 Zip 已上传到云端：$it${if (includeImages) "（含图片）" else "（不含图片）"}" },
                onFailure = { "❌ ${it.message ?: "上传失败"}" }
            )
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    fun loadCloudZips() {
        if (!configured) {
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true
            resultText = null
            val r = vm.listCloudBackups(cfg)
            busy = false
            r.fold(
                onSuccess = { all ->
                    cloudZipFiles = all.filter { it.startsWith("ledger-full-") && it.endsWith(".zip") }
                    if (cloudZipFiles.isEmpty()) resultText = "云端还没有全量备份 Zip 文件"
                    else showCloudZips = true
                },
                onFailure = { resultText = "❌ ${it.message ?: "读取云端失败"}" }
            )
        }
    }

    fun downloadCloudZip(name: String) {
        scope.launch {
            busy = true
            showCloudZips = false
            val r = runCatching {
                val bytes = vm.downloadZipFromCloud(cfg, name).getOrThrow()
                FullBackup.readZip(bytes)
            }
            busy = false
            r.fold(
                onSuccess = { pendingBundle = it },
                onFailure = { resultText = "❌ ${it.message ?: "下载失败"}" }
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
            title = { Text("全量备份同步") },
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
                "把全量备份（记物、账单与应用设置，可选是否含图片）生成 Zip 上传到 WebDAV，或上传本地已有 Zip、从云端下载恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Text(
                    "⚠️ 全量备份含 AI 密钥、WebDAV 应用密码、MCP 令牌等敏感信息，请仅上传到自己可信任的 WebDAV 目录。",
                    Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            if (!configured) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.navigate("webDavConfig") }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("尚未配置 WebDAV，点此前往「连接配置」", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            AttachmentSwitchCard(
                checked = includeImages,
                onCheckedChange = { includeImages = it },
                title = "备份包含图片"
            )
            BackupCard(
                icon = Icons.Filled.CloudUpload,
                title = "生成并上传全量备份",
                desc = if (includeImages)
                    "打包记物、账单、应用设置及图片生成 Zip 并上传到 WebDAV"
                else "打包记物、账单、应用设置（不含图片）生成 Zip 并上传到 WebDAV",
                enabled = !busy,
                onClick = { uploadCurrentFull() }
            )
            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "上传本地全量备份 Zip 到云端",
                desc = "选择本地已有的全量备份 Zip，校验后原样上传（是否含图片由该文件决定）",
                enabled = !busy,
                onClick = {
                    if (!configured) {
                        resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
                    } else {
                        zipUploadLauncher.launch("*/*")
                    }
                }
            )
            BackupCard(
                icon = Icons.Filled.CloudDownload,
                title = "从云端下载 / 恢复全量备份",
                desc = "列出云端全量备份 Zip，下载后可直接恢复记物、账单与应用设置",
                enabled = !busy,
                onClick = { loadCloudZips() }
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

    if (showCloudZips) {
        AlertDialog(
            onDismissRequest = { showCloudZips = false },
            title = { Text("选择云端全量备份 Zip") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    cloudZipFiles.forEach { name ->
                        ListItem(
                            headlineContent = { Text(name) },
                            leadingContent = { Icon(Icons.Filled.Description, null) },
                            modifier = Modifier.clickable { downloadCloudZip(name) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCloudZips = false }) { Text("关闭") } }
        )
    }
}

/** 账单 / 记物云同步详情页：固定一种类型，保留上传、恢复与自动同步设置 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudSyncKindScreen(vm: AppViewModel, nav: NavHostController, kind: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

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
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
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
            resultText = "❌ 请先到「云同步 → 连接配置」填写服务器、账号和应用密码"
            return
        }
        scope.launch {
            busy = true
            resultText = null
            val r = vm.listCloudBackups(cfg)
            busy = false
            r.fold(
                onSuccess = { all ->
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
            title = { Text("${scopeLabel}同步") },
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
                "通过 WebDAV 把${scopeLabel}备份到坚果云，可随时上传或恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            if (!configured) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.navigate("webDavConfig") }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("尚未配置 WebDAV，点此前往「连接配置」", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }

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
