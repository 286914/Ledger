package com.example.ledger.ui

import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.*
import androidx.navigation.compose.*
import com.example.ledger.ui.theme.LedgerTheme
import com.example.ledger.ui.theme.MainNavBackground
import dev.chrisbanes.haze.HazeDefaults
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.delay

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[AppViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        handleViewIntent(intent)
        handleReminderIntent(intent)
        requestNotificationPermissionIfNeeded()
        // 修复：开关保留为开、但服务因进程被杀/强停丢失时，打开 App 自动恢复 MCP 服务。
        // 否则 UI 显示"已开启"却无服务监听，AI 客户端（如超级小爱）连不上只能瞎答。
        resumeMcpServiceIfEnabled()
        setContent { LedgerApp(vm) }
    }

    /** MCP 开关为开但服务未运行时，自动拉起，保证开关状态与实际运行一致。 */
    private fun resumeMcpServiceIfEnabled() {
        try {
            val cfg = com.example.ledger.mcp.McpConfigStore(this).load()
            if (cfg.enabled && !com.example.ledger.mcp.McpRuntime.running.value) {
                com.example.ledger.mcp.McpForegroundService.start(this)
            }
        } catch (e: Exception) {
            android.util.Log.w("MainActivity", "resume MCP service failed: ${e.message}")
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
        handleViewIntent(intent)
        handleReminderIntent(intent)
    }

    /** 从到期提醒通知点进来时，把物品 id 交给 ViewModel 触发跳详情 */
    private fun handleReminderIntent(intent: android.content.Intent?) {
        val itemId = intent?.getLongExtra("open_item_id", 0L) ?: 0L
        if (itemId > 0) vm.requestOpenItem(itemId)
    }

    /** Android 13+ 需要运行时申请通知权限，否则到期提醒不显示 */
    private fun requestNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        // 切后台按密码保护设置锁定应用
        vm.onAppBackgrounded()
        // 退出/切后台前自动同步：账单与记物各按自己的开关执行（关闭或次数用尽时内部静默跳过）
        vm.syncOnExit()
    }

    /** 接收文件管理器/其他应用「用本应用打开」的 CSV / Excel 账单文件 */
    private fun handleViewIntent(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        vm.submitExternalImport(uri)
    }

    /** 接收系统/其他应用分享进来的图片（如相册截图 -> 分享到记账本） */
    private fun handleShareIntent(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_SEND) return
        if (!intent.type?.startsWith("image/")!!) return
        val uri = @Suppress("DEPRECATION")
        intent.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)
            ?: return
        // 授予临时读权限，确保 contentResolver 能读取
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        vm.submitExternalImage(uri)
        Toast.makeText(this, "已收到图片，正在识别…", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun LedgerApp(vm: AppViewModel = viewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("ledger_prefs", android.content.Context.MODE_PRIVATE)
    }
    val nav = rememberNavController()
    var themeMode by remember { mutableIntStateOf(prefs.getInt("theme_mode", 0)) }
    fun setTheme(v: Int) {
        themeMode = v
        prefs.edit().putInt("theme_mode", v).apply()
    }
    val showNavLabels by vm.showNavLabels.collectAsState()
    val fontScaleLevel by vm.fontScaleLevel.collectAsState()
    val amountColorMode by vm.amountColorMode.collectAsState()
    val isAppLocked by vm.isAppLocked.collectAsState()
    val appPasswordLength by vm.appPasswordLength.collectAsState()
    val biometricEnabled by vm.biometricEnabled.collectAsState()
    var biometricLabel by remember { mutableStateOf(BiometricAuth.availability(context)) }
    val appFontScale = fontScaleValue(fontScaleLevel)
    // 锁定时禁止系统截屏/最近任务预览泄露账单内容
    DisposableEffect(isAppLocked) {
        val window = (context as? android.app.Activity)?.window
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        if (isAppLocked) {
            biometricLabel = BiometricAuth.availability(context)
            window?.addFlags(flag)
        } else window?.clearFlags(flag)
        onDispose { window?.clearFlags(flag) }
    }
    var showAddSheet by remember { mutableStateOf(false) }
    // 明细页多选时隐藏外层悬浮"+"按钮，避免它压住底部多选功能区
    var homeSelecting by remember { mutableStateOf(false) }
    // 记物页多选时同样隐藏外层 FAB 与底部导航栏，避免误点
    var itemSelecting by remember { mutableStateOf(false) }
    val externalImage by vm.externalImageUri.collectAsState()
    LaunchedEffect(externalImage) {
        val current = nav.currentDestination?.route
        if (externalImage != null && current != "scanReceipt") {
            nav.navigate("scanReceipt")
        }
    }
    // 文件管理器打开 CSV/Excel：跳到账单导入页，由页面读取 uri 并解析
    val externalImport by vm.externalImportUri.collectAsState()
    LaunchedEffect(externalImport) {
        val current = nav.currentDestination?.route
        if (externalImport != null && current != "importBills") {
            nav.navigate("importBills")
        }
    }
    // 到期提醒通知点击：跳到物品详情，并消费这次请求
    val openItemId by vm.openItemRequest.collectAsState()
    LaunchedEffect(openItemId) {
        if (openItemId > 0) {
            nav.navigate("itemDetail/$openItemId")
            vm.consumeOpenItem()
        }
    }
    val route = currentRoute(nav)
    // 主菜单页（含设置）显示底部栏；二级功能页与记账页隐藏
    val mainRoutes = setOf("home", "calendar", "items", "stats", "settings")
    // 明细页多选时隐藏底部导航栏，让多选操作区独占底部（参考图样式）
    val showBottomBar = route in mainRoutes && !(route == "home" && homeSelecting) && !(route == "items" && itemSelecting)
    val showFab = route in setOf("home", "calendar", "stats", "items") && !(route == "home" && homeSelecting) && !(route == "items" && itemSelecting)
    val itemFabRoutes = route == "items"
    LedgerTheme(themeMode, fontScale = appFontScale) {
    CompositionLocalProvider(
        LocalCompactNavBar provides !showNavLabels,
        LocalAmountColorMode provides amountColorMode
    ) {
        val isDarkBg = when (themeMode) {
            2 -> true
            1 -> false
            else -> androidx.compose.foundation.isSystemInDarkTheme()
        }
        // 毛玻璃状态：内容层用 haze 标记为模糊源，悬浮导航条用 hazeChild 采样其后内容做背景模糊
        val hazeState = remember { HazeState() }
        val hazeStyle = HazeDefaults.style(
            tint = Color.White.copy(alpha = 0.16f),
            blurRadius = 18.dp,
            noiseFactor = 0.06f,
        )
        Box(Modifier.fillMaxSize()) {
            // ===== 模糊源层：背景 + 主内容，滚动的账单会被导航条采样模糊 =====
            Box(Modifier.fillMaxSize().haze(hazeState, hazeStyle)) {
            if (route in mainRoutes) MainNavBackground(isDarkBg)
            else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        Scaffold(
            containerColor = Color.Transparent,
            // 统一在这里按 systemBars 底部 inset 给内容让出系统导航条/手势条高度（只取 bottom，顶部仍由各页 TopAppBar 处理）。
            // 用 systemBars 而不是 navigationBars：部分机型手势模式下 navigationBars.bottom=0、
            // 但 systemBars.bottom 仍是手势区高度，两者混用会导致换设备后内容与胶囊的距离不一致。
            contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Bottom),
            floatingActionButton = {
                if (showFab) {
                    FloatingActionButton(
                        onClick = {
                            if (itemFabRoutes) nav.navigate("itemEdit/0")
                            else showAddSheet = true
                        },
                        shape = CircleShape,
                        // 系统导航条/手势条的抬升已由外层 Scaffold 的 contentWindowInsets 自动计入；
                        // Scaffold 自身还会给 FAB 留 16dp，所以这里取 间距 - 16dp，让 FAB 底边恒在胶囊顶边上方 8dp
                        modifier = Modifier
                            .padding(bottom = mainBottomSpace() - 16.dp)
                    ) {
                        Icon(Icons.Filled.Add, if (itemFabRoutes) "添加物品" else "记一笔")
                    }
                }
            }
        ) { pad ->
            // 消费掉外层已让出的底部 inset，避免各页面自己的 Scaffold 再按 systemBars 叠加一次（换设备后留白忽大忽小的根因）
            Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            NavHost(nav, startDestination = "home") {
                composable("home") {
                    HomeScreen(vm, nav, onSelectModeChange = { homeSelecting = it })
                }
                composable("search") { SearchScreen(vm, nav) }
                composable("calendar") { CalendarScreen(vm, nav) }
                composable("items") { ItemListScreen(vm, nav, onSelectModeChange = { itemSelecting = it }) }
                composable("itemNotices") { ItemNoticeScreen(vm, nav) }
                composable(
                    "itemEdit/{id}?fromRecord={fromRecord}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.StringType },
                        navArgument("fromRecord") { type = NavType.LongType; defaultValue = 0L }
                    )
                ) { back ->
                    ItemEditScreen(
                        vm, nav,
                        back.arguments?.getString("id")?.toLongOrNull() ?: 0L,
                        back.arguments?.getLong("fromRecord") ?: 0L
                    )
                }
                composable("itemDetail/{id}") { back ->
                    ItemDetailScreen(vm, nav, back.arguments?.getString("id")?.toLongOrNull() ?: 0L)
                }
                composable("itemExtraFees/{itemId}") { back ->
                    ItemExtraFeesScreen(vm, nav, back.arguments?.getString("itemId")?.toLongOrNull() ?: 0L)
                }
                composable("itemCategories") { ItemCategoryScreen(vm, nav) }
                composable("itemStats") { ItemStatsScreen(vm, nav) }
                composable("stats") { StatsScreen(vm, nav) }
                composable(
                    "statDetail/{from}/{to}/{type}/{categoryId}/{bookIds}",
                    arguments = listOf(
                        navArgument("from") { type = NavType.StringType },
                        navArgument("to") { type = NavType.StringType },
                        navArgument("type") { type = NavType.StringType },
                        navArgument("categoryId") { type = NavType.StringType },
                        navArgument("bookIds") { type = NavType.StringType; nullable = true; defaultValue = "-1" }
                    )
                ) { back ->
                    val a = back.arguments!!
                    StatDetailScreen(
                        vm, nav,
                        a.getString("from")!!.toLong(),
                        a.getString("to")!!.toLong(),
                        a.getString("type")!!.toInt(),
                        a.getString("categoryId")!!.toLong(),
                        a.getString("bookIds") ?: "-1"
                    )
                }
                composable("settings") { SettingsScreen(vm, nav, themeMode) }
                composable("assets") { AssetScreen(vm, nav) }
                composable("moreSettings") { MoreSettingsScreen(vm, nav) }
                composable("appLockSettings") { AppLockSettingsScreen(vm, nav) }
                composable("themeSettings") { ThemeSettingsScreen(nav, themeMode, onThemeChange = { setTheme(it) }) }
                composable("fontSettings") { FontSettingsScreen(vm, nav) }
                composable("amountColorSettings") { AmountColorSettingsScreen(vm, nav) }
                composable("recurringRules") { RecurringRulesScreen(vm, nav) }
                composable("tagManage") { TagManageScreen(vm, nav) }
                composable("update") { UpdateScreen(nav) }
                composable("categories") { CategoryScreen(vm, nav) }
                composable("attachmentManage") { AttachmentManageScreen(vm, nav) }
                composable("bookManage") { BookManageScreen(vm, nav) }
                composable("dataBackup") { DataBackupScreen(nav) }
                composable("fullBackup") {
                    FullBackupScreen(vm, nav, onThemeRestored = { setTheme(it) })
                }
                composable("appSettingsBackup") {
                    AppSettingsBackupScreen(vm, nav, onThemeRestored = { setTheme(it) })
                }
                composable("backup") { BackupScreen(nav) }
                composable("localBackupBills") { LocalBackupKindScreen(vm, nav, 0) }
                composable("localBackupItems") { LocalBackupKindScreen(vm, nav, 1) }
                composable("importExport") { ImportExportScreen(nav) }
                composable("exportBills") { ExportBillsScreen(vm, nav) }
                composable("importBills") { ImportBillsScreen(vm, nav) }
                composable("importItems") { ImportItemsScreen(vm, nav) }
                composable("exportItems") { ExportItemsScreen(vm, nav) }
                composable("importManage") { ImportManageScreen(vm, nav) }
                composable("cloudSync") { CloudSyncScreen(vm, nav) }
                composable("cloudSyncBills") { CloudSyncKindScreen(vm, nav, 0) }
                composable("cloudSyncItems") { CloudSyncKindScreen(vm, nav, 1) }
                composable("cloudSyncSettings") {
                    CloudSyncSettingsScreen(vm, nav, onThemeRestored = { setTheme(it) })
                }
                composable("cloudSyncFull") {
                    CloudSyncFullScreen(vm, nav, onThemeRestored = { setTheme(it) })
                }
                composable("webDavConfig") { WebDavConfigScreen(vm, nav) }
                composable("aiSettings") { AISettingsScreen(vm, nav) }
                composable("aiSettings/{tab}") { AISettingsScreen(vm, nav) }
                composable("visionModelConfig") { ModelConfigScreen(vm, nav, 0) }
                composable("textModelConfig") { ModelConfigScreen(vm, nav, 1) }
                composable("mcpSettings") { McpSettingsScreen(vm, nav) }
                composable("merchantRules") { MerchantRulesScreen(vm, nav) }
                composable("scanReceipt") { ScanReceiptScreen(vm, nav) }
                composable("textScan") { TextScanScreen(vm, nav) }
                composable("record/{id}") { back ->
                    RecordScreen(vm, nav, back.arguments?.getString("id")?.toLongOrNull() ?: 0L)
                }
                composable("recordDetail/{id}") { back ->
                    RecordDetailScreen(vm, nav, back.arguments?.getString("id")?.toLongOrNull() ?: 0L)
                }
                composable(
                    "categorySelect/{type}/{selectedId}",
                    arguments = listOf(
                        navArgument("type") { type = NavType.IntType },
                        navArgument("selectedId") { type = NavType.LongType }
                    )
                ) { back ->
                    val cats by vm.categories.collectAsState()
                    CategorySelectScreen(
                        cats = cats,
                        type = back.arguments?.getInt("type") ?: 0,
                        selectedId = back.arguments?.getLong("selectedId") ?: 0L,
                        onPick = { t, id -> vm.submitCatPick(t, id); nav.popBackStack() },
                        onDismiss = { nav.popBackStack() },
                        onEdit = { nav.navigate("categories") }
                    )
                }
            }
            } // content Box 结束

            if (showAddSheet) {
                AddBillSheet(
                    onDismiss = { showAddSheet = false },
                    onManual = { showAddSheet = false; nav.navigate("record/0") },
                    onScan = { showAddSheet = false; nav.navigate("scanReceipt") },
                    onText = { showAddSheet = false; nav.navigate("textScan") }
                )
            }
        }
            } // 模糊源层 Box 结束

            // ===== 悬浮毛玻璃导航条：hazeChild 采样身后账单内容做背景模糊 =====
            if (showBottomBar) {
                val sideMargin = if (showNavLabels) MainBottomBarSideMargin else MainBottomBarSideMarginNoLabels
                val cornerRadius = if (showNavLabels) MainBottomBarCornerRadius else MainBottomBarCornerRadiusNoLabels
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        // 与内容区消费的 inset 保持同一来源（systemBars 底部），
                        // 首页内容与胶囊的相对间距因此不随设备和导航模式变化
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))
                        .padding(start = sideMargin, end = sideMargin, bottom = MainBottomBarMargin)
                        .hazeChild(
                            hazeState,
                            shape = RoundedCornerShape(cornerRadius),
                        )
                        // 高亮描边：勾出玻璃胶囊轮廓，提升晶莹质感
                        .border(
                            width = 1.6.dp,
                            color = Color.White.copy(alpha = 0.95f),
                            shape = RoundedCornerShape(cornerRadius)
                        )
                ) {
                    BottomBar(nav, showNavLabels)
                }
            }
            // 密码锁定层：覆盖整个应用，隐藏主界面与导航，阻止返回键绕过
            fun requestBiometricUnlock() {
                val activity = context as? FragmentActivity ?: return
                BiometricAuth.authenticate(
                    activity,
                    subtitle = "验证指纹解锁记账本",
                    onSuccess = { vm.unlockApp() },
                    onError = { msg ->
                        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                    }
                )
            }
            // 开启指纹解锁时，进入锁屏页自动拉起一次系统指纹验证，无需额外点击
            LaunchedEffect(isAppLocked) {
                if (isAppLocked && biometricEnabled && BiometricAuth.availability(context) != null) {
                    delay(800)
                    requestBiometricUnlock()
                }
            }
            if (isAppLocked) {
                AppLockScreen(
                    passwordLength = appPasswordLength,
                    biometricEnabled = biometricEnabled && biometricLabel != null,
                    biometricLabel = biometricLabel,
                    onVerify = { vm.verifyAppPassword(it) },
                    onBiometricRequest = { requestBiometricUnlock() },
                    onUnlocked = { vm.unlockApp() }
                )
            }
        } // 全屏 Box 结束
    }
    }
}

