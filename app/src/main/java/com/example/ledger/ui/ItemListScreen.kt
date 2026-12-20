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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.ExpiryLevel
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ItemStatus
import com.example.ledger.data.ValidityType
import com.example.ledger.data.dailyCost
import com.example.ledger.data.expiryInfo
import kotlinx.coroutines.launch
import java.io.File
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
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showFilter by remember { mutableStateOf(false) }
    var filterCat by remember { mutableLongStateOf(0L) } // 0=全部
    var filterStatus by remember { mutableIntStateOf(-1) } // -1=全部
    var sortByExpiry by remember { mutableStateOf(false) } // 按到期日由近到远
    var showExpiryList by remember { mutableStateOf(false) } // 临期清单弹窗
    var showExpiryThreshold by remember { mutableStateOf(false) } // 临期阈值弹窗（从设置页移入）
    var bookSwitchExpanded by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) } // 右上角更多菜单
    var quickCatExpanded by remember { mutableStateOf(false) } // 横滑栏左侧快捷选择分类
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
    val filtered = remember(searchIndex, query, filterCat, filterStatus, sortByExpiry, soonDays) {
        val q = query.trim().lowercase(Locale.CHINA)
        val result = searchIndex.map { it.first }.filter { item ->
            (q.isBlank() || searchIndex.firstOrNull { it.first.id == item.id }?.second?.contains(q) == true) &&
                (filterCat == 0L || item.categoryId == filterCat ||
                    itemCatMap[item.categoryId]?.parentId == filterCat) &&
                (filterStatus == -1 || item.status == filterStatus)
        }
        if (sortByExpiry) {
            // 有到期日的排前面、按到期日由近到远；无到期日的沉底
            result.sortedWith(compareBy(
                { it.validityEndDate() == 0L },
                { it.validityEndDate() }
            ))
        } else result
    }
    val totalValue = remember(filtered) { filtered.sumOf { it.price * it.quantity } }

    // 全选 / 取消全选（二次点击可取消全部）
    fun toggleSelectAll() {
        val all = filtered.map { it.id }.toSet()
        selected = if (all.isNotEmpty() && selected.size >= all.size) emptySet() else all
    }
    val allSelected = filtered.isNotEmpty() && selected.size >= filtered.size

    // 临期 + 已过期物品（当前账本内，不含已处理），供首页小卡与清单弹窗使用
    val expiringItems = remember(items, soonDays) {
        items.filter { it.status != ItemStatus.DISPOSED }
            .map { it to it.expiryInfo(soonDays) }
            .filter { it.second.level == ExpiryLevel.SOON || it.second.level == ExpiryLevel.EXPIRED }
            .sortedBy { it.second.endDate }
    }
    val expiredCount = expiringItems.count { it.second.level == ExpiryLevel.EXPIRED }
    val soonCount = expiringItems.count { it.second.level == ExpiryLevel.SOON }

    Scaffold(
        topBar = {
            if (selectMode) {
                TopAppBar(
                    title = { Text("已选 ${selected.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { exitSelect() }) {
                            Icon(Icons.Filled.Close, "取消多选")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("记物")
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${items.size} 件",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    },
                    actions = {
                        // 右上角统一收进「更多」菜单：统计/分类管理/账本/筛选/临期阈值
                        Box {
                            IconButton(onClick = { moreExpanded = true }) {
                                Icon(Icons.Filled.MoreVert, "更多")
                            }
                            DropdownMenu(
                                expanded = moreExpanded,
                                onDismissRequest = { moreExpanded = false }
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
                                    text = { Text("临期阈值 · 当前 ${soonDays} 天") },
                                    leadingIcon = { Icon(Icons.Filled.NotificationsActive, null) },
                                    onClick = { moreExpanded = false; showExpiryThreshold = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (showFilter) "收起筛选" else "展开筛选") },
                                    leadingIcon = { Icon(Icons.Filled.FilterList, null) },
                                    onClick = { moreExpanded = false; showFilter = !showFilter }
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
                                onDismissRequest = { bookSwitchExpanded = false }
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
                // 搜索框：紧凑药丸形，占地小（参考图样式）
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("搜索物品", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Clear, "清空", Modifier.size(18.dp))
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                )
                // 常驻横滑分类栏（参考图：左侧菜单 + 左右滑动的分类胶囊）
                val parents = remember(itemCatMap) {
                    itemCatMap.values.filter { it.parentId == 0L }.sortedBy { it.sortOrder }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧按钮：快捷选择分类（弹出全部分类列表，含一级+二级，快速筛选）
                    Box {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp).clickable { quickCatExpanded = true }
                        ) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Icon(Icons.Filled.Menu, "快捷选择分类",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        DropdownMenu(
                            expanded = quickCatExpanded,
                            onDismissRequest = { quickCatExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("所有物品(${items.size})") },
                                leadingIcon = { if (filterCat == 0L) Icon(Icons.Filled.Check, null) },
                                onClick = { filterCat = 0L; quickCatExpanded = false }
                            )
                            HorizontalDivider()
                            // 一级分类 + 其下二级分类
                            parents.forEach { p ->
                                val pCount = items.count { i ->
                                    i.categoryId == p.id || itemCatMap[i.categoryId]?.parentId == p.id
                                }
                                DropdownMenuItem(
                                    text = { Text("${p.icon} ${p.name} ($pCount)") },
                                    leadingIcon = { if (filterCat == p.id) Icon(Icons.Filled.Check, null) },
                                    onClick = { filterCat = p.id; quickCatExpanded = false }
                                )
                                itemCatMap.values.filter { it.parentId == p.id }
                                    .sortedBy { it.sortOrder }.forEach { sub ->
                                        val sCount = items.count { it.categoryId == sub.id }
                                        DropdownMenuItem(
                                            text = { Text("    ${sub.icon} ${sub.name} ($sCount)") },
                                            leadingIcon = { if (filterCat == sub.id) Icon(Icons.Filled.Check, null) },
                                            onClick = { filterCat = sub.id; quickCatExpanded = false }
                                        )
                                    }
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
                // 状态筛选条（展开时，仅保留状态维度；分类已常驻上方）
                if (showFilter) {
                    FilterBar(
                        filterStatus = filterStatus,
                        onStatus = { filterStatus = it },
                        sortByExpiry = sortByExpiry,
                        onSortByExpiry = { sortByExpiry = it }
                    )
                }
                // 汇总条
                WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("共 ${filtered.size} 件", style = MaterialTheme.typography.bodyMedium)
                        Text("总价值 ${money(totalValue)}", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = billIncomeGreen)
                    }
                }
                // 临期提醒小卡：有临期/过期物品时常驻，点击查看清单
                if (expiringItems.isNotEmpty()) {
                    ExpirySummaryCard(
                        soonCount = soonCount,
                        expiredCount = expiredCount,
                        soonDays = soonDays,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        onClick = { showExpiryList = true }
                    )
                }
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    ItemRow(
                        item = item,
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
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    // 临期/过期清单弹窗（点首页临期小卡进入）
    if (showExpiryList) {
        ExpiryListDialog(
            entries = expiringItems,
            itemCatMap = itemCatMap,
            soonDays = soonDays,
            onDismiss = { showExpiryList = false },
            onOpen = { id -> showExpiryList = false; nav.navigate("itemDetail/$id") }
        )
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
    zoomBitmap?.let { FullScreenImageDialog(it, "物品图片", onDismiss = { zoomBitmap = null }) }
}

/** 首页临期提醒小卡：显示临期/过期数量，点击查看清单 */
@Composable
private fun ExpirySummaryCard(
    soonCount: Int,
    expiredCount: Int,
    soonDays: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val hasExpired = expiredCount > 0
    val accent = if (hasExpired) androidx.compose.ui.graphics.Color(0xFFC62828)
    else androidx.compose.ui.graphics.Color(0xFFE65100)
    WhiteCard(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)), Alignment.Center
            ) {
                Icon(Icons.Filled.NotificationsActive, null, tint = accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("临期提醒", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                val parts = buildList {
                    if (expiredCount > 0) add("$expiredCount 件已过期")
                    if (soonCount > 0) add("$soonCount 件将在 ${soonDays} 天内到期")
                }
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** 临期/过期物品清单弹窗 */
@Composable
private fun ExpiryListDialog(
    entries: List<Pair<ItemEntity, com.example.ledger.data.ExpiryInfo>>,
    itemCatMap: Map<Long, com.example.ledger.data.ItemCategory>,
    soonDays: Int,
    onDismiss: () -> Unit,
    onOpen: (Long) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("临期与过期物品") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("阈值：剩余 ${soonDays} 天内视为临期",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(6.dp))
                entries.forEach { (item, info) ->
                    val cat = itemCatMap[item.categoryId]
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(item.id) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(cat?.icon ?: "📦", fontSize = 20.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text("${ValidityType.label(item.validityType)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                        ExpiryBadge(info)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun FilterBar(
    filterStatus: Int,
    onStatus: (Int) -> Unit,
    sortByExpiry: Boolean,
    onSortByExpiry: (Boolean) -> Unit
) {
    WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("状态筛选", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(-1, ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).forEach { s ->
                    FilterChip(
                        selected = filterStatus == s,
                        onClick = { onStatus(s) },
                        label = { Text(if (s == -1) "全部" else ItemStatus.label(s)) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = sortByExpiry,
                    onClick = { onSortByExpiry(!sortByExpiry) },
                    leadingIcon = {
                        if (sortByExpiry) Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
                    },
                    label = { Text("按到期日排序") }
                )
            }
        }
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
                item.dailyCost()?.let { daily ->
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
