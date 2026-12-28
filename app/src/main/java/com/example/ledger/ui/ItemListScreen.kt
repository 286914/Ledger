package com.example.ledger.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.AppPrefs
import com.example.ledger.data.ExpiryLevel
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ItemStatus
import com.example.ledger.data.ValidityType
import com.example.ledger.data.dailyCost
import com.example.ledger.data.expiryInfo
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 记物主页：白卡列表 + 搜索 + 筛选 + 长按多选。
 * 顶部统计条显示当前账本物品总数与总价值。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ItemListScreen(
    vm: AppViewModel,
    nav: NavHostController,
    onSelectModeChange: (Boolean) -> Unit = {}
) {
    val items by vm.items.collectAsState()
    val itemCatMap by vm.itemCategoryMap.collectAsState()
    val books by vm.books.collectAsState()
    val currentBook by vm.currentBook.collectAsState()
    val soonDays by vm.expirySoonDays.collectAsState()
    val feeMap by vm.itemExtraFeeMap.collectAsState()
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    val prefs = remember { AppPrefs(appContext) }

    var query by remember { mutableStateOf("") }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var filterCat by remember { mutableLongStateOf(0L) } // 常驻分类胶囊筛选，0=全部
    var displayMode by remember { mutableIntStateOf(0) } // 0=默认显示 1=按分类显示 2=按状态显示
    var appliedFilter by remember { mutableStateOf(ItemFilterCriteria()) } // 筛选弹窗确认后的条件
    var sortField by remember { mutableIntStateOf(0) } // 排序字段：见 SORT_OPTIONS
    var sortAsc by remember { mutableStateOf(true) } // true=升序 false=降序
    var showSortDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showExpiryThreshold by remember { mutableStateOf(false) } // 临期阈值弹窗（从设置页移入）
    var bookSwitchExpanded by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) } // 右上角更多菜单
    var displayMenuExpanded by remember { mutableStateOf(false) } // 横滑栏左侧「显示方式」菜单
    var pendingBatchCat by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf(false) }
    var showItemStats by remember { mutableStateOf(false) } // 多选统计弹窗

    fun toggleSelect(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }
    fun exitSelect() {
        selectMode = false
        selected = emptySet()
    }

    // 多选状态回传外层：隐藏 FAB 与底部导航栏，避免误点
    LaunchedEffect(selectMode) { onSelectModeChange(selectMode) }
    // 离开页面时确保复位，避免状态残留导致 FAB/导航栏不显示
    DisposableEffect(Unit) { onDispose { onSelectModeChange(false) } }

    // 多选状态下按系统返回键先退出多选，而不是直接退出应用
    BackHandler(enabled = selectMode) { exitSelect() }

    // 检索索引：一次构建，输入时只做内存过滤
    val searchIndex = remember(items, itemCatMap) {
        items.map { item ->
            val cat = itemCatMap[item.categoryId]
            val parent = if (cat?.parentId != 0L) itemCatMap[cat?.parentId ?: 0L] else null
            val text = listOf(item.name, item.note, item.location, cat?.name ?: "", parent?.name ?: "")
                .joinToString(" ").lowercase(Locale.CHINA)
            item to text
        }
    }
    val filtered = remember(searchIndex, query, filterCat, appliedFilter, sortField, sortAsc, itemCatMap, feeMap) {
        val q = query.trim().lowercase(Locale.CHINA)
        val now = System.currentTimeMillis()
        val purchaseRange = quickDateRange(appliedFilter.purchaseRange, false, now)
        val expiryRange = quickDateRange(appliedFilter.expiryRange, true, now)
        val result = searchIndex.map { it.first }.filter { item ->
            val searchOk = q.isBlank() ||
                searchIndex.firstOrNull { it.first.id == item.id }?.second?.contains(q) == true
            val catOk = filterCat == 0L || item.categoryId == filterCat ||
                itemCatMap[item.categoryId]?.parentId == filterCat
            val dialogCatOk = appliedFilter.catIds.isEmpty() ||
                appliedFilter.catIds.contains(item.categoryId) ||
                appliedFilter.catIds.contains(itemCatMap[item.categoryId]?.parentId ?: 0L)
            val statusOk = appliedFilter.statuses.isEmpty() || appliedFilter.statuses.contains(item.status)
            val purchaseOk = when {
                appliedFilter.purchaseRange == 99 ->
                    item.purchaseDate in appliedFilter.purchaseFrom..appliedFilter.purchaseTo
                purchaseRange != null -> item.purchaseDate in purchaseRange.first..purchaseRange.second
                else -> true
            }
            val expiryOk = when {
                appliedFilter.expiryRange == 99 ->
                    item.validityEndDate() in appliedFilter.expiryFrom..appliedFilter.expiryTo
                expiryRange != null -> item.validityEndDate() in expiryRange.first..expiryRange.second
                else -> true
            }
            searchOk && catOk && dialogCatOk && statusOk && purchaseOk && expiryOk
        }
        sortItems(result, sortField, sortAsc, feeMap)
    }

    // 显示方式：默认平铺 / 按一级分类分组 / 按状态分组
    val grouped = remember(filtered, displayMode, itemCatMap) {
        when (displayMode) {
            1 -> {
                val map = LinkedHashMap<Long, MutableList<ItemEntity>>()
                filtered.forEach { item ->
                    val cat = itemCatMap[item.categoryId]
                    val rootId = if (cat != null && cat.parentId != 0L) cat.parentId else item.categoryId
                    map.getOrPut(rootId) { mutableListOf() }.add(item)
                }
                map.toList()
                    .sortedBy { itemCatMap[it.first]?.sortOrder ?: Int.MAX_VALUE }
                    .map { (id, list) ->
                        val cat = itemCatMap[id]
                        ("${cat?.icon ?: "📦"} ${cat?.name ?: "未分类"}（${list.size}）") to list
                    }
            }
            2 -> listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).mapNotNull { st ->
                val list = filtered.filter { it.status == st }
                if (list.isEmpty()) null else "${ItemStatus.label(st)}（${list.size}）" to list
            }
            else -> listOf("" to filtered)
        }
    }
    val totalValue = remember(filtered) { filtered.sumOf { it.price * it.quantity } }

    // 全选 / 取消全选（二次点击可取消全部）
    fun toggleSelectAll() {
        val all = filtered.map { it.id }.toSet()
        selected = if (all.isNotEmpty() && selected.size >= all.size) emptySet() else all
    }
    val allSelected = filtered.isNotEmpty() && selected.size >= filtered.size

    // 临期 + 已过期物品（当前账本内，不含已处理），供右上角铃铛角标与消息提醒使用
    val expiringItems = remember(items, soonDays) {
        items.filter { it.status != ItemStatus.DISPOSED }
            .map { it to it.expiryInfo(soonDays) }
            .filter { it.second.level == ExpiryLevel.SOON || it.second.level == ExpiryLevel.EXPIRED }
            .sortedBy { it.second.endDate }
    }
    // 消息提醒：每条临期/过保物品一条消息，首次出现时间本地留存（角标按未读数显示）
    val notices = remember(expiringItems, prefs) { buildItemNotices(expiringItems, prefs) }
    val unreadCount = notices.count { it.key !in prefs.itemNoticeReadKeys() }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            if (selectMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    title = { Text("已选 ${selected.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { exitSelect() }) {
                            Icon(Icons.Filled.Close, "取消多选")
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    // 左上角按参考图：白色圆角药丸搜索框（原「记物 + 件数」标题已移除）
                    title = {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            placeholder = { Text("搜索物品", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(20.dp)) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Clear, "清空", Modifier.size(18.dp))
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                                focusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.9f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                focusedContainerColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        )
                    },
                    actions = {
                        // 右上角按参考图：铃铛（临期/过期消息提醒）+ 列表菜单（更多功能）
                        IconButton(onClick = { nav.navigate("itemNotices") }) {
                            BadgedBox(
                                badge = {
                                    if (unreadCount > 0) Badge(
                                        containerColor = MaterialTheme.colorScheme.error
                                    ) { Text("$unreadCount") }
                                }
                            ) {
                                Icon(Icons.Filled.Notifications, "消息提醒")
                            }
                        }
                        Box {
                            IconButton(onClick = { moreExpanded = true }) {
                                SpacedMenuIcon()
                            }
                            DropdownMenu(
                                expanded = moreExpanded,
                                onDismissRequest = { moreExpanded = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp,
                                // 下移一点，避免与顶部搜索框重叠
                                offset = androidx.compose.ui.unit.DpOffset(0.dp, 12.dp)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("物品统计") },
                                    leadingIcon = { Icon(Icons.Filled.QueryStats, null) },
                                    onClick = { moreExpanded = false; nav.navigate("itemStats") }
                                )
                                DropdownMenuItem(
                                    text = { Text("分类管理") },
                                    leadingIcon = { Icon(Icons.Filled.Category, null) },
                                    onClick = { moreExpanded = false; nav.navigate("itemCategories") }
                                )
                                DropdownMenuItem(
                                    text = { Text("临期阈值") },
                                    leadingIcon = { Icon(Icons.Filled.NotificationsActive, null) },
                                    onClick = { moreExpanded = false; showExpiryThreshold = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("物品排序") },
                                    leadingIcon = { Icon(Icons.Filled.SwapHoriz, null) },
                                    onClick = { moreExpanded = false; showSortDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("物品筛选") },
                                    leadingIcon = { Icon(Icons.Filled.FilterList, null) },
                                    onClick = { moreExpanded = false; showFilterDialog = true }
                                )
                                if (books.size > 1) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("切换账本") },
                                        leadingIcon = { Icon(Icons.Filled.Book, null) },
                                        onClick = { bookSwitchExpanded = true },
                                        trailingIcon = { Icon(Icons.Filled.ChevronRight, null) }
                                    )
                                }
                            }
                            // 账本切换子菜单（从更多菜单里的「切换账本」打开）
                            DropdownMenu(
                                expanded = bookSwitchExpanded,
                                onDismissRequest = { bookSwitchExpanded = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                books.forEach { b ->
                                    DropdownMenuItem(
                                        text = { Text("${b.icon} ${b.name}") },
                                        onClick = {
                                            vm.setCurrentBook(b.id)
                                            bookSwitchExpanded = false
                                        },
                                        leadingIcon = {
                                            if (b.id == currentBook?.id) Icon(Icons.Filled.Check, null)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (selectMode) {
                // 与账单多选一致的扁平操作栏：最左全选（可二次取消）、中间操作、最右完成
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    tonalElevation = 0.dp
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (allSelected) "取消全选" else "全选",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = { toggleSelectAll() })
                                .padding(horizontal = 4.dp, vertical = 8.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        SelectAction(Icons.Filled.BarChart, "统计", enabled = selected.isNotEmpty()) {
                            showItemStats = true
                        }
                        SelectAction(Icons.Filled.SwapHoriz, "改分类", enabled = selected.isNotEmpty()) {
                            pendingBatchCat = true
                        }
                        SelectAction(Icons.Filled.Delete, "删除", enabled = selected.isNotEmpty()) {
                            pendingDelete = true
                        }
                        Icon(
                            Icons.Filled.CheckCircle,
                            "完成",
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(onClick = { exitSelect() })
                                .padding(7.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (!selectMode) {
                // 常驻横滑分类栏（参考图：左侧菜单 + 左右滑动的分类胶囊）
                val parents = remember(itemCatMap) {
                    itemCatMap.values.filter { it.parentId == 0L }.sortedBy { it.sortOrder }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧按钮：显示方式（默认显示 / 按分类显示 / 按状态显示）
                    Box {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp).clickable { displayMenuExpanded = true }
                        ) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Icon(Icons.Filled.Menu, "显示方式",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        DropdownMenu(
                            expanded = displayMenuExpanded,
                            onDismissRequest = { displayMenuExpanded = false },
                            shape = RoundedCornerShape(20.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            offset = androidx.compose.ui.unit.DpOffset(0.dp, 8.dp)
                        ) {
                            listOf(0 to "默认显示", 1 to "按分类显示", 2 to "按状态显示").forEach { (mode, label) ->
                                val picked = displayMode == mode
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            label,
                                            color = if (picked) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = { displayMode = mode; displayMenuExpanded = false }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LazyRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 全部
                        item {
                            CategoryChip(
                                selected = filterCat == 0L,
                                label = "所有物品(${items.size})",
                                onClick = { filterCat = 0L }
                            )
                        }
                        // 各一级分类 + 其物品数（含二级子分类）
                        items(parents, key = { it.id }) { c ->
                            val count = items.count { i ->
                                i.categoryId == c.id || itemCatMap[i.categoryId]?.parentId == c.id
                            }
                            CategoryChip(
                                selected = filterCat == c.id,
                                label = "${c.icon} ${c.name}($count)",
                                onClick = { filterCat = if (filterCat == c.id) 0L else c.id }
                            )
                        }
                    }
                }
                // 汇总条
                WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("共 ${filtered.size} 件", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold)
                        Text("总价值 ${money(totalValue)}", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold, fontSize = 18.sp,
                            color = billIncomeGreen)
                    }
                }
                // 临期提醒已统一收到右上角铃铛，列表上方不再常驻横幅
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                // 底部留白直接由 contentPadding 精确给定，避免尾部 Spacer 叠加 Arrangement 间距
                contentPadding = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = mainBottomSpace()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                grouped.forEachIndexed { groupIndex, (title, list) ->
                    if (title.isNotBlank()) {
                        // 分组标题含数量且分类名可能重名，用序号保证 LazyColumn key 唯一
                        item(key = "group-$groupIndex-$title") {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                    items(list, key = { "item-${it.id}" }) { item ->
                        ItemRow(
                            item = item,
                            extraFees = feeMap[item.id].orEmpty(),
                            cat = itemCatMap[item.categoryId],
                            soonDays = soonDays,
                            selected = item.id in selected,
                            selectMode = selectMode,
                            onClick = { nav.navigate("itemDetail/${item.id}") },
                            onLongClick = { selectMode = true; selected = setOf(item.id) },
                            onSelect = { toggleSelect(item.id) },
                            onZoom = { zoomBitmap = it }
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            if (items.isEmpty()) "还没有物品，点右下角 + 添加第一件"
                            else "没有符合条件的物品",
                            modifier = Modifier.fillMaxWidth().padding(48.dp),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }

    // 临期阈值弹窗（从设置页移入记物页更多菜单）
    if (showExpiryThreshold) {
        ExpiryThresholdDialog(
            current = soonDays,
            onConfirm = { vm.setExpirySoonDays(it); showExpiryThreshold = false },
            onDismiss = { showExpiryThreshold = false }
        )
    }

    // 批量改分类弹窗
    if (pendingBatchCat) {
        BatchCategoryDialog(
            cats = itemCatMap.values.toList(),
            onDismiss = { pendingBatchCat = false },
            onConfirm = { catId ->
                scope.launch {
                    vm.batchEditItemCategory(selected, catId)
                    pendingBatchCat = false
                    exitSelect()
                }
            }
        )
    }
    // 批量删除确认
    if (pendingDelete) {
        AlertDialog(
            onDismissRequest = { pendingDelete = false },
            title = { Text("删除 ${selected.size} 件物品？") },
            text = { Text("删除后不可恢复，物品主图也会一并删除。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteItems(items.filter { it.id in selected }) { exitSelect() }
                    pendingDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = false }) { Text("取消") } }
        )
    }
    // 多选统计弹窗（选中物品的分类/状态汇总）
    if (showItemStats) {
        SelectedItemStatsDialog(
            items = items.filter { it.id in selected },
            itemCatMap = itemCatMap,
            onDismiss = { showItemStats = false }
        )
    }
    if (showSortDialog) {
        ItemSortDialog(
            currentField = sortField,
            currentAsc = sortAsc,
            onDismiss = { showSortDialog = false },
            onConfirm = { field, asc ->
                sortField = field
                sortAsc = asc
                showSortDialog = false
            }
        )
    }
    if (showFilterDialog) {
        ItemFilterDialog(
            initial = appliedFilter,
            cats = itemCatMap.values.toList(),
            onDismiss = { showFilterDialog = false },
            onConfirm = { criteria ->
                appliedFilter = criteria
                showFilterDialog = false
            }
        )
    }
    zoomBitmap?.let { FullScreenImageDialog(it, "物品图片", onDismiss = { zoomBitmap = null }) }
}

/** 物品筛选弹窗确认后的条件（空集合 / 0 表示不限） */
data class ItemFilterCriteria(
    val catIds: Set<Long> = emptySet(),
    val statuses: Set<Int> = emptySet(),
    val purchaseRange: Int = 0,
    val expiryRange: Int = 0,
    val purchaseFrom: Long = 0L,
    val purchaseTo: Long = 0L,
    val expiryFrom: Long = 0L,
    val expiryTo: Long = 0L
)

/** 排序字段：0=默认 1=物品状态 2=购买价格 3=当前价值 4=购买日期 5=到期时间 6=日均成本 */
private val SORT_OPTIONS = listOf("默认排序", "物品状态", "购买价格", "当前价值", "购买日期", "到期时间", "日均成本")

/** 购买日期快捷：0=不限 1=近3天 2=近一周 3=近一月 4=近一年 99=自定义 */
private val PURCHASE_RANGE_OPTIONS = listOf("近3天", "近一周", "近一月", "近一年", "自定义范围")

/** 到期日期快捷：0=不限 1=今天 2=近3天 3=近一周 4=近一月 5=近一年 6=今年 99=自定义 */
private val EXPIRY_RANGE_OPTIONS = listOf("今天", "近3天", "近一周", "近一月", "近一年", "今年", "自定义范围")

/** 快捷日期区间；range=0 返回 null 表示不限 */
private fun quickDateRange(range: Int, isExpiry: Boolean, now: Long): Pair<Long, Long>? {
    if (range == 0) return null
    val start = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    if (!isExpiry) {
        when (range) {
            1 -> start.add(Calendar.DAY_OF_YEAR, -3)
            2 -> start.add(Calendar.DAY_OF_YEAR, -7)
            3 -> start.add(Calendar.MONTH, -1)
            4 -> start.add(Calendar.YEAR, -1)
        }
        return start.timeInMillis to now
    }
    val end = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999)
    }
    when (range) {
        1 -> return start.timeInMillis to end.timeInMillis // 今天
        2 -> end.add(Calendar.DAY_OF_YEAR, 3)
        3 -> end.add(Calendar.DAY_OF_YEAR, 7)
        4 -> end.add(Calendar.MONTH, 1)
        5 -> end.add(Calendar.YEAR, 1)
        6 -> {
            end.set(Calendar.MONTH, Calendar.DECEMBER)
            end.set(Calendar.DAY_OF_MONTH, 31)
        }
    }
    return start.timeInMillis to end.timeInMillis
}

/** 按字段与方向排序物品 */
private fun sortItems(
    list: List<ItemEntity>, field: Int, asc: Boolean,
    feeMap: Map<Long, List<com.example.ledger.data.ItemExtraFeeEntity>> = emptyMap()
): List<ItemEntity> {
    if (field == 0) return list
    // 空值（无到期日 / 无日均成本）无论升降序都沉底，避免降序时被 reversed 顶到最前
    val sorted = when (field) {
        1 -> list.sortedBy { it.status }
        2 -> list.sortedBy { it.price }
        3 -> list.sortedBy { it.price * it.quantity }
        4 -> list.sortedBy { it.purchaseDate }
        5 -> list.sortedWith(compareBy(
            { it.validityEndDate() == 0L },
            { if (asc) it.validityEndDate() else -it.validityEndDate() }
        ))
        6 -> list.sortedWith(compareBy(
            { it.dailyCost(feeMap[it.id].orEmpty()) == null },
            { (if (asc) 1 else -1) * (it.dailyCost(feeMap[it.id].orEmpty()) ?: 0.0) }
        ))
        else -> list
    }
    return if (asc || field == 5 || field == 6) sorted else sorted.reversed()
}

/** 一条物品消息：key 唯一标识（物品 + 状态），time 为首次出现时间 */
data class ItemNotice(
    val key: String,
    val itemId: Long,
    val title: String,
    val time: Long
)

/** 由临期/过期物品生成消息；同一条消息首次出现时间本地留存，不随页面进出变化 */
private fun buildItemNotices(
    entries: List<Pair<ItemEntity, com.example.ledger.data.ExpiryInfo>>,
    prefs: AppPrefs
): List<ItemNotice> = entries.map { (item, info) ->
    val expired = info.level == ExpiryLevel.EXPIRED
    val key = "item_${item.id}_${if (expired) "expired" else "soon"}"
    ItemNotice(
        key = key,
        itemId = item.id,
        title = if (expired) "${item.name}已过保" else "${item.name}即将到期",
        time = prefs.rememberItemNoticeFirstAt(key)
    )
}.sortedByDescending { it.time }

/** 消息时间：今天/昨天显示时分，更早显示月日时分 */
private fun formatNoticeTime(ts: Long): String {
    val date = java.time.Instant.ofEpochMilli(ts)
        .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    val hm = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(ts))
    return when (date) {
        today -> "今天$hm"
        today.minusDays(1) -> "昨天$hm"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))
    }
}

/** 消息提醒页（点右上角铃铛进入）：参考截图的白色圆角卡片，进入即全部标为已读 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemNoticeScreen(vm: AppViewModel, nav: NavHostController) {
    val items by vm.items.collectAsState()
    val soonDays by vm.expirySoonDays.collectAsState()
    val appContext = LocalContext.current.applicationContext
    val prefs = remember { AppPrefs(appContext) }
    val notices = remember(items, soonDays, prefs) {
        buildItemNotices(
            items.filter { it.status != ItemStatus.DISPOSED }
                .map { it to it.expiryInfo(soonDays) }
                .filter { it.second.level == ExpiryLevel.SOON || it.second.level == ExpiryLevel.EXPIRED }
                .sortedBy { it.second.endDate },
            prefs
        )
    }
    // 进入消息页即视为读过，返回记物页后铃铛未读角标消失
    LaunchedEffect(notices) {
        if (notices.isNotEmpty()) prefs.markItemNoticesRead(notices.map { it.key })
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("消息提醒") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(notices, key = { it.key }) { notice ->
                WhiteCard(Modifier.clickable { nav.navigate("itemDetail/${notice.itemId}") }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(notice.title, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text(formatNoticeTime(notice.time), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            if (notices.isEmpty()) {
                item {
                    Text("暂无过保或临期物品提醒", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth().padding(48.dp), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** 右上角「更多」图标：三条横线间距比系统 List 图标更分开 */
@Composable
private fun SpacedMenuIcon() {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.size(24.dp),
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        repeat(3) {
            Box(
                Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp))
                    .background(tint)
            )
        }
    }
}

/**
 * 无对勾的药丸选项：未选中=淡蓝包裹（淡蓝底 + 深蓝字），选中=深蓝（深蓝底 + 白字）。
 * 宽度贴合文字（不撑满），避免 FilterChip 的深蓝对勾圆圈，也避免 4 字标签被裁。
 */
@Composable
private fun SelectPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.clip(RoundedCornerShape(18.dp)).height(36.dp).clickable(onClick = onClick)
    ) {
        Box(Modifier.padding(horizontal = 13.dp), Alignment.Center) {
            Text(
                label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

/** 排序弹窗：字段单选（默认/价格/时间/到期/日均成本等）+ 升序或降序 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemSortDialog(
    currentField: Int,
    currentAsc: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int, Boolean) -> Unit
) {
    var field by remember { mutableIntStateOf(currentField) }
    var asc by remember { mutableStateOf(currentAsc) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.width(400.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("物品排序", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                // 弹窗加宽 + 药丸贴合文字，四个字（当前价值/到期时间）不再被裁，自动换行每行尽量多排
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SORT_OPTIONS.forEachIndexed { idx, label ->
                        SelectPill(
                            label = label,
                            selected = field == idx,
                            onClick = { field = idx }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("排序方式", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.weight(1f))
                    SelectPill(label = "升序", selected = asc, onClick = { asc = true })
                    Spacer(Modifier.width(8.dp))
                    SelectPill(label = "降序", selected = !asc, onClick = { asc = false })
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onConfirm(field, asc) }) { Text("确定") }
                }
            }
        }
    }
}

/** 筛选弹窗里的字段行：点击后进入独立弹窗选择 */
@Composable
private fun FilterSectionRow(
    label: String,
    summary: String = "",
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (summary.isNotBlank()) {
            Text(summary, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)
        }
        // 圆形包裹的加号
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            Alignment.Center
        ) {
            Icon(Icons.Filled.Add, null, Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

/** 日期快捷文案 */
private fun rangeLabel(range: Int, from: Long, to: Long, isExpiry: Boolean): String {
    if (range == 0) return ""
    if (range == 99) {
        val fmt = SimpleDateFormat("MM/dd", Locale.CHINA)
        return if (from > 0 && to > 0) "${fmt.format(Date(from))}~${fmt.format(Date(to))}" else "自定义范围"
    }
    val opts = if (isExpiry) EXPIRY_RANGE_OPTIONS else PURCHASE_RANGE_OPTIONS
    return opts.getOrNull(range - 1) ?: ""
}

/** 筛选弹窗：分类 / 状态（可多选）+ 购买日期 / 到期日期（快捷 + 自定义），确认后生效 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemFilterDialog(
    initial: ItemFilterCriteria,
    cats: List<com.example.ledger.data.ItemCategory>,
    onDismiss: () -> Unit,
    onConfirm: (ItemFilterCriteria) -> Unit
) {
    var catIds by remember { mutableStateOf(initial.catIds) }
    var statuses by remember { mutableStateOf(initial.statuses) }
    var purchaseRange by remember { mutableIntStateOf(initial.purchaseRange) }
    var expiryRange by remember { mutableIntStateOf(initial.expiryRange) }
    var purchaseFrom by remember { mutableLongStateOf(initial.purchaseFrom) }
    var purchaseTo by remember { mutableLongStateOf(initial.purchaseTo) }
    var expiryFrom by remember { mutableLongStateOf(initial.expiryFrom) }
    var expiryTo by remember { mutableLongStateOf(initial.expiryTo) }
    // 当前打开的子弹窗：0=无 1=分类 2=状态 3=购买日期 4=到期日期
    var subPicker by remember { mutableIntStateOf(0) }

    fun clearAll() {
        catIds = emptySet()
        statuses = emptySet()
        purchaseRange = 0
        expiryRange = 0
        purchaseFrom = 0L
        purchaseTo = 0L
        expiryFrom = 0L
        expiryTo = 0L
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.width(360.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text("物品筛选", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val allSelected = catIds.isEmpty() && statuses.isEmpty() &&
                            purchaseRange == 0 && expiryRange == 0
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (allSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { clearAll() }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(24.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                Alignment.Center
                            ) {
                                Icon(Icons.Filled.Add, null, Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text("所有物品", Modifier.weight(1f),
                                color = if (allSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                        }
                        FilterSectionRow("物品分类",
                            if (catIds.isEmpty()) "" else "已选 ${catIds.size} 项") { subPicker = 1 }
                        FilterSectionRow("状态",
                            if (statuses.isEmpty()) "" else "已选 ${statuses.size} 项") { subPicker = 2 }
                        FilterSectionRow("购买日期",
                            rangeLabel(purchaseRange, purchaseFrom, purchaseTo, false)) { subPicker = 3 }
                        FilterSectionRow("到期日期",
                            rangeLabel(expiryRange, expiryFrom, expiryTo, true)) { subPicker = 4 }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        onConfirm(
                            ItemFilterCriteria(
                                catIds = catIds, statuses = statuses,
                                purchaseRange = purchaseRange, expiryRange = expiryRange,
                                purchaseFrom = purchaseFrom, purchaseTo = purchaseTo,
                                expiryFrom = expiryFrom, expiryTo = expiryTo
                            )
                        )
                    }) { Text("确定") }
                }
            }
        }
    }

    // 子弹窗：字段点开后独立弹出，不再内联折叠
    when (subPicker) {
        1 -> CategoryFilterPicker(
            initial = catIds, cats = cats,
            onDismiss = { subPicker = 0 },
            onConfirm = { catIds = it; subPicker = 0 }
        )
        2 -> StatusFilterPicker(
            initial = statuses,
            onDismiss = { subPicker = 0 },
            onConfirm = { statuses = it; subPicker = 0 }
        )
        3 -> DateRangePickerDialog(
            title = "购买日期", isExpiry = false,
            range = purchaseRange, from = purchaseFrom, to = purchaseTo,
            onDismiss = { subPicker = 0 },
            onConfirm = { r, f, t -> purchaseRange = r; purchaseFrom = f; purchaseTo = t; subPicker = 0 }
        )
        4 -> DateRangePickerDialog(
            title = "到期日期", isExpiry = true,
            range = expiryRange, from = expiryFrom, to = expiryTo,
            onDismiss = { subPicker = 0 },
            onConfirm = { r, f, t -> expiryRange = r; expiryFrom = f; expiryTo = t; subPicker = 0 }
        )
    }
}

/** 物品分类多选弹窗（独立弹窗，一级 + 其下二级） */
@Composable
private fun CategoryFilterPicker(
    initial: Set<Long>,
    cats: List<com.example.ledger.data.ItemCategory>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Long>) -> Unit
) {
    var picked by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(20.dp)) {
                Text("物品分类（可多选）", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    cats.filter { it.parentId == 0L }.sortedBy { it.sortOrder }.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    picked = if (p.id in picked) picked - p.id else picked + p.id
                                }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${p.icon} ${p.name}", Modifier.weight(1f),
                                color = if (p.id in picked) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                            if (p.id in picked) Icon(Icons.Filled.Check, null,
                                tint = MaterialTheme.colorScheme.primary)
                        }
                        cats.filter { it.parentId == p.id }.sortedBy { it.sortOrder }
                            .forEach { sub ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            picked = if (sub.id in picked) picked - sub.id else picked + sub.id
                                        }.padding(horizontal = 28.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${sub.icon} ${sub.name}", Modifier.weight(1f),
                                        color = if (sub.id in picked) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface)
                                    if (sub.id in picked) Icon(Icons.Filled.Check, null,
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onConfirm(picked) }) { Text("确定") }
                }
            }
        }
    }
}

