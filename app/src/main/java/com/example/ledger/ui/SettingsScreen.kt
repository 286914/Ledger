package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
                title = { Text("我的") }
            )
        }
    ) { pad ->
        Column(
            // 底部留白放在滚动内容的内边距里，精确等于 MainBottomSpace，不受 Arrangement.spacedBy 影响
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = mainBottomSpace()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- 资产入口 ----------
            val summary by vm.assetSummary.collectAsState()
            Surface(
                Modifier.fillMaxWidth().clickable { nav.navigate("assets") },
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.AccountBalanceWallet, null, Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("资产", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "净资产 ¥${fmtAsset(summary.netWorth)}  ·  总资产 ¥${fmtAsset(summary.totalAssets)}" +
                                if (summary.totalLiabilities > 0) "  ·  负债 ¥${fmtAsset(summary.totalLiabilities)}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                }
            }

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
                    SettingItem(
                        icon = Icons.Filled.Tune,
                        title = "更多设置",
                        subtitle = "金额颜色、显示选项、标签与周期记账",
                        onClick = { nav.navigate("moreSettings") }
                    )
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

/** 更多设置：金额颜色、显示偏好与周期记账集中在此页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSettingsScreen(vm: AppViewModel, nav: NavHostController) {
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent),
                title = { Text("更多设置") },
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
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    val amountColorMode by vm.amountColorMode.collectAsState()
                    SettingItem(
                        icon = Icons.Filled.Payments,
                        title = "金额颜色",
                        subtitle = amountColorLabel(amountColorMode),
                        onClick = { nav.navigate("amountColorSettings") }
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
                        val simpleCategoryLabels by vm.simpleCategoryLabels.collectAsState()
                        SettingSwitch(
                            icon = Icons.Filled.Label,
                            title = "分类精简显示",
                            subtitle = "有二级分类的账单不显示一级分类",
                            checked = simpleCategoryLabels,
                            onCheckedChange = { vm.setSimpleCategoryLabels(it) }
                        )
                        HorizontalDivider()
                        val showCalendarLunar by vm.showCalendarLunar.collectAsState()
                        SettingSwitch(
                            icon = Icons.Filled.CalendarMonth,
                            title = "日历显示农历信息",
                            subtitle = "无账单日期显示农历、节日与节气",
                            checked = showCalendarLunar,
                            onCheckedChange = { vm.setShowCalendarLunar(it) }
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
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.Refresh,
                        title = "周期记账",
                        subtitle = "固定周期自动生成账单",
                        onClick = { nav.navigate("recurringRules") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingItem(
                        icon = Icons.Filled.Label,
                        title = "标签管理",
                        subtitle = "新增、重命名与删除账单标签",
                        onClick = { nav.navigate("tagManage") }
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    val appPasswordEnabled by vm.appPasswordEnabled.collectAsState()
                    SettingItem(
                        icon = Icons.Filled.Lock,
                        title = "密码保护",
                        subtitle = if (appPasswordEnabled) "已开启" else "未开启",
                        onClick = { nav.navigate("appLockSettings") }
                    )
                }
            }
        }
    }
}

/** 密码保护设置页：设置/修改/关闭 6 位数字密码，指纹解锁与自动锁定延迟 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLockSettingsScreen(vm: AppViewModel, nav: NavHostController) {
    val enabled by vm.appPasswordEnabled.collectAsState()
    val passwordLength by vm.appPasswordLength.collectAsState()
    val biometricEnabled by vm.biometricEnabled.collectAsState()
    val delayMinutes by vm.autoLockDelayMinutes.collectAsState()
    val context = LocalContext.current
    val activity = context as? androidx.fragment.app.FragmentActivity
    var biometricLabel by remember { mutableStateOf(BiometricAuth.availability(context)) }
    // 从系统设置录入/删除指纹后返回本页时自动刷新可用状态
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        biometricLabel = BiometricAuth.availability(context)
    }
    // 1=设置新密码 2=修改密码 3=关闭密码保护
    var dialogMode by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent),
                title = { Text("密码保护") },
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
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when {
                            !enabled -> "未开启密码保护"
                            passwordLength != 6 -> "已开启密码保护（旧密码 $passwordLength 位，修改后升级为 6 位）"
                            else -> "已开启密码保护（6 位数字密码）"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "开启后，每次打开应用切回前台都需要输入 6 位数字密码，防止他人直接查看账单明细。密码以加盐哈希保存，不存明文；忘记密码只能清除应用数据重置。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { dialogMode = if (enabled) 2 else 1 },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (enabled) "修改密码" else "设置密码") }
                        if (enabled) {
                            OutlinedButton(
                                onClick = { dialogMode = 3 },
                                modifier = Modifier.weight(1f)
                            ) { Text("关闭密码保护") }
                        }
                    }
                }
            }

            if (enabled) {
                SectionTitle("快速解锁")
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        if (biometricLabel == null) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Fingerprint, null,
                                        tint = MaterialTheme.colorScheme.outline)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("指纹解锁", style = MaterialTheme.typography.bodyMedium)
                                    Text("当前设备未录入指纹或不允许应用使用指纹识别",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline)
                                }
                                Switch(checked = false, enabled = false, onCheckedChange = {})
                            }
                        } else {
                            SettingSwitch(
                                icon = Icons.Filled.Fingerprint,
                                title = "使用${biometricLabel}解锁",
                                subtitle = "开启后可通过系统指纹验证快速解锁",
                                checked = biometricEnabled,
                                onCheckedChange = { want ->
                                    if (!want) {
                                        vm.setBiometricEnabled(false)
                                    } else if (activity != null) {
                                        BiometricAuth.authenticate(
                                            activity,
                                            subtitle = "验证${biometricLabel}以开启快速解锁",
                                            onSuccess = {
                                                vm.setBiometricEnabled(true)
                                                android.widget.Toast.makeText(
                                                    activity, "已开启${biometricLabel}解锁",
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            onError = { msg ->
                                                android.widget.Toast.makeText(
                                                    activity, "验证失败：$msg",
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    }
                }

                SectionTitle("自动锁定")
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column {
                        listOf(0 to "立即锁定", 1 to "离开 1 分钟后", 5 to "离开 5 分钟后", 15 to "离开 15 分钟后")
                            .forEachIndexed { index, (value, label) ->
                                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                SettingRadioRow(
                                    label = label,
                                    selected = delayMinutes == value,
                                    onClick = { vm.setAutoLockDelayMinutes(value) }
                                )
                            }
                    }
                }
            }
        }
    }

    if (dialogMode != 0) {
        AppPasswordDialog(
            mode = dialogMode,
            onDismiss = { dialogMode = 0 },
            onVerify = { vm.verifyAppPassword(it) },
            onSetPassword = { vm.setAppPassword(it) },
            onClearPassword = { vm.clearAppPassword() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPasswordDialog(
    mode: Int,
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean,
    onSetPassword: (String) -> Boolean,
    onClearPassword: () -> Unit
) {
    var current by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val needCurrent = mode == 2 || mode == 3
    val needNew = mode == 1 || mode == 2
    val numOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(when (mode) {
                1 -> "设置密码"
                2 -> "修改密码"
                else -> "关闭密码保护"
            })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (needCurrent) {
                    OutlinedTextField(
                        value = current,
                        onValueChange = { current = it.filter { c -> c.isDigit() }.take(6); error = "" },
                        label = { Text("当前密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = numOptions,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (needNew) {
                    OutlinedTextField(
                        value = first,
                        onValueChange = { first = it.filter { c -> c.isDigit() }.take(6); error = "" },
                        label = { Text("新密码（6 位数字）") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = numOptions,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = second,
                        onValueChange = { second = it.filter { c -> c.isDigit() }.take(6); error = "" },
                        label = { Text("确认新密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = numOptions,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (error.isNotBlank()) {
                    Text(error, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (needCurrent && !onVerify(current)) {
                    error = "当前密码不正确"; return@TextButton
                }
                if (needNew) {
                    when {
                        first.length != 6 -> error = "密码需为 6 位数字"
                        first != second -> error = "两次输入的密码不一致"
                        else -> { onSetPassword(first); onDismiss() }
                    }
                } else {
                    onClearPassword(); onDismiss()
                }
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private val FONT_SCALE_LABELS = listOf("小", "标准", "大", "超大", "特大")
private val FONT_SCALE_VALUES = listOf(0.9f, 1.0f, 1.1f, 1.2f, 1.3f)
private val THEME_MODE_LABELS = listOf("跟随系统", "浅色", "深色")

fun fontScaleLabel(level: Int): String = FONT_SCALE_LABELS.getOrElse(level.coerceIn(0, 4)) { "标准" }
fun fontScaleValue(level: Int): Float = FONT_SCALE_VALUES.getOrElse(level.coerceIn(0, 4)) { 1.0f }
fun themeModeLabel(mode: Int): String = THEME_MODE_LABELS.getOrElse(mode.coerceIn(0, 2)) { "跟随系统" }
fun amountColorLabel(mode: Int): String = if (mode == 1) "支出绿 · 收入红" else "支出红 · 收入绿"

/** 金额颜色独立选择页：两种配色方案，点选即全局生效 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmountColorSettingsScreen(vm: AppViewModel, nav: NavHostController) {
    val mode by vm.amountColorMode.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("金额颜色") },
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
            SectionTitle("配色方案")
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    listOf(
                        0 to "支出红 · 收入绿",
                        1 to "支出绿 · 收入红"
                    ).forEachIndexed { index, (value, label) ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SettingRadioRow(
                            label = label,
                            selected = mode == value,
                            onClick = { vm.setAmountColorMode(value) }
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
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("餐饮 · 午餐", style = MaterialTheme.typography.bodyLarge)
                    Text("-¥ 28.50", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = expenseAmountColor())
                    Text("工资 · 基本工资", style = MaterialTheme.typography.bodyLarge)
                    Text("+¥ 8,000.00", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = incomeAmountColor())
                }
            }
        }
    }
}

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
