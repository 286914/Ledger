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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.AppSettingsBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** 数据备份总入口：本地备份、云同步、应用设置备份集中在此 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataBackupScreen(nav: NavHostController) {
    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("数据备份") },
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
                "本地备份与云同步分别管理本机备份文件和 WebDAV 云端备份。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            BackupCard(
                icon = Icons.Filled.FileDownload,
                title = "本地备份",
                desc = "账单备份、记物备份、应用设置备份与全量备份",
                enabled = true,
                onClick = { nav.navigate("backup") }
            )
            BackupCard(
                icon = Icons.Filled.CloudSync,
                title = "云同步",
                desc = "连接配置、账单同步、记物同步、应用设置同步、全量备份同步",
                enabled = true,
                onClick = { nav.navigate("cloudSync") }
            )
        }
    }
}

/** 应用设置备份：导出/恢复 AI 密钥、自动分类匹配规则及其他设置 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsBackupScreen(
    vm: AppViewModel,
    nav: NavHostController,
    onThemeRestored: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }

    val fileName = remember {
        "ledger-app-settings-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".json"
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            resultText = null
            val ok = runCatching {
                val json = AppSettingsBackup.exportJson(context)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ 应用设置备份已导出（含 AI 密钥与自动分类匹配规则）"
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
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            busy = false
            if (text.isNullOrBlank()) {
                resultText = "❌ 文件为空或无法读取"
            } else {
                pendingText = text
            }
        }
    }

    fun confirmImport() {
        val text = pendingText ?: return
        scope.launch {
            busy = true
            pendingText = null
            val r = runCatching { AppSettingsBackup.importJson(context, text) }.getOrNull()
            if (r != null) {
                vm.reloadAppSettings()
                val theme = context.getSharedPreferences("ledger_prefs", android.content.Context.MODE_PRIVATE)
                    .getInt("theme_mode", 0)
                onThemeRestored(theme)
            }
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认是有效的「应用设置备份」JSON 文件"
            } else {
                "✅ 已恢复 ${r.files} 组设置、共 ${r.keys} 项（AI 密钥、匹配规则与偏好已生效）"
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("应用设置备份") },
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
                    Text("⚠️ 含敏感信息，请妥善保管", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        "此备份文件包含 AI 服务密钥、WebDAV 应用密码、MCP 令牌与应用密码哈希，请勿分享或上传到公开网盘。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            WhiteCard {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("备份内容", style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    Text("· AI 相关：识图 / 文本识别的密钥、服务地址与模型，自定义服务商列表",
                        style = MaterialTheme.typography.bodySmall)
                    Text("· 自动分类匹配规则：商户与商品说明的匹配规则及备注写法",
                        style = MaterialTheme.typography.bodySmall)
                    Text("· 连接与保护：WebDAV 配置、本地 MCP 配置、应用密码与指纹解锁",
                        style = MaterialTheme.typography.bodySmall)
                    Text("· 常用偏好：主题模式、字体大小、金额颜色、显示选项、月度预算、自动同步开关、临期天数、历史标签、当前账本等",
                        style = MaterialTheme.typography.bodySmall)
                    Text(
                        "账单与记物数据请使用「本地备份 → 账单备份 / 记物备份」或「云同步」，本备份只保存应用设置。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "导出应用设置备份",
                desc = "将上述设置打包保存为一个 JSON 文件",
                enabled = !busy,
                onClick = { exportLauncher.launch(fileName) }
            )
            BackupCard(
                icon = Icons.Filled.Download,
                title = "导入应用设置备份",
                desc = "从 JSON 文件恢复 AI 密钥、匹配规则与各项偏好",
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
        }
    }

    pendingText?.let {
        AlertDialog(
            onDismissRequest = { pendingText = null },
            title = { Text("确认恢复应用设置？") },
            text = {
                Text("将用备份中的 AI 密钥、自动分类匹配规则及各项偏好覆盖当前相同设置项；账单与记物数据不受影响。")
            },
            confirmButton = {
                TextButton(onClick = { confirmImport() }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { pendingText = null }) { Text("取消") } }
        )
    }
}
