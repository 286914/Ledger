package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, nav: NavHostController, themeMode: Int, onThemeChange: (Int) -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("设置") }) }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- 外观 ----------
            SectionTitle("外观")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("主题模式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        val options = listOf("跟随系统" to 0, "浅色" to 1, "深色" to 2)
                        options.forEachIndexed { i, (label, value) ->
                            SegmentedButton(
                                selected = themeMode == value,
                                onClick = { onThemeChange(value) },
                                shape = SegmentedButtonDefaults.itemShape(i, options.size)
                            ) { Text(label) }
                        }
                    }
                }
            }

            // ---------- 智能 ----------
            SectionTitle("智能")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    SettingItem(
                        icon = Icons.Filled.SmartToy,
                        title = "AI 识别设置",
                        onClick = { nav.navigate("aiSettings") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.CloudSync,
                        title = "本地 MCP 服务",
                        onClick = { nav.navigate("mcpSettings") }
                    )
                }
            }

            // ---------- 数据 ----------
            SectionTitle("数据")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    SettingItem(
                        icon = Icons.Filled.Book,
                        title = "账本管理",
                        onClick = { nav.navigate("bookManage") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.Category,
                        title = "分类管理",
                        onClick = { nav.navigate("categories") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.Image,
                        title = "附件管理",
                        onClick = { nav.navigate("attachmentManage") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.FileDownload,
                        title = "本地备份",
                        onClick = { nav.navigate("backup") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.SwapHoriz,
                        title = "导入导出",
                        onClick = { nav.navigate("importExport") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.CloudSync,
                        title = "云同步",
                        onClick = { nav.navigate("cloudSync") }
                    )
                }
            }

            Text(
                "v0.0.1-rc2 · 识别记账日期时间统一为完整选择器、分类可修改；时间滚轮精确跟手；单实例避免双开；支持用本应用打开 CSV/Excel；图片点击放大；备注多行自适应。\n" +
                "v0.0.1-rc1 · 首个预发行版本：账单与记物双模块、AI 识图、附件管理、本地备份与 WebDAV 云同步、本地 MCP 服务。\n" +
                "v2.17.0 · 设置新增「附件管理」：识物/账单图片分模块查看、预览与清理孤儿图片；移除记物多选导出。\n" +
                "v2.16.3 · 记物多选新增统计与导出（选中物品备份），功能按钮间距收紧。\n" +
                "v2.16.2 · 记物多选时隐藏悬浮添加按钮与底部导航栏；多选操作按钮间距加大。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
        }
    }
}

/** 临期阈值选择弹窗：剩余天数 ≤ 阈值视为临期（记物页更多菜单调用） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryThresholdDialog(
    current: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(current.toString()) }
    val presets = listOf(7, 15, 30, 60, 90)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("临期阈值") },
        text = {
            Column {
                Text("到期日剩余天数 ≤ 阈值时，物品标记为「临期」并出现在首页提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { d ->
                        FilterChip(
                            selected = draft == d.toString(),
                            onClick = { draft = d.toString() },
                            label = { Text("$d 天") }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.filter { c -> c.isDigit() } },
                    label = { Text("自定义天数") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = draft.toIntOrNull()?.coerceIn(0, 3650) ?: 30
                onConfirm(v)
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingItem(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}
