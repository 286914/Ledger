package com.example.ledger.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import java.text.SimpleDateFormat
import java.time.YearMonth
import java.time.ZoneId
import java.util.*
import kotlin.math.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(vm: AppViewModel, nav: NavHostController) {
    val period by vm.statPeriod.collectAsState()
    val year by vm.statYear.collectAsState()
    val month by vm.month.collectAsState()
    val range by vm.statRange.collectAsState()
    val stats by vm.statStats.collectAsState()
    val rollUp by vm.statRollUpToParent.collectAsState()
    val books by vm.books.collectAsState()
    val statBookIds by vm.statBookIds.collectAsState()
    var tab by remember { mutableIntStateOf(0) } // 0=支出 1=收入
    val data = if (tab == 0) stats.expenseStats else stats.incomeStats
    val total = if (tab == 0) stats.expense else stats.income

    var showRangePicker by remember { mutableStateOf(false) }
    var showMonthPicker by remember { mutableStateOf(false) }
    var showYearPicker by remember { mutableStateOf(false) }
    var showBookPicker by remember { mutableStateOf(false) }
    // 点击标题时按当前周期分流到对应选择器
    fun openTitlePicker() {
        when (period) {
            StatPeriod.MONTH -> showMonthPicker = true
            StatPeriod.YEAR -> showYearPicker = true
            StatPeriod.CUSTOM -> showRangePicker = true
        }
    }
    // 用于统计明细跳转：把选中的账本 id 拼成参数（空 = 全部用 -1 表示）
    val bookIdsArg = if (statBookIds.isEmpty()) "-1" else statBookIds.joinToString("_")
    // 与日历页共用同一套滚轮月份选择器，弹窗初始定位到当前展示年月
    val pickerInitial = remember(period, month, year, range.from) {
        when (period) {
            StatPeriod.MONTH -> month
            StatPeriod.YEAR -> YearMonth.of(year, java.time.LocalDate.now().monthValue)
            StatPeriod.CUSTOM -> YearMonth.from(
                java.time.Instant.ofEpochMilli(range.from).atZone(ZoneId.systemDefault())
            )
        }
    }

    val title = when (period) {
        StatPeriod.MONTH -> "${month.year}年${month.monthValue}月"
        StatPeriod.YEAR -> "${year}年"
        StatPeriod.CUSTOM -> {
            val fmt = SimpleDateFormat("MM/dd", Locale.CHINA)
            "${fmt.format(Date(range.from))} - ${fmt.format(Date(range.to - 1))}"
        }
    }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent),
            title = {
                Row(
                    modifier = Modifier.clickable { openTitlePicker() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Filled.ArrowDropDown, "选择时间",
                        Modifier.size(20.dp)
                    )
                }
            },
            actions = {
                IconButton(onClick = { showBookPicker = true }) {
                    Icon(Icons.Filled.AccountBalanceWallet, "选择统计账本")
                }
                if (period == StatPeriod.YEAR) {
                    IconButton(onClick = { vm.prevStatYear() }) {
                        Icon(Icons.Filled.ChevronLeft, "上一年") }
                    IconButton(onClick = { vm.nextStatYear() }) {
                        Icon(Icons.Filled.ChevronRight, "下一年") }
                } else if (period == StatPeriod.MONTH) {
                    IconButton(onClick = { vm.prevMonth() }) {
                        Icon(Icons.Filled.ChevronLeft, "上月") }
                    IconButton(onClick = { vm.nextMonth() }) {
                        Icon(Icons.Filled.ChevronRight, "下月") }
                } else {
                    IconButton(onClick = { showRangePicker = true }) {
                        Icon(Icons.Filled.CalendarMonth, "选择区间") }
                }
            }
        )
    }) { pad ->
        Column(
            // 底部留白放在滚动内容的内边距里，精确等于 MainBottomSpace，不受 Arrangement.spacedBy 影响
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = mainBottomSpace()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 周期切换、范围与维度统一放进白色圆角卡片
            WhiteCard {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = period == StatPeriod.MONTH,
                            onClick = { vm.setStatPeriod(StatPeriod.MONTH) },
                            shape = SegmentedButtonDefaults.itemShape(0, 3)
                        ) { Text("月统计") }
                        SegmentedButton(
                            selected = period == StatPeriod.YEAR,
                            onClick = { vm.setStatPeriod(StatPeriod.YEAR) },
                            shape = SegmentedButtonDefaults.itemShape(1, 3)
                        ) { Text("年统计") }
                        SegmentedButton(
                            selected = period == StatPeriod.CUSTOM,
                            onClick = { vm.setStatPeriod(StatPeriod.CUSTOM) },
                            shape = SegmentedButtonDefaults.itemShape(2, 3)
                        ) { Text("自定义") }
                    }
                    Spacer(Modifier.height(6.dp))
                    // 账本筛选状态提示
                    val scopeText = if (statBookIds.isEmpty()) "全部账本"
                                    else books.filter { it.id in statBookIds }.joinToString("、") { it.name }
                                        .ifBlank { "${statBookIds.size} 个账本" }
                    Row(
                        Modifier.fillMaxWidth().clickable { showBookPicker = true }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.AccountBalanceWallet, null, Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("统计范围：$scopeText", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(4.dp))
                    // 统计维度：一级汇总（默认） / 二级明细
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rollUp,
                            onClick = { vm.setStatRollUpToParent(true) },
                            label = { Text("按一级汇总") }
                        )
                        FilterChip(
                            selected = !rollUp,
                            onClick = { vm.setStatRollUpToParent(false) },
                            label = { Text("按二级明细") }
                        )
                    }
                }
            }
            ExpenseIncomeSwitch(type = tab, onChange = { tab = it })

            if (period == StatPeriod.CUSTOM) {
                FilledTonalButton(
                    onClick = { showRangePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.DateRange, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                    Text("${fmt.format(Date(range.from))} 至 ${fmt.format(Date(range.to - 1))}")
                }
                Spacer(Modifier.height(16.dp))
            }

            if (data.isEmpty()) {
                WhiteCard {
                    Box(Modifier.fillMaxWidth().height(150.dp), Alignment.Center) {
                        Text("该时段暂无${if (tab == 0) "支出" else "收入"}数据",
                            color = MaterialTheme.colorScheme.outline)
                    }
                }
            } else {
                WhiteCard(Modifier.padding(vertical = 4.dp)) {
                    DonutChart(
                        stats = data,
                        total = total,
                        modifier = Modifier.fillMaxWidth().height(230.dp),
                        isExpense = tab == 0
                    )
                }
                WhiteCard(Modifier.padding(vertical = 4.dp)) {
                    data.forEachIndexed { i, s ->
                        // 与饼图扇区使用同一套自动配色，保证图标背景、进度条、扇区一一对应
                        val sliceColor = chartColor(i)
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                nav.navigate("statDetail/${range.from}/${range.to}/${tab}/${s.category.id}/$bookIdsArg")
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryGlyph(
                                name = s.category.name,
                                icon = s.category.icon,
                                size = 30.dp,
                                containerColor = sliceColor,
                                contentColor = onChartColor(sliceColor),
                                textSizeFactor = 0.44f
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.category.name, style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(
                                    progress = { s.ratio },
                                    modifier = Modifier.fillMaxWidth().height(5.dp),
                                    color = sliceColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(s.amount), fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("${(s.ratio * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                        }
                        if (i < data.lastIndex) {
                            HorizontalDivider(
                                Modifier.padding(horizontal = 12.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outline.copy(0.1f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRangePicker) {
        val zoneId = java.time.ZoneId.systemDefault()
        val fromDate = java.time.Instant.ofEpochMilli(range.from).atZone(zoneId).toLocalDate()
        val toDate = java.time.Instant.ofEpochMilli(range.to - 1).atZone(zoneId).toLocalDate()
        // DateRangePicker 接收 UTC 当日 00:00 的毫秒，不能用本地时区午夜（会差一天）
        val utcStart = fromDate.toEpochDay() * 86_400_000L
        val utcEnd = toDate.toEpochDay() * 86_400_000L
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = utcStart,
            initialSelectedEndDateMillis = utcEnd
        )
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val s = state.selectedStartDateMillis
                    val e = state.selectedEndDateMillis
                    if (s != null) vm.setCustomRange(s, e ?: s)
                    showRangePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showRangePicker = false }) { Text("取消") }
            }
        ) {
            DateRangePicker(state = state)
        }
    }

    if (showMonthPicker) {
        // 与日历页完全相同的滚轮式年月选择：上下拖动选择，确认后统计切到该月
        MonthWheelDialog(
            initial = pickerInitial,
            onConfirm = { picked ->
                vm.setMonth(picked)
                vm.setStatPeriod(StatPeriod.MONTH)
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false }
        )
    }

    if (showYearPicker) {
        YearWheelDialog(
            initialYear = year,
            onConfirm = { picked ->
                vm.setStatYear(picked)
                showYearPicker = false
            },
            onDismiss = { showYearPicker = false }
        )
    }

    if (showBookPicker) {
        AlertDialog(
            onDismissRequest = { showBookPicker = false },
            title = { Text("选择统计账本") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("勾选「全部账本」统计所有账本，或手动勾选多个账本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    ListItem(
                        headlineContent = { Text("📚 全部账本") },
                        leadingContent = {
                            Checkbox(checked = statBookIds.isEmpty(),
                                onCheckedChange = { if (it) vm.clearStatBooks() })
                        },
                        modifier = Modifier.clickable { vm.clearStatBooks() }
                    )
                    HorizontalDivider()
                    books.forEach { b ->
                        val checked = statBookIds.isNotEmpty() && b.id in statBookIds
                        ListItem(
                            headlineContent = { Text("${b.icon} ${b.name}") },
                            leadingContent = {
                                Checkbox(checked = checked, onCheckedChange = {
                                    // 当前是"全部"时，点具体账本先切到只含它的集合，避免误判为取消
                                    if (statBookIds.isEmpty()) vm.setStatBookIds(setOf(b.id))
                                    else vm.toggleStatBook(b.id)
                                })
                            },
                            modifier = Modifier.clickable {
                                if (statBookIds.isEmpty()) vm.setStatBookIds(setOf(b.id))
                                else vm.toggleStatBook(b.id)
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBookPicker = false }) { Text("完成") } }
        )
    }
}

/**
 * 饼图自动配色：与分类是否配置颜色无关，按分类在列表中的索引取色，
 * 保证每个分类颜色都不同（未配色的分类不再是同一个默认灰）。
 */
private val CHART_PALETTE = listOf(
    Color(0xFF4E79A7), Color(0xFFF28E2B), Color(0xFFE15759), Color(0xFF76B7B2),
    Color(0xFF59A14F), Color(0xFFEDC948), Color(0xFFB07AA1), Color(0xFFFF9DA7),
    Color(0xFF9C755F), Color(0xFFBAB0AC), Color(0xFF499894), Color(0xFFD37295),
    Color(0xFF86BCB6), Color(0xFF8CD17D), Color(0xFFF1CE63), Color(0xFFB6992D)
)
fun chartColor(index: Int): Color = CHART_PALETTE[index % CHART_PALETTE.size]

/** 饼图配色较浅时改用深色首字，保证自定义分类的首字图标可读。 */
private fun onChartColor(color: Color): Color {
    val luminance = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
    return if (luminance > 0.68f) Color(0xFF374151) else Color.White
}

@Composable
fun DonutChart(stats: List<CategoryStat>, total: Double, modifier: Modifier = Modifier, isExpense: Boolean = true) {
    var selected by remember { mutableIntStateOf(-1) }
    val progress by animateFloatAsState(1f, tween(900, easing = FastOutSlowInEasing))
    val measure = rememberTextMeasurer()

    LaunchedEffect(stats) { selected = -1 }

    // 预先算好每个扇区：起止角、中点角、颜色、标签。
    // 关键：不完全按真实比例分配扇区——每个分类保底一个可见角度（参考图那样，
    // 0.03% 的小占比也有可见扇区），剩余角度再按真实比例分配。标签百分比仍显示真实占比。
    val slices = remember(stats) {
        var start = -90f
        val n = stats.size
        val minSweep = if (n > 0) minOf(9f, 300f / n) else 0f   // 保底角度，分类多时自动收窄
        val remain = (360f - minSweep * n).coerceAtLeast(0f)     // 剩余按真实比例分配
        stats.mapIndexed { i, s ->
            val sweep = minSweep + s.ratio * remain
            val slice = SliceInfo(
                index = i,
                start = start,
                sweep = sweep,
                mid = start + sweep / 2f,
                color = chartColor(i),
                label = "${s.category.name} ${String.format(Locale.CHINA, "%.2f", s.ratio * 100)}%"
            )
            start += sweep
            slice
        }
    }

    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().pointerInput(stats) {
            detectTapGestures { p ->
                val cx = size.width / 2f; val cy = size.height / 2f
                val r = hypot(p.x - cx, p.y - cy)
                val d = min(size.height * 0.52f, size.width * 0.34f)
                val outer = d * 0.63f
                val inner = d * 0.37f
                if (r in inner..outer) {
                    val angle = ((Math.toDegrees(atan2(p.y - cy, p.x - cx).toDouble()).toFloat() + 90f) + 360f) % 360f
                    var hit = -1
                    slices.forEach { sl ->
                        val a = ((sl.start + 90f) + 360f) % 360f
                        val e = ((sl.start + sl.sweep + 90f) + 360f) % 360f
                        if (a <= e) { if (angle >= a && angle < e) hit = sl.index }
                        else if (angle >= a || angle < e) hit = sl.index
                    }
                    selected = if (hit == selected) -1 else hit
                }
            }
        }) {
            val w = size.width
            val h = size.height
            // 圆环缩小，两侧留出足够空间放分类标签，避免遮挡
            val d = min(h * 0.52f, w * 0.34f)
            val cx = w / 2f
            val cy = h / 2f
            val topLeft = Offset(cx - d / 2f, cy - d / 2f)
            val strokeW = d * 0.26f
            val ringOuter = d / 2f + strokeW / 2f

            val gapTotal = if (stats.size > 1) 2.5f else 0f
            slices.forEach { sl ->
                val sweep = sl.sweep * progress
                val gap = min(gapTotal, sweep * 0.3f)
                val base = sl.color
                drawArc(
                    brush = Brush.linearGradient(listOf(base, base.copy(alpha = 0.72f))),
                    startAngle = sl.start + gap / 2f,
                    sweepAngle = (sweep - gap).coerceAtLeast(0f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(d, d),
                    style = Stroke(width = strokeW),
                    alpha = if (selected == -1 || selected == sl.index) 1f else 0.28f
                )
            }

            // 外部分类标签：按扇区纵向位置就近排布，引线止于文字近端并留空隙（不与文字相连）。
            if (stats.isNotEmpty()) {
                val labelStyle = TextStyle(fontSize = 11.sp, color = Color(0xFF616161))
                val lineColor = Color(0xFF9E9E9E)
                data class Lab(val idx: Int, val angle: Float, val text: String,
                               val textW: Float, val textH: Float, var y: Float)
                val right = mutableListOf<Lab>()
                val left = mutableListOf<Lab>()
                slices.forEach { sl ->
                    val rad = Math.toRadians(sl.mid.toDouble())
                    val tl = measure.measure(sl.label, labelStyle)
                    // 目标纵坐标 = 该扇区中点在圆环外沿的 y，使文字尽量贴近对应部分
                    val targetY = cy + ringOuter * sin(rad).toFloat()
                    val lab = Lab(sl.index, sl.mid, sl.label,
                        tl.size.width.toFloat(), tl.size.height.toFloat(), targetY)
                    // 角度 0=3点钟；cos>=0 在右半，否则左半
                    if (cos(rad) >= 0) right.add(lab) else left.add(lab)
                }
                fun placeLabels(list: MutableList<Lab>, isRight: Boolean) {
                    if (list.isEmpty()) return
                    val sorted = list.sortedBy { it.y }   // 按对应扇区的纵向位置排序
                    val top = h * 0.06f
                    val bottom = h - h * 0.06f
                    val n = sorted.size
                    // 最小行距：保证不重叠；若空间不足则压缩到刚好能放下
                    val minGap = minOf((sorted.maxOf { it.textH }) + 4f, (bottom - top) / n)
                    var prev = top - minGap
                    sorted.forEach { lab ->
                        lab.y = lab.y.coerceIn(top, bottom)
                        lab.y = maxOf(lab.y, prev + minGap)
                        prev = lab.y
                    }
                    val over = prev - bottom
                    if (over > 0f) sorted.forEach { it.y = (it.y - over).coerceAtLeast(top) }

                    val gap = 6f   // 引线终点与文字之间的留白
                    sorted.forEach { lab ->
                        val rad = Math.toRadians(lab.angle.toDouble())
                        val sx = cx + ringOuter * cos(rad).toFloat()
                        val sy = cy + ringOuter * sin(rad).toFloat()
                        val y = lab.y
                        // 文字贴近边缘：右侧右端对齐，左侧左端对齐
                        val textStartX = if (isRight) w - 4f - lab.textW else 4f
                        // 引线止于文字近端：右侧连文字开头，左侧连文字末尾，均与文字留空隙
                        val nearX = if (isRight) textStartX - gap else textStartX + lab.textW + gap
                        drawLine(lineColor, Offset(sx, sy), Offset(nearX, y), strokeWidth = 1f)
                        drawText(measure, lab.text,
                            topLeft = Offset(textStartX, y - lab.textH / 2f), style = labelStyle)
                    }
                }
                placeLabels(left, false)
                placeLabels(right, true)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (selected >= 0) stats[selected].category.name else if (isExpense) "总支出" else "总收入",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center
            )
            Text(
                money(if (selected >= 0) stats[selected].amount else total),
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                color = if (selected >= 0) chartColor(selected)
                        else MaterialTheme.colorScheme.onSurface
            )
            if (selected >= 0) {
                Text("${(stats[selected].ratio * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

private data class SliceInfo(
    val index: Int,
    val start: Float,
    val sweep: Float,
    val mid: Float,
    val color: Color,
    val label: String
)
