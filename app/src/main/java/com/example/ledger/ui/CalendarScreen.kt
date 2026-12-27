package com.example.ledger.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.RecordEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.abs
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

private val DAY_CELL_HEIGHT = 48.dp
private fun plainMoney(v: Double): String = "%,.2f".format(Locale.CHINA, v)

/** 计算某个月的每日收支汇总（供左右相邻页预览使用） */
private fun summariesFor(records: List<RecordEntity>, ym: YearMonth, zone: ZoneId): Map<LocalDate, DaySummary> {
    val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return records.filter { it.timestamp >= start && it.timestamp < end && !it.excludeFromStats }
        .groupBy { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
        .mapValues { (_, items) ->
            DaySummary(
                expense = items.filter { it.type == 0 }.sumOf { it.amount },
                income = items.filter { it.type == 1 }.sumOf { it.amount },
                count = items.size
            )
        }
}

/** 月历网格需要的行数（固定高度，三页对齐且避免切月时抖动） */
private fun rowsFor(ym: YearMonth): Int {
    val leading = ym.atDay(1).dayOfWeek.value % 7
    return (leading + ym.lengthOfMonth() + 6) / 7
}

/** 格子里用的紧凑金额：整数不带小数，否则最多两位 */
private fun cellAmount(v: Double): String {
    if (v <= 0.0) return "0"
    val l = v.toLong()
    return if (v - l < 0.005) l.toString()
           else "%.2f".format(Locale.CHINA, v).trimEnd('0').trimEnd('.')
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(vm: AppViewModel, nav: NavHostController) {
    val ym by vm.calendarMonth.collectAsState()
    val summaries by vm.calendarDaySummaries.collectAsState()
    val records by vm.records.collectAsState()
    val catMap by vm.categoryMap.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val simpleCategoryLabels by vm.simpleCategoryLabels.collectAsState()
    val showLunar by vm.showCalendarLunar.collectAsState()
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now() }

    var selectedDate by remember { mutableStateOf(today) }
    var showMonthPicker by remember { mutableStateOf(false) }
    // 三页连续平移：三页始终同时渲染（上月/本月/下月），视口任何时刻都有内容，切月不会有空白。
    // 跟手关键：拖动期间只用同步的 dragPages 记录偏移（不启动协程），保证每帧位移不丢、不滞后；
    // 松手后才启动一次动画协程吸附到目标页。
    val swipeScope = rememberCoroutineScope()
    var dragPages by remember { mutableFloatStateOf(0f) }   // 单位：屏，[-1, 1]，拖动中实时更新
    var lastVelocity by remember { mutableFloatStateOf(0f) } // 最近一帧的滑动速度（屏/秒）
    var lastDragAt by remember { mutableLongStateOf(0L) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val configuration = LocalConfiguration.current
    val screenWidthPx = with(LocalDensity.current) { configuration.screenWidthDp.dp.toPx() }
    val screenWidthDp = configuration.screenWidthDp.dp
    // 三页数据：以当前 ym 为基准，[-1, 0, +1] 三个月份
    val pageMonths = listOf(ym.minusMonths(1), ym, ym.plusMonths(1))
    val pageSummaries = remember(records, ym, zone) {
        pageMonths.map { summariesFor(records, it, zone) }
    }
    val billListState = rememberLazyListState()
    val fullRows = rowsFor(ym)
    val fullGridHeight = (fullRows * 48).dp
    // 收缩满程 = 需要收起的行高之和；手指拖过这段距离，进度正好 0→1（1:1 跟手）
    val fullCollapsePx = with(LocalDensity.current) { ((fullRows - 1) * 48).dp.toPx() }.coerceAtLeast(1f)
    // 月份切换后行数会变（5 行 ↔ 6 行 ↔ 4 行），拖动/滚动回调是 remember/pointerInput 长生命周期闭包，
    // 必须通过 State 读取最新值，否则会沿用首次组合时的旧行程导致拖动比例错位。
    val fullCollapsePxState = rememberUpdatedState(fullCollapsePx)

    // 日历收缩：连续进度由 Animatable 驱动，支持手指拖动跟手缩放。
    // collapseProgress 直接决定容器高度与两层 alpha；拖动时同步累加（跟手），松手再吸附到最近端。
    val collapseScope = rememberCoroutineScope()
    val collapseAnim = remember { Animatable(0f) }
    var collapseProgress by remember { mutableFloatStateOf(0f) }
    var collapseTarget by remember { mutableFloatStateOf(0f) } // 0=展开 1=收缩
    var collapseJob by remember { mutableStateOf<Job?>(null) }

    // 手指拖动：按位移比例同步更新进度（不启动协程，保证跟手、不丢帧）
    fun dragCollapseBy(dragPx: Float) {
        collapseJob?.cancel()
        val total = fullCollapsePxState.value
        collapseProgress = (collapseProgress - dragPx / total).coerceIn(0f, 1f)
    }
    // 松手：平滑吸附到最近的展开/收缩端，动画放慢到 1000ms
    fun settleCollapse(target: Float? = null) {
        val to = target ?: (if (collapseProgress > 0.5f) 1f else 0f)
        if (collapseTarget == to && collapseJob?.isActive == true) return
        collapseTarget = to
        collapseJob?.cancel()
        collapseJob = collapseScope.launch {
            collapseAnim.snapTo(collapseProgress)
            collapseAnim.animateTo(to, tween(1000, easing = FastOutSlowInEasing)) {
                collapseProgress = value
            }
        }
    }

    // 账单列表滚动：按手指位移量逐帧跟手收缩/展开日历，而不是触发一次性动画。
    // 向上滑先收缩日历（消费位移，账单暂不滚），收缩满后账单才滚；向下滑反之先展开。
    val collapseConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                val total = fullCollapsePxState.value
                return when {
                    // 向上滑 + 日历还没收缩满 → 用位移跟手收缩
                    dy < 0f && collapseProgress < 1f -> {
                        val needPx = (1f - collapseProgress) * total
                        val consumePx = minOf(-dy, needPx)
                        collapseJob?.cancel()
                        collapseProgress = (collapseProgress + consumePx / total).coerceIn(0f, 1f)
                        Offset(0f, -consumePx)
                    }
                    // 向下滑 + 日历还没展开满 → 用位移跟手展开
                    dy > 0f && collapseProgress > 0f -> {
                        val needPx = collapseProgress * total
                        val consumePx = minOf(dy, needPx)
                        collapseJob?.cancel()
                        collapseProgress = (collapseProgress - consumePx / total).coerceIn(0f, 1f)
                        Offset(0f, consumePx)
                    }
                    else -> Offset.Zero
                }
            }

            // 手指离开后吸附到最近端（slow fling 也会走到这里）
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                settleCollapse()
                return Velocity.Zero
            }
        }
    }
    val selectedRow = if (selectedDate.year == ym.year && selectedDate.monthValue == ym.monthValue) {
        val leading = ym.atDay(1).dayOfWeek.value % 7
        (leading + selectedDate.dayOfMonth - 1) / 7
    } else 0
    // 收缩几何（方案 A：整块网格上移，选中行顶到窗口顶部 —— 与参考录屏一致）：
    //   窗口高度从整月(fullRows*48)收缩到一行(48dp)；网格整体上移 selectedRow*48*p，
    //   p=1 时选中行正好落在窗口顶部、独占 48dp（在表头正下方）。
    //   选中行在窗口内的 y = selectedRow*48*(1-p)，始终落在 [0, windowHeight-48]，绝不空白。
    //   上方行随网格上移移出上沿、下方行随窗口收矮被裁掉，全程排版不压缩、跟手。
    val windowHeight = fullGridHeight - (fullGridHeight - DAY_CELL_HEIGHT) * collapseProgress
    // 网格上移量（px）：选中行索引 × 行高 × 进度；收缩到底时选中行精确落在窗口顶部。
    // 用自定义 layout 自行测量与放置（见下方网格容器），完全掌控位置，
    // 不依赖 requiredHeight/offset 等修饰符的约束协商行为。
    val gridShiftPx = with(LocalDensity.current) { (selectedRow * 48 * collapseProgress).dp.roundToPx() }
    val pageWidth = screenWidthDp - 32.dp
    LaunchedEffect(ym) {
        if (ym.year != selectedDate.year || ym.monthValue != selectedDate.monthValue) {
            selectedDate = if (ym.year == today.year && ym.monthValue == today.monthValue) today
                           else ym.atDay(1)
        }
    }

    val monthExpense = summaries.values.sumOf { it.expense }
    val monthIncome = summaries.values.sumOf { it.income }

    val dayRecs = remember(records, selectedDate) {
        val start = selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        records.filter { it.timestamp >= start && it.timestamp < end }
            .sortedByDescending { it.timestamp }
    }
    val dayExpense = dayRecs.filter { it.type == 0 && !it.excludeFromStats }.sumOf { it.amount }
    val dayIncome = dayRecs.filter { it.type == 1 && !it.excludeFromStats }.sumOf { it.amount }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent),
            title = {
                Row(
                    modifier = Modifier.clickable { showMonthPicker = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${ym.year}年${ym.monthValue}月")
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Filled.ArrowDropDown,
                        "选择年月", Modifier.size(20.dp)
                    )
                }
            },
            actions = {
                TextButton(onClick = { vm.setCalendarMonth(YearMonth.from(today)); selectedDate = today }) {
                    Text("回到本月")
                }
            }
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // ---------- 月度汇总：固定在顶部，不参与滚动，也不会跟着日历收缩 ----------
            WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Text("收 ${plainMoney(monthIncome)}", color = incomeAmountColor(),
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    Text("支 ${plainMoney(monthExpense)}", color = expenseAmountColor(),
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    Text("余 ${plainMoney(monthIncome - monthExpense)}",
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                }
            }

            // ---------- 月历网格：上下拖动即可收缩/展开，与账单有无无关 ----------
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { collapseJob?.cancel() },
                            onDragEnd = { settleCollapse() },
                            onDragCancel = { settleCollapse() }
                        ) { _, dragAmount ->
                            // 跟手缩放：向上拖( dragAmount<0 )收缩↑，向下拖展开↓
                            dragCollapseBy(dragAmount)
                        }
                    }
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    // 星期表头：固定显示，不随收缩消失，也不跟着日期上下滚动
                    Row(Modifier.fillMaxWidth().height(20.dp)) {
                        listOf("日", "一", "二", "三", "四", "五", "六").forEach {
                            Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                // 裁剪窗口：高度从整月收缩到选中行这一行（48dp）。
                // 根因（已在真机与 Compose 源码确认）：子内容若用 requiredHeight 声明 240dp、
                // 而父窗口只有 48dp，Compose 会把超出约束的内容自动居中放置，
                // 产生 (240-48)/2 = 96dp = 2 行的固定偏移（选第 4 行时直接移出窗口变空白）。
                // 因此这里用 Box + 自定义 layout：网格按无界高度自然测量，
                // 由 layout 自己报告窗口高度并把网格放到 -gridShiftPx 处，物理上不可能错位。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(windowHeight)
                        .clipToBounds()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    settleJob?.cancel()
                                    lastVelocity = 0f
                                    lastDragAt = System.currentTimeMillis()
                                },
                                onDragEnd = {
                                    val cur = dragPages
                                    val fling = kotlin.math.abs(lastVelocity) > 1.2f && kotlin.math.abs(cur) > 0.04f
                                    val target = when {
                                        cur < -0.18f || (fling && lastVelocity < 0f) -> -1f
                                        cur > 0.18f || (fling && lastVelocity > 0f) -> 1f
                                        else -> 0f
                                    }
                                    settleJob = swipeScope.launch {
                                        Animatable(cur).animateTo(target, spring()) { dragPages = value }
                                        dragPages = 0f
                                        when {
                                            target < 0f -> vm.nextCalendarMonth()
                                            target > 0f -> vm.prevCalendarMonth()
                                        }
                                    }
                                },
                                onDragCancel = {
                                    settleJob = swipeScope.launch {
                                        Animatable(dragPages).animateTo(0f, spring()) { dragPages = value }
                                        dragPages = 0f
                                    }
                                }
                            ) { _, dx ->
                                val step = dx / screenWidthPx
                                dragPages = (dragPages + step).coerceIn(-1f, 1f)
                                val now = System.currentTimeMillis()
                                val dt = (now - lastDragAt).coerceAtLeast(8L)
                                lastDragAt = now
                                val v = step * 1000f / dt
                                lastVelocity = lastVelocity * 0.5f + v * 0.5f
                            }
                        }
                ) {
                    // 网格按无界高度自然测量（整月 240dp），不向窗口压扁：
                    // 由 layout 精确报告「窗口高度」，并把网格放到 y = -gridShiftPx 处。
                    // 这样窗口顶部对应的网格行号恒为 gridShiftPx / 行高 = selectedRow × 进度，
                    // 收缩到底正好显示选中行，不受任何约束协商/自动居中影响。
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(
                                    Constraints(
                                        minWidth = constraints.minWidth,
                                        maxWidth = constraints.maxWidth,
                                        minHeight = 0,
                                        maxHeight = Constraints.Infinity
                                    )
                                )
                                val winPx = constraints.maxHeight
                                layout(placeable.width, winPx) {
                                    placeable.placeRelative(0, -gridShiftPx)
                                }
                            }
                    ) {
                        pageMonths.forEachIndexed { index, month ->
                            val isCenter = index == 1
                            CalendarGrid(
                                yearMonth = month,
                                summaries = pageSummaries[index],
                                selectedDate = if (isCenter) selectedDate else LocalDate.MIN,
                                today = if (isCenter) today else LocalDate.MIN,
                                interactive = isCenter,
                                showLunar = showLunar,
                                modifier = Modifier
                                    .width(pageWidth)
                                    .offset {
                                        IntOffset((((index - 1) + dragPages) * screenWidthPx).toInt(), 0)
                                    },
                                onSelect = { selectedDate = it }
                            )
                        }
                    }
                }
                }
            }

            // ---------- 当日汇总：固定在日历下方，不参与滚动 ----------
            WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${selectedDate.monthValue}月${selectedDate.dayOfMonth}日",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("收 ${plainMoney(dayIncome)}", color = incomeAmountColor(),
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false)
                            Text("支 ${plainMoney(dayExpense)}", color = expenseAmountColor(),
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false)
                            Text("余 ${plainMoney(dayIncome - dayExpense)}",
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false)
                        }
                    }
                    // 当天有账单时只显示当日收支，不显示农历/节日
                    if (showLunar && dayRecs.isEmpty()) {
                        val lunarMd = com.example.ledger.data.LunarUtil.lunarMonthDay(selectedDate)
                        val special = com.example.ledger.data.LunarUtil.dayLabel(selectedDate)
                        val suffix = if (special.isNotBlank() && special != lunarMd && !lunarMd.endsWith(special))
                            " · $special" else ""
                        if (lunarMd.isNotBlank()) {
                            Text("农历$lunarMd$suffix", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }

            // ---------- 当日账单：独立滚动，手势驱动日历收缩 ----------
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).nestedScroll(collapseConnection),
                state = billListState,
                // 底部留白直接由 contentPadding 精确给定，换设备/换导航模式时与悬浮胶囊保持固定间距
                contentPadding = PaddingValues(bottom = mainBottomSpace())
            ) {
                if (dayRecs.isEmpty()) {
                    item {
                        WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text("当日暂无账单", modifier = Modifier.fillMaxWidth().padding(24.dp),
                                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                } else {
                    item {
                        WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                            dayRecs.forEachIndexed { i, rec ->
                                val cat = catMap[rec.categoryId]
                                val label = billCategoryLabel(cat, catMap, simpleCategoryLabels)
                                CompactBillRow(
                                    rec = rec,
                                    cat = cat,
                                    accountLabel = accountShortLabel(accounts, rec.accountId),
                                    label = label,
                                    onClick = { nav.navigate("recordDetail/${rec.id}") },
                                    larger = true
                                )
                                if (i < dayRecs.lastIndex) {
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
            }
        }
    }

    if (showMonthPicker) {
        MonthWheelDialog(
            initial = ym,
            onConfirm = { picked ->
                vm.setCalendarMonth(picked)
                selectedDate = if (picked.year == today.year && picked.monthValue == today.monthValue)
                    today else picked.atDay(1)
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false }
        )
    }
}

@Composable
private fun CalendarGrid(
    yearMonth: YearMonth,
    summaries: Map<LocalDate, DaySummary>,
    selectedDate: LocalDate,
    today: LocalDate,
    interactive: Boolean = true,
    showLunar: Boolean = false,
    modifier: Modifier = Modifier,
    onSelect: (LocalDate) -> Unit
) {
    val first = yearMonth.atDay(1)
    val daysInMonth = yearMonth.lengthOfMonth()
    // 周日=0 开头：dayOfWeek 周一=1..周日=7 → 对 7 取模得到 0..6
    val leading = first.dayOfWeek.value % 7
    val cells = leading + daysInMonth
    val rows = (cells + 6) / 7

    // 所有行保持完整 48dp 排版，不压缩内容；收缩由外层裁剪窗口 + 整块平移实现
    Column(modifier) {
        (0 until rows).forEach { r ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { c ->
                    val index = r * 7 + c
                    val day = index - leading + 1
                    if (day in 1..daysInMonth) {
                        val date = yearMonth.atDay(day)
                        DayCell(
                            date = date,
                            summary = summaries[date],
                            selected = date == selectedDate,
                            isToday = date == today,
                            interactive = interactive,
                            showLunar = showLunar,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(date) }
                        )
                    } else {
                        Spacer(Modifier.weight(1f).height(DAY_CELL_HEIGHT))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    summary: DaySummary?,
    selected: Boolean,
    isToday: Boolean,
    interactive: Boolean = true,
    showLunar: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // 选中色：在淡蓝容器基础上混入少量主色稍微加深，自动适配明暗主题
    val selectedBg = androidx.compose.ui.graphics.lerp(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.primary,
        0.18f
    )
    val bg = if (selected) selectedBg else Color.Transparent
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
             else MaterialTheme.colorScheme.onSurface
    val outline = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(0.55f)
                  else MaterialTheme.colorScheme.outline
    val expense = summary?.expense ?: 0.0
    val income = summary?.income ?: 0.0
    val expText = if (expense > 0) "-${cellAmount(expense)}" else "+0"
    val incText = if (income > 0) "+${cellAmount(income)}" else "+0"
    // 金额按字符数自适应字号，保证长数字也完整显示（含符号最多 7 位）
    fun amtSize(t: String) = when {
        t.length >= 7 -> 6.5.sp
        t.length >= 6 -> 7.5.sp
        else -> 8.5.sp
    }
    val hasBill = summary != null
    // 有账单的日期只显示当日收支，不显示农历/节日；相邻页不算农历（ICU 换算较重），
    // 只在中央可交互页且无账单时显示农历，优先节日/节气，否则农历。
    val lunar = if (interactive && showLunar && !hasBill) com.example.ledger.data.LunarUtil.dayLabel(date) else ""
    val lunarColor = if (date.dayOfWeek.value > 5) MaterialTheme.colorScheme.error.copy(0.75f)
                     else MaterialTheme.colorScheme.outline
    val cellMod = if (interactive) {
        modifier.height(DAY_CELL_HEIGHT).padding(1.dp).clip(RoundedCornerShape(8.dp))
            .background(bg).clickable(onClick = onClick)
    } else {
        modifier.height(DAY_CELL_HEIGHT).padding(1.dp).clip(RoundedCornerShape(8.dp)).background(bg)
    }
    Box(cellMod, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // 公历「多少号」——放大显示
            Text(
                date.dayOfMonth.toString(),
                fontSize = 16.sp,
                lineHeight = 17.sp,
                fontWeight = if (isToday || selected) FontWeight.Bold else FontWeight.Medium,
                color = fg
            )
            if (hasBill) {
                // 有账单：只显示支出/收入金额，农历与节日让位给收支
                Text(
                    expText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = amtSize(expText), lineHeight = 8.sp),
                    color = if (expense > 0) expenseAmountColor() else outline,
                    maxLines = 1, softWrap = false
                )
                Text(
                    incText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = amtSize(incText), lineHeight = 8.sp),
                    color = if (income > 0) incomeAmountColor() else outline,
                    maxLines = 1, softWrap = false
                )
            } else if (lunar.isNotBlank()) {
                // 无账单：用农历/节日占位
                Text(
                    lunar,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    color = lunarColor,
                    maxLines = 1, softWrap = false
                )
            }
        }
    }
}