/** 物品状态多选弹窗（独立弹窗） */
@Composable
private fun StatusFilterPicker(
    initial: Set<Int>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Int>) -> Unit
) {
    var picked by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text("状态（可多选）", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable {
                                picked = if (s in picked) picked - s else picked + s
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(ItemStatus.label(s), Modifier.weight(1f),
                            color = if (s in picked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
                        if (s in picked) Icon(Icons.Filled.Check, null,
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onConfirm(picked) }) { Text("确定") }
                }
            }
        }
    }
}

/** 日期区间弹窗（独立弹窗）：快捷选项 + 自定义范围（中文日期选择器，可翻月、显示完整星期） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateRangePickerDialog(
    title: String,
    isExpiry: Boolean,
    range: Int,
    from: Long,
    to: Long,
    onDismiss: () -> Unit,
    onConfirm: (Int, Long, Long) -> Unit
) {
    var curRange by remember { mutableIntStateOf(range) }
    var curFrom by remember { mutableLongStateOf(from) }
    var curTo by remember { mutableLongStateOf(to) }
    // 自定义日期：1=起始 2=结束 0=无
    var customPicking by remember { mutableIntStateOf(0) }
    val dateFmt = remember { SimpleDateFormat("yyyy/MM/dd", Locale.CHINA) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp, modifier = Modifier.width(360.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                // 快捷选项（不含"自定义范围"）：按内容宽度贴合，弹窗加宽后一行尽量多排
                val opts = (if (isExpiry) EXPIRY_RANGE_OPTIONS else PURCHASE_RANGE_OPTIONS)
                    .filter { it != "自定义范围" }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    opts.forEachIndexed { idx, label ->
                        SelectPill(
                            label = label,
                            selected = curRange == idx + 1,
                            onClick = { curRange = idx + 1 }
                        )
                    }
                }
                // 自定义范围：两个日期空常驻显示，无需先点"自定义范围"
                Spacer(Modifier.height(14.dp))
                Text("自定义范围", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // 开始日期空：淡蓝包裹
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable { customPicking = 1 }
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text("开始日期", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(0.75f))
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (curFrom > 0) dateFmt.format(Date(curFrom)) else "点击选择",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    // 中间的横线：表示「到」
                    Box(
                        Modifier.width(20.dp).height(1.dp)
                            .background(MaterialTheme.colorScheme.outline)
                    )
                    // 结束日期空：淡蓝包裹
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable { customPicking = 2 }
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text("结束日期", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(0.75f))
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (curTo > 0) dateFmt.format(Date(curTo)) else "点击选择",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onConfirm(curRange, curFrom, curTo) }) { Text("确定") }
                }
            }
        }
    }
    // 自定义日期：用自绘中文选择器，支持翻月、完整星期名、本地午夜毫秒
    if (customPicking > 0) {
        ChineseDatePickerDialog(
            initialMillis = if (customPicking == 1) curFrom else curTo,
            title = if (customPicking == 1) "选择起始日期" else "选择结束日期",
            onDismiss = { customPicking = 0 },
            onConfirm = { ts ->
                if (customPicking == 1) {
                    curFrom = ts
                    if (curTo in 1 until ts) curTo = ts
                    customPicking = 2
                } else {
                    curTo = maxOf(ts, curFrom)
                    curRange = 99
                    customPicking = 0
                }
            }
        )
    }
}

/** 常驻分类胶囊：选中=主色实心，未选中=浅色底（参考图左右滑动分类样式） */
@Composable
private fun CategoryChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.height(38.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/** 单件物品行：左侧主图/图标，名称+分类+位置，右侧价格×数量 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(
    item: ItemEntity,
    extraFees: List<com.example.ledger.data.ItemExtraFeeEntity> = emptyList(),
    cat: com.example.ledger.data.ItemCategory?,
    soonDays: Int,
    selected: Boolean,
    selectMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelect: () -> Unit,
    onZoom: (android.graphics.Bitmap) -> Unit
) {
    val expiry = remember(item.validityType, item.validityAmount, item.validityUnit,
        item.fixedExpiryDate, item.purchaseDate, soonDays) { item.expiryInfo(soonDays) }
    WhiteCard {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp)
                .combinedClickable(
                    onClick = { if (selectMode) onSelect() else onClick() },
                    onLongClick = { if (!selectMode) onLongClick() }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectMode) {
                Checkbox(checked = selected, onCheckedChange = { onSelect() },
                    modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(4.dp))
            }
            // 多选/全选后仍保留物品图片或分类图标，仅在其前面追加勾选框
            if (item.imagePath.isNotBlank() && File(item.imagePath).exists()) {
                val bmp = remember(item.imagePath) {
                    runCatching { BitmapFactory.decodeFile(item.imagePath) }.getOrNull()
                }
                if (bmp != null) {
                    Image(
                        bmp.asImageBitmap(), null,
                        Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                            .clickable { onZoom(bmp) },
                        contentScale = ContentScale.Crop
                    )
                } else {
                    CatAvatar(cat)
                }
            } else {
                CatAvatar(cat)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = buildString {
                    cat?.let { append(it.icon + " " + it.name) }
                    if (item.location.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(item.location)
                    }
                    if (item.status != ItemStatus.IN_USE) {
                        if (isNotEmpty()) append(" · ")
                        append(ItemStatus.label(item.status))
                    }
                }
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (expiry.level == ExpiryLevel.SOON || expiry.level == ExpiryLevel.EXPIRED) {
                    val badgeColor = if (expiry.level == ExpiryLevel.EXPIRED)
                        androidx.compose.ui.graphics.Color(0xFFC62828)
                    else androidx.compose.ui.graphics.Color(0xFFE65100)
                    Text(
                        "${ValidityType.subject(item.validityType)} · ${expiry.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor, maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (item.price > 0) {
                    Text(money(item.price), fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (item.quantity > 1) {
                    Text("×${item.quantity}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
                item.dailyCost(extraFees)?.let { daily ->
                    Text("日均 ${money(daily)}", style = MaterialTheme.typography.labelSmall,
                        color = billIncomeGreen)
                }
            }
        }
    }
}

@Composable
private fun CatAvatar(cat: com.example.ledger.data.ItemCategory?) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(parseColor(cat?.colorHex ?: "#9E9E9E").copy(alpha = 0.25f)),
        Alignment.Center
    ) {
        Text(cat?.icon ?: "📦", fontSize = 22.sp)
    }
}

@Composable
private fun SelectAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, Modifier.size(20.dp),
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/** 多选统计弹窗：选中物品的总数/总价值、按分类汇总、按状态汇总 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectedItemStatsDialog(
    items: List<ItemEntity>,
    itemCatMap: Map<Long, com.example.ledger.data.ItemCategory>,
    onDismiss: () -> Unit
) {
    val totalCount = items.size
    val totalQty = items.sumOf { it.quantity }
    val totalValue = items.sumOf { it.price * it.quantity }
    val grouped = remember(items, itemCatMap) {
        val map = mutableMapOf<Long, MutableList<ItemEntity>>()
        items.forEach { item ->
            val cat = itemCatMap[item.categoryId]
            val rootId = if (cat != null && cat.parentId != 0L) cat.parentId else item.categoryId
            map.getOrPut(rootId) { mutableListOf() }.add(item)
        }
        map.map { (id, list) ->
            val v = list.sumOf { it.price * it.quantity }
            ItemCategoryStat(
                cat = itemCatMap[id],
                count = list.sumOf { it.quantity },
                value = v,
                ratio = if (totalValue > 0) (v / totalValue).toFloat() else 0f
            )
        }.sortedByDescending { it.value }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选中物品统计（$totalCount 件）") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("物品种类", style = MaterialTheme.typography.labelMedium)
                        Text("$totalCount", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("总数量", style = MaterialTheme.typography.labelMedium)
                        Text("$totalQty", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("总价值", style = MaterialTheme.typography.labelMedium)
                        Text(money(totalValue), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("按分类汇总", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                if (grouped.isEmpty()) {
                    Text("暂无分类数据", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline)
                } else {
                    grouped.forEach { s ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${s.cat?.icon ?: "📦"} ${s.cat?.name ?: "未分类"} · ${s.count} 件")
                            Text(money(s.value), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("按状态汇总", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).forEach { st ->
                    val c = items.count { it.status == st }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(ItemStatus.label(st))
                        Text("$c 件", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchCategoryDialog(
    cats: List<com.example.ledger.data.ItemCategory>,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var target by remember { mutableLongStateOf(0L) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量改分类") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                cats.filter { it.parentId == 0L }.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { target = c.id }
                        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = target == c.id, onClick = { target = c.id })
                        Text(c.icon + " " + c.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = target != 0L, onClick = { onConfirm(target) }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
