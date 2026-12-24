package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
fun SettingsScreen(vm: AppViewModel, nav: NavHostController, themeMode: Int) {
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent),
                title = { Text("设置") }
            )
        }
    ) { pad ->
        Column(
            // 底部留白放在滚动内容的内边距里，精确等于 MainBottomSpace，不受 Arrangement.spacedBy 影响
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = mainBottomSpace()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- 外观 ----------
            SectionTitle("外观")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    val fontScaleLevel by vm.fontScaleLevel.collectAsState()
                    SettingItem(
                        icon = Icons.Filled.Palette,
                        title = "主题模式",
                        subtitle = themeModeLabel(themeMode),
                        onClick = { nav.navigate("themeSettings") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.TextFields,
                        title = "字体大小",
                        subtitle = fontScaleLabel(fontScaleLevel),
                        onClick = { nav.navigate("fontSettings") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        val showBillTime by vm.showBillTime.collectAsState()
                        SettingSwitch(
                            icon = Icons.Filled.Schedule,
                            title = "明细显示账单时间",
                            subtitle = "在明细列表每条账单下显示账单时间",
                            checked = showBillTime,
                            onCheckedChange = { vm.setShowBillTime(it) }
                        )
                        HorizontalDivider()
                        val showNavLabels by vm.showNavLabels.collectAsState()
                        SettingSwitch(
                            icon = Icons.Filled.ViewModule,
                            title = "底部导航显示文字",
                            subtitle = "关闭后仅显示图标，导航栏自动收缩",
                            checked = showNavLabels,
                            onCheckedChange = { vm.setShowNavLabels(it) }
                        )
                    }
                }
            }

            // ---------- 智能 ----------
            SectionTitle("智能")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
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
                color = MaterialTheme.colorScheme.surface,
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

            // ---------- 更新（页面最底部） ----------
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                SettingItem(
                    icon = Icons.Filled.SystemUpdate,
                    title = "检查更新",
                    onClick = { nav.navigate("update") }
                )
            }
        }
    }
}

private val FONT_SCALE_LABELS = listOf("小", "标准", "大", "超大", "特大")
private val FONT_SCALE_VALUES = listOf(0.9f, 1.0f, 1.1f, 1.2f, 1.3f)
private val THEME_MODE_LABELS = listOf("跟随系统", "浅色", "深色")

fun fontScaleLabel(level: Int): String = FONT_SCALE_LABELS.getOrElse(level.coerceIn(0, 4)) { "标准" }
fun fontScaleValue(level: Int): Float = FONT_SCALE_VALUES.getOrElse(level.coerceIn(0, 4)) { 1.0f }
fun themeModeLabel(mode: Int): String = THEME_MODE_LABELS.getOrElse(mode.coerceIn(0, 2)) { "跟随系统" }

/** 主题模式独立选择页：从设置页「主题模式」点击进入 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsScreen(
    nav: NavHostController,
    themeMode: Int,
    onThemeChange: (Int) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("主题模式") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionTitle("选择主题")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    THEME_MODE_LABELS.forEachIndexed { index, label ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SettingRadioRow(
                            label = label,
                            selected = themeMode == index,
                            onClick = { onThemeChange(index) }
                        )
                    }
                }
            }
        }
    }
}

/** 字体大小独立选择页：五档（小 / 标准 / 大 / 超大 / 特大），点击即生效并实时预览 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontSettingsScreen(vm: AppViewModel, nav: NavHostController) {
    val fontScaleLevel by vm.fontScaleLevel.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("字体大小") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionTitle("字号档位")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    FONT_SCALE_LABELS.forEachIndexed { index, label ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SettingRadioRow(
                            label = label,
                            selected = fontScaleLevel == index,
                            onClick = { vm.setFontScaleLevel(index) }
                        )
                    }
                }
            }
            SectionTitle("效果预览")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("餐饮 · 午餐", style = MaterialTheme.typography.titleMedium)
                    Text("-¥ 28.50", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    Text("2026年12月24日 12:30 · 公司楼下",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun SettingRadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        RadioButton(selected = selected, onClick = onClick)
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
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.width(340.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("临期阈值", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Text("到期日剩余天数 ≤ 阈值时，物品标记为「临期」并出现在首页提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                // 五个预设天数一行排开
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { d ->
                        FilterChip(
                            selected = draft == d.toString(),
                            onClick = { draft = d.toString() },
                            label = { Text("$d 天", maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.filter { c -> c.isDigit() } },
                    label = { Text("自定义天数") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val v = draft.toIntOrNull()?.coerceIn(0, 3650) ?: 30
                        onConfirm(v)
                    }) { Text("确定") }
                }
            }
        }
    }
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
private fun SettingItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun SettingSwitch(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