/** 统一记账入口：点 + 后弹出的记账方式选择面板 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddBillSheet(
    onDismiss: () -> Unit,
    onManual: () -> Unit,
    onScan: () -> Unit,
    onText: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("记一笔", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
            AddBillOption(
                icon = Icons.Filled.Edit,
                title = "手动记账",
                desc = "自己填写金额、分类和备注",
                onClick = onManual
            )
            AddBillOption(
                icon = Icons.Filled.DocumentScanner,
                title = "识图记账",
                desc = "拍小票或支付截图自动识别",
                onClick = onScan
            )
            AddBillOption(
                icon = Icons.Filled.AutoAwesome,
                title = "文本识别记账",
                desc = "粘贴账单文字自动识别",
                onClick = onText
            )
        }
    }
}

@Composable
private fun AddBillOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun currentRoute(nav: NavHostController): String? =
    nav.currentBackStackEntryAsState().value?.destination?.route

@Composable
private fun BottomBar(nav: NavHostController, showLabels: Boolean = true) {
    val route = currentRoute(nav)
    // 底部 Tab 用单实例 + 回到起点并保存状态，避免来回切换时反复压栈重建页面
    fun switchTab(target: String) {
        if (route == target) return
        nav.navigate(target) {
            launchSingleTop = true
            restoreState = true
            popUpTo("home") { saveState = true }
        }
    }
    // 自己绘制 Tab：Material3 NavigationBarItem 的 indicator 会撑满整个 item 宽度，
    // 最外侧两个 Tab 的椭圆两端伸进胶囊圆角被裁掉。这里把药丸限制为 item 宽度的
    // 82%，两侧各留 9% 边距，配合外层 Surface 的水平内边距，让药丸边缘始终落在
    // 胶囊圆角区域之外，任何屏宽下选中椭圆都完整显示。
    val tabs = listOf(
        Triple("home", Icons.AutoMirrored.Filled.List, "明细"),
        Triple("calendar", Icons.Filled.CalendarMonth, "日历"),
        Triple("items", Icons.Filled.Inventory2, "记物"),
        Triple("stats", Icons.Filled.PieChart, "统计"),
        Triple("settings", Icons.Filled.Person, "我的")
    )
    val barHeight = if (showLabels) MainBottomBarHeight else MainBottomBarHeightNoLabels
    Row(
        Modifier.fillMaxWidth().height(barHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { (target, icon, label) ->
            val selected = route == target
            Column(
                Modifier.weight(1f).height(barHeight)
                    .clip(RoundedCornerShape(14.dp))
                    // 取消点击水波纹/按压高亮：默认 indication 会画出圆角方块阴影并溢出胶囊边界
                    .clickable(
                        interactionSource = null,
                        indication = null
                    ) { switchTab(target) }
                    .padding(horizontal = if (showLabels) 4.dp else 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val indicatorHeight = if (showLabels) 32.dp else barHeight - 12.dp
                Box(
                    Modifier.fillMaxWidth(if (showLabels) 0.82f else 0.76f).height(indicatorHeight)
                        .clip(RoundedCornerShape(if (showLabels) 16.dp else 14.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else Color.Transparent
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon, null, Modifier.size(22.dp),
                        tint = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (showLabels) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        label, style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    vm: AppViewModel,
    nav: NavHostController,
    onSelectModeChange: (Boolean) -> Unit = {}
) {
    val recs by vm.records.collectAsState()
    val catMap by vm.categoryMap.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val stats by vm.currentMonthStats.collectAsState()
    val currentBook by vm.currentBook.collectAsState()
    val books by vm.books.collectAsState()
    val showBillTime by vm.showBillTime.collectAsState()
    val simpleCategoryLabels by vm.simpleCategoryLabels.collectAsState()
    val monthlyBudget by vm.monthlyBudget.collectAsState()
    val monthlyBudgetUsed by vm.monthlyBudgetUsed.collectAsState()
    var bookMenu by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA) }
    val dayZone = remember { java.time.ZoneId.systemDefault() }

    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }

    // 把多选状态同步给外层以隐藏悬浮"+"按钮；离开页面时兜底清除，避免状态残留
    LaunchedEffect(selectMode) { onSelectModeChange(selectMode) }
    DisposableEffect(Unit) {
        onDispose { onSelectModeChange(false) }
    }

    val groups = remember(recs) {
        // 同一天的账单只格式化一次日期标签，避免 N 笔账单重复 SimpleDateFormat.format
        val labelCache = HashMap<Long, String>()
        recs.groupBy { rec ->
            val epochDay = java.time.Instant.ofEpochMilli(rec.timestamp).atZone(dayZone).toLocalDate().toEpochDay()
            labelCache.getOrPut(epochDay) { fmt.format(Date(rec.timestamp)) }
        }.toList()
    }

    fun exitSelect() {
        selectMode = false
        selected = emptySet()
    }
    fun enterSelect(id: Long) {
        selectMode = true
        selected = setOf(id)
    }
    fun toggleSelect(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }

    // 多选状态下按系统返回键先退出多选，而不是直接退出应用
    BackHandler(enabled = selectMode) { exitSelect() }

    Scaffold(containerColor = Color.Transparent, topBar = {
        if (selectMode) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("已选 ${selected.size} 项") },
                navigationIcon = {
                    IconButton(onClick = { exitSelect() }) {
                        Icon(Icons.Filled.Close, "退出多选")
                    }
                }
            )
        } else {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Box {
                        TextButton(onClick = { bookMenu = true }) {
                            Text("${currentBook?.icon ?: "📒"} ${currentBook?.name ?: "账单明细"}")
                            Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false }) {
                            books.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text("${b.icon} ${b.name}" + if (b.id == currentBook?.id) "  ✓" else "") },
                                    onClick = { vm.setCurrentBook(b.id); bookMenu = false }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("＋ 管理账本") },
                                leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                onClick = { bookMenu = false; nav.navigate("bookManage") }
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { nav.navigate("search") }) {
                        Icon(Icons.Filled.Search, "搜索账单")
                    }
                    IconButton(onClick = { selectMode = true; selected = emptySet() }) {
                        Icon(Icons.Filled.Checklist, "多选")
                    }
                }
            )
        }
    }, bottomBar = {
        if (selectMode) {
            MultiSelectHost(
                vm = vm,
                selected = selected,
                allCount = recs.size,
                onSelectAll = {
                    val all = recs.map { it.id }.toSet()
                    selected = if (selected.size >= all.size) emptySet() else all
                },
                onFinish = { exitSelect() }
            )
        }
    }) { pad ->
        // 底部留白直接由 contentPadding 精确给定，避免尾部 Spacer 再被间距/内边距叠加
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(bottom = mainBottomSpace())
        ) {
            if (!selectMode) {
                item {
                    // 白色圆角卡片承载本月汇总，紧凑单行
                    WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("本月支出", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.outline)
                                Text(money(stats.expense), fontWeight = FontWeight.Bold,
                                    color = expenseAmountColor(), fontSize = 20.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("本月收入", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.outline)
                                Text(money(stats.income), fontWeight = FontWeight.Bold,
                                    color = incomeAmountColor(), fontSize = 20.sp)
                            }
                        }
                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outline.copy(0.1f)
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text("结余 ${money(stats.income - stats.expense)}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outline.copy(0.1f)
                        )
                        // 月度预算：与本月结余同卡，点击任意位置设置/修改预算
                        Row(
                            Modifier.fillMaxWidth().clickable { showBudgetDialog = true }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (monthlyBudget <= 0.0) {
                                Text("设置月度预算", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f))
                                Icon(Icons.Filled.ChevronRight, null,
                                    Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                            } else {
                                val over = monthlyBudgetUsed > monthlyBudget
                                val ratio = (monthlyBudgetUsed / monthlyBudget).toFloat().coerceIn(0f, 1f)
                                Column(Modifier.weight(1f)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("预算 ${money(monthlyBudget)} · 已用 ${money(monthlyBudgetUsed)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline)
                                        Text(
                                            if (over) "超支 ${money(monthlyBudgetUsed - monthlyBudget)}"
                                            else "剩余 ${money(monthlyBudget - monthlyBudgetUsed)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (over) expenseAmountColor()
                                                   else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth().height(5.dp)
                                            .clip(RoundedCornerShape(50)),
                                        color = if (over) expenseAmountColor() else LedgerGreen,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Filled.ChevronRight, null,
                                    Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
            }
            groups.forEach { (date, items) ->
                item(key = "date-$date") {
                    Text(
                        date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                item(key = "group-$date") {
                    WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                        items.forEachIndexed { i, rec ->
                            val cat = catMap[rec.categoryId]
                            val label = billCategoryLabel(cat, catMap, simpleCategoryLabels)
                            CompactBillRow(
                                rec = rec,
                                cat = cat,
                                accountLabel = accountShortLabel(accounts, rec.accountId),
                                label = label,
                                selected = selected.contains(rec.id),
                                selectMode = selectMode,
                                onSelect = { toggleSelect(rec.id) },
                                onClick = { nav.navigate("recordDetail/${rec.id}") },
                                onLongClick = { enterSelect(rec.id) },
                                larger = true,
                                showTime = showBillTime
                            )
                            if (i < items.lastIndex) {
                                HorizontalDivider(
                                    Modifier.padding(start = 58.dp, end = 12.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(0.1f)
                                )
                            }
                        }
                    }
                }
            }
            if (recs.isEmpty() && !selectMode) {
                item {
                    Text("还没有账单，点右下角记一笔 💰",
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }

    if (showBudgetDialog) {
        BudgetDialog(
            current = monthlyBudget,
            onDismiss = { showBudgetDialog = false },
            onSave = { vm.setMonthlyBudget(it); showBudgetDialog = false }
        )
    }
}

/** 月度预算设置弹窗：输入 0 或留空即取消预算 */
@Composable
private fun BudgetDialog(
    current: Double,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var text by remember { mutableStateOf(if (current > 0) current.toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("月度预算") },
        text = {
            Column {
                Text("按自然月统计当前账本的支出；账单详情中勾选「不计入预算」或「不计入收支」的账单都不会占用预算。留空或填 0 可取消预算。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter { it.isDigit() || it == '.' }.let { s ->
                            s.split(".").let { parts ->
                                if (parts.size > 2) parts[0] + "." + parts.drop(1).joinToString("")
                                else s
                            }
                        }
                    },
                    label = { Text("每月预算金额") },
                    prefix = { Text("¥ ") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0) }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

fun money(v: Double): String = "¥%,.2f".format(Locale.CHINA, v)

// 颜色字符串解析在图表绘制/列表项中高频调用，缓存避免重复的字符串解析与对象分配
private val colorCache = java.util.concurrent.ConcurrentHashMap<String, Color>()
fun parseColor(hex: String): Color = colorCache.getOrPut(hex) {
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
}
