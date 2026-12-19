package com.example.ledger.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.RecordEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

private val incomeGreen = Color(0xFF2E7D32)
private val DAY_CELL_HEIGHT = 48.dp
private fun plainMoney(v: Double): String = "%,.2f".format(Locale.CHINA, v)

/** 计算某个月的每日收支汇总（供左右相邻页预览使用） */
private fun summariesFor(records: List<RecordEntity>, ym: YearMonth, zone: ZoneId): Map<LocalDate, DaySummary> {
    val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return records.filter { it.timestamp >= start && it.timestamp < end }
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
    // 高度按当前月份实际行数计算，切月时用动画平滑过渡，下方模块跟随变化
    val gridHeight by animateDpAsState(
        targetValue = (rowsFor(ym) * 48).dp,
        animationSpec = spring(),
        label = "calendarGridHeight"
    )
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
    val dayExpense = dayRecs.filter { it.type == 0 }.sumOf { it.amount }
    val dayIncome = dayRecs.filter { it.type == 1 }.sumOf { it.amount }

    Scaffold(topBar = {
        TopAppBar(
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
        Column(Modifier.padding(pad)) {
            // ---------- 月度汇总 ----------
            WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Text("收 ${plainMoney(monthIncome)}", color = incomeGreen,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text("支 ${plainMoney(monthExpense)}", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text("余 ${plainMoney(monthIncome - monthExpense)}",
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }

            // ---------- 月历网格（无白底，与页面背景同色） ----------
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        listOf("日", "一", "二", "三", "四", "五", "六").forEach {
                            Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                // 三页连续平移：上月/本月/下月同时渲染在 [-1,0,+1] 三个位置，随 offset 整体移动。
                // 视口内任何时刻都有网格填充，切月无空白；松手吸附到最近整页后重置基准。
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(gridHeight)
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
                                    // 快速轻扫：末段速度够快，即使距离不够也翻页
                                    val fling = kotlin.math.abs(lastVelocity) > 1.2f && kotlin.math.abs(cur) > 0.04f
                                    val target = when {
                                        cur < -0.18f || (fling && lastVelocity < 0f) -> -1f  // 左滑 → 下一月
                                        cur > 0.18f || (fling && lastVelocity > 0f) -> 1f   // 右滑 → 上一月
                                        else -> 0f
                                    }
                                    settleJob = swipeScope.launch {
                                        // 单一状态源：动画直接驱动 dragPages，无双状态叠加跳变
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
                                // 同步累加，不启动协程：每帧位移立即生效，完全跟手、不丢帧
                                val step = dx / screenWidthPx
                                dragPages = (dragPages + step).coerceIn(-1f, 1f)
                                // 记录最近一帧速度（屏/秒），做轻度平滑避免抖动误判
                                val now = System.currentTimeMillis()
                                val dt = (now - lastDragAt).coerceAtLeast(8L)
                                lastDragAt = now
                                val v = step * 1000f / dt
                                lastVelocity = lastVelocity * 0.5f + v * 0.5f
                            }
                        }
                ) {
                    // 三页并排：索引 0=上月 1=本月 2=下月，位置 = (index-1 - pageOffset) * 屏宽
                    pageMonths.forEachIndexed { index, month ->
                        // 相邻页只做视觉占位：不算法农历、不可点击，降低首屏与翻页的组件开销
                        val isCenter = index == 1
                        CalendarGrid(
                            yearMonth = month,
                            summaries = pageSummaries[index],
                            selectedDate = if (isCenter) selectedDate else LocalDate.MIN,
                            today = if (isCenter) today else LocalDate.MIN,
                            interactive = isCenter,
                            modifier = Modifier
                                .width(pageWidth)
                                .graphicsLayer {
                                    translationX = ((index - 1) + dragPages) * screenWidthPx
                                },
                            onSelect = { selectedDate = it }
                        )
                    }
                }
                }
            }

            // ---------- 当日汇总 ----------
            WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedDate.monthValue}月${selectedDate.dayOfMonth}日",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("收 ${plainMoney(dayIncome)}", color = incomeGreen,
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text("支 ${plainMoney(dayExpense)}", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text("余 ${plainMoney(dayIncome - dayExpense)}",
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // ---------- 当日账单卡片 ----------
            LazyColumn(Modifier.fillMaxSize()) {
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
                                val label = if (cat != null && cat.parentId != 0L) {
                                    val parent = catMap[cat.parentId]
                                    if (parent != null) "${parent.name}·${cat.name}" else cat.name
                                } else null
                                CompactBillRow(
                                    rec = rec,
                                    cat = cat,
                                    label = label,
                                    onClick = { nav.navigate("recordDetail/${rec.id}") }
                                )
                                if (i < dayRecs.lastIndex) {
                                    HorizontalDivider(
                                        Modifier.padding(start = 52.dp, end = 12.dp),
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outline.copy(0.1f)
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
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
    modifier: Modifier = Modifier,
    onSelect: (LocalDate) -> Unit
) {
    val first = yearMonth.atDay(1)
    val daysInMonth = yearMonth.lengthOfMonth()
    // 周日=0 开头：dayOfWeek 周一=1..周日=7 → 对 7 取模得到 0..6
    val leading = first.dayOfWeek.value % 7
    val cells = leading + daysInMonth
    val rows = (cells + 6) / 7

    Column(modifier) {
        repeat(rows) { r ->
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
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // 选中用浅色容器，避免深色块压过金额
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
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
    // 相邻页不算法农历（ICU 换算较重），只在中央可交互页计算
    val lunar = if (interactive) com.example.ledger.data.LunarUtil.dayName(date) else ""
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
                // 有账单：显示支出/收入金额
                val es = amtSize(expText)
                Text(
                    expText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = es, lineHeight = 8.sp),
                    color = if (expense > 0) MaterialTheme.colorScheme.error else outline,
                    maxLines = 1, softWrap = false
                )
                val isz = amtSize(incText)
                Text(
                    incText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = isz, lineHeight = 8.sp),
                    color = if (income > 0) incomeGreen else outline,
                    maxLines = 1, softWrap = false
                )
            } else if (lunar.isNotBlank()) {
                // 无账单：用农历占位
                Text(
                    lunar,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    color = if (date.dayOfWeek.value > 5) MaterialTheme.colorScheme.error.copy(0.75f)
                            else MaterialTheme.colorScheme.outline,
                    maxLines = 1, softWrap = false
                )
            }
        }
    }
}
