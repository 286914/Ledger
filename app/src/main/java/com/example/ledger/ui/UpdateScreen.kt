package com.example.ledger.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.UpdateClient
import kotlinx.coroutines.launch
import java.io.File

/**
 * 检查更新 / 更新页面。
 * - 顶部：当前版本 + 当前版本更新说明（本地内置说明，随版本维护）。
 * - 检测到新版本：显示目标版本更新日志（Gitee / GitHub Release body），可增量/全量下载并安装。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentName = remember { UpdateClient.currentVersionName(context) }
    val currentCode = remember { UpdateClient.currentVersionCode(context) }

    var checking by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<UpdateClient.ReleaseInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var hasUpdate by remember { mutableStateOf(false) }
    var checkedOnce by remember { mutableStateOf(false) }

    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var usePatch by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    BackHandler { nav.popBackStack() }

    suspend fun checkUpdate(showToast: Boolean) {
        checking = true
        error = null
        try {
            val r = UpdateClient.fetchLatest()
            release = r
            val newer = r.tag.isNotBlank() && UpdateClient.compareVersion(r.tag, currentName) > 0
            hasUpdate = newer
            checkedOnce = true
            if (showToast && !newer) {
                Toast.makeText(context, "已是最新版本", Toast.LENGTH_SHORT).show()
            }
        } catch (e: UpdateClient.UpdateException) {
            error = e.message
            checkedOnce = true
        }
        checking = false
    }

    // 进入页面自动检查一次
    LaunchedEffect(Unit) { checkUpdate(showToast = false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("检查更新") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { checkUpdate(showToast = true) } }, enabled = !checking) {
                        Icon(Icons.Filled.Refresh, "重新检查")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------- 当前版本 ----------
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("当前版本", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("v$currentName", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    Text("版本号 $currentCode · 更新来源：${release?.source ?: "Gitee / GitHub"} 双源自动选优",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("v$currentName 更新说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    CURRENT_FEATURES.forEach { line ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text("· ", color = MaterialTheme.colorScheme.primary)
                            Text(line, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // ---------- 检查状态 / 错误 ----------
            if (checking) {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("正在检查更新…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                }
            }

            error?.let { msg ->
                WhiteCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("检查更新失败", style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        Text(msg, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { scope.launch { checkUpdate(showToast = false) } }) { Text("重试") }
                    }
                }
            }

            // ---------- 已是最新 ----------
            if (checkedOnce && !checking && error == null && !hasUpdate && release != null) {
                WhiteCard {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("已是最新版本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("当前 v$currentName", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }

            // ---------- 有新版本 ----------
            if (hasUpdate && release != null) {
                val r = release!!
                WhiteCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary) {
                                Text("有新版本", color = MaterialTheme.colorScheme.onPrimary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(r.tag, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text(UpdateClient.formatPublished(r.publishedAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                        if (r.name.isNotBlank() && r.name != r.tag) {
                            Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider()
                        Text("本次更新内容", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val body = r.body.ifBlank { "作者未提供更新说明，可点击查看 ${r.source} 发布页。" }
                        body.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { raw ->
                            val line = raw.removePrefix("- ").removePrefix("* ").removePrefix("#").trim()
                            if (line.isNotBlank()) {
                                Row(Modifier.padding(vertical = 2.dp)) {
                                    Text("· ", color = MaterialTheme.colorScheme.primary)
                                    Text(line, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Text(
                            "在 ${r.source} 查看发布页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.htmlUrl)))
                            }
                        )
                    }
                }

                // 下载 / 安装区
                WhiteCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val patch = remember(r, currentCode) { UpdateClient.findPatchAsset(r, currentCode) }
                        val apk = remember(r) { UpdateClient.findApkAsset(r) }

                        when {
                            downloadedApk != null -> {
                                Text("新版本已下载完成", style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                Text(if (usePatch) "已使用增量更新合成安装包，节省流量" else "已下载完整安装包",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                                Button(
                                    onClick = {
                                        if (UpdateClient.needInstallPermission(context)) {
                                            Toast.makeText(context, "请允许本应用安装未知应用", Toast.LENGTH_LONG).show()
                                            context.startActivity(
                                                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                    Uri.parse("package:${context.packageName}"))
                                            )
                                        } else {
                                            UpdateClient.installApk(context, downloadedApk!!)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("安装更新") }
                            }

                            downloading -> {
                                Text(if (usePatch) "正在增量更新…" else "正在下载新版本…",
                                    style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(progress = progress / 100f, modifier = Modifier.fillMaxWidth())
                                Text("$progress%", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }

                            apk == null && patch == null -> {
                                Text("该版本未提供可下载的 APK 文件", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error)
                            }

                            else -> {
                                Text(
                                    if (patch != null) "检测到增量更新包，可节省下载流量；若无增量包将自动使用完整安装包。"
                                    else "提供完整安装包下载。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        downloading = true
                                        progress = 0
                                        error = null
                                        scope.launch {
                                            var success = false
                                            // 优先增量：差分包存在且合成成功即用，否则回退全量
                                            if (patch != null) {
                                                try {
                                                    usePatch = true
                                                    val pf = UpdateClient.download(context, patch.downloadUrl,
                                                        UpdateClient.patchAssetName(currentCode)) { progress = it }
                                                    val merged = UpdateClient.applyPatch(context, pf, currentCode) { progress = it }
                                                    downloadedApk = merged
                                                    success = true
                                                } catch (e: Exception) {
                                                    android.util.Log.w("UpdateScreen", "增量失败，回退全量：${e.message}")
                                                }
                                            }
                                            if (!success && apk != null) {
                                                try {
                                                    usePatch = false
                                                    val f = UpdateClient.download(context, apk.downloadUrl, "update-full.apk") { progress = it }
                                                    downloadedApk = f
                                                    success = true
                                                } catch (e: Exception) {
                                                    error = e.message ?: "下载失败"
                                                }
                                            }
                                            downloading = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (patch != null) "增量 / 下载更新" else "下载更新")
                                }
                            }
                        }
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 当前版本（v1.4.0）内置的功能说明，随版本手动维护，与 RELEASE_NOTES_v1.4.0.md 对齐。 */
private val CURRENT_FEATURES = listOf(
    "正式版 v1.3.1 → v1.4.0：新增「数据备份」入口，分为本地备份与云同步",
    "本地备份：账单备份、记物备份、应用设置备份、全量备份；账单/记物备份均可选是否包含图片",
    "应用设置备份：保存/恢复 AI 密钥、自动分类规则、WebDAV/MCP 配置、应用密码与显示偏好等 9 组设置",
    "全量备份：勾选记物/账单/应用设置及是否含图片，导出标准 Zip，支持追加或覆盖恢复",
    "云同步扩展应用设置同步与全量备份同步，支持「有修改后退出应用前自动备份」（无改动不重复上传）",
    "导入导出改为账单导入/账单导出/记物导入/记物导出四个独立入口",
    "账单导出新增 Excel / CSV 格式与账本、日期、类型、账户、标签、分类多选筛选，实时显示笔数与收支合计",
    "筛选项改为行式「当前选择 + 箭头」弹窗，统一样式；分类默认只列一级可展开二级，选项多时支持搜索",
    "「设置」改为「我的」并更换图标；分类名称超过 5 个字从第 5 字起省略"
)
