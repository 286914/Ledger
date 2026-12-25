package com.example.ledger.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ledger.data.LunarUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 账单日期时间选择器（图片样式）：
 * - 顶部大号月份 + 小号年份，点击弹出居中年月滚轮确认后跳转；
 * - 周日开头日历，格子显示农历/节日/节气，选中日带下划线；
 * - 三页连续平移 + 弹簧动画切月（同账单日历页手感）；
 * - 「设置时间」可折叠，展开为紧凑的 时:分 滚轮（带惯性快速滚动、点击直达）。
 */
@Composable
fun BillDateTimePickerDialog(
    initialMillis: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val initial = remember(initialMillis) {
        if (initialMillis > 0)
            Instant.ofEpochMilli(initialMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
        else LocalDateTime.now()
    }
    var year by remember { mutableIntStateOf(initial.year) }
    var month by remember { mutableIntStateOf(initial.monthValue) }
    var day by remember { mutableIntStateOf(initial.dayOfMonth) }
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var showYearMonthDialog by remember { mutableStateOf(false) }

    val ym = YearMonth.of(year, month)
    LaunchedEffect(ym) { day = day.coerceAtMost(ym.lengthOfMonth()) }

    val pageMonths = remember(ym) { listOf(ym.minusMonths(1), ym, ym.plusMonths(1)) }
    // 固定预留 6 行高度：任何月份高度一致，切月时弹窗不会抖动
    val gridHeight = (6 * 42).dp
    var dragPages by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var lastVelocity by remember { mutableFloatStateOf(0f) }
    var lastDragAt by remember { mutableLongStateOf(0L) }
    val swipeScope = rememberCoroutineScope()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(0.94f)) {
                val pageWidth = maxWidth
                val density = LocalDensity.current
                val pageWidthPx = with(density) { pageWidth.toPx() }

                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    // 顶部：大号月份 + 小号年份，点击弹年月滚轮
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable { showYearMonthDialog = true }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text("${month}月", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(6.dp))
                        Text("${year}", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(bottom = 5.dp))
                    }

                    Spacer(Modifier.height(10.dp))

                    // 星期行（周日开头）
                    Row(Modifier.fillMaxWidth()) {
                        listOf("日", "一", "二", "三", "四", "五", "六").forEach { w ->
                            Text(w, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.height(2.dp))

                    // 三页日历：上月/本月/下月并排，随手势整体平移，松手弹簧吸附
                    Box(
                        Modifier.fillMaxWidth().height(gridHeight).clipToBounds()
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        settleJob?.cancel()
                                        lastVelocity = 0f
                                        lastDragAt = System.currentTimeMillis()
                                    },
                                    onDragEnd = {
                                        val cur = dragPages
                                        val fling = abs(lastVelocity) > 1.2f && abs(cur) > 0.04f
                                        val target = when {
                                            cur < -0.18f || (fling && lastVelocity < 0f) -> -1f
                                            cur > 0.18f || (fling && lastVelocity > 0f) -> 1f
                                            else -> 0f
                                        }
                                        settleJob = swipeScope.launch {
                                            Animatable(cur).animateTo(target, spring()) { dragPages = value }
                                            dragPages = 0f
                                            // 关键：pointerInput(Unit) 闭包捕获的是初始 ym，必须实时读取
                                            // 当前 year/month，否则翻月永远基于初始月 ±1，只能在相邻两月间跳。
                                            val base = YearMonth.of(year, month)
                                            when {
                                                target < 0f -> {
                                                    val n = base.plusMonths(1); year = n.year; month = n.monthValue
                                                }
                                                target > 0f -> {
                                                    val p = base.minusMonths(1); year = p.year; month = p.monthValue
                                                }
                                            }
                                            settleJob = null
                                        }
                                    },
                                    onDragCancel = {
                                        settleJob = swipeScope.launch {
                                            Animatable(dragPages).animateTo(0f, spring()) { dragPages = value }
                                            dragPages = 0f
                                            settleJob = null
                                        }
                                    }
                                ) { _, dx ->
                                    val step = dx / pageWidthPx
                                    dragPages = (dragPages + step).coerceIn(-1f, 1f)
                                    val now = System.currentTimeMillis()
                                    val dt = (now - lastDragAt).coerceAtLeast(8L)
                                    lastDragAt = now
                                    val v = step * 1000f / dt
                                    lastVelocity = lastVelocity * 0.5f + v * 0.5f
                                }
                            }
                    ) {
                        pageMonths.forEachIndexed { index, m ->
                            val center = index == 1
                            PickerCalendarGrid(
                                yearMonth = m,
                                selectedDay = if (center) day else -1,
                                interactive = center,
                                modifier = Modifier.width(pageWidth).graphicsLayer {
                                    translationX = ((index - 1) + dragPages) * pageWidthPx
                                },
                                onSelect = { day = it }
                            )
                        }
                    }

                    // 设置时间：左侧小字提示，时间滚轮常驻
                    Text(
                        "设置时间",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth().height(140.dp).padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(Modifier.weight(1f), Alignment.Center) {
                            TimeWheelColumn((0..23).toList(), hour, { hour = it },
                                label = { "%02d".format(it) })
                        }
                        Text(":", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 4.dp))
                        Box(Modifier.weight(1f), Alignment.Center) {
                            TimeWheelColumn((0..59).toList(), minute, { minute = it },
                                label = { "%02d".format(it) })
                        }
                    }

                    Row(Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = onDismiss) { Text("取消") }
                        TextButton(onClick = {
                            val chosenDay = day.coerceAtMost(YearMonth.of(year, month).lengthOfMonth())
                            val ts = LocalDateTime.of(year, month, chosenDay, hour, minute)
                                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            onConfirm(ts)
                        }) { Text("确定", color = MaterialTheme.colorScheme.primary) }
                    }
                }

                if (showYearMonthDialog) {
                    MonthWheelDialog(
                        initial = YearMonth.of(year, month),
                        onConfirm = { picked ->
                            year = picked.year
                            month = picked.monthValue
                            day = day.coerceAtMost(picked.lengthOfMonth())
                            showYearMonthDialog = false
                        },
                        onDismiss = { showYearMonthDialog = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerCalendarGrid(
    yearMonth: YearMonth,
    selectedDay: Int,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val first = yearMonth.atDay(1)
    val leading = first.dayOfWeek.value % 7   // 周日开头
    val daysInMonth = yearMonth.lengthOfMonth()
    val cells = leading + daysInMonth
    val rows = (cells + 6) / 7
    val today = LocalDate.now()
    Column(modifier.padding(horizontal = 2.dp)) {
        repeat(rows) { r ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { c ->
                    val d = r * 7 + c - leading + 1
                    if (d in 1..daysInMonth) {
                        val date = yearMonth.atDay(d)
                        val selected = interactive && d == selectedDay
                        Column(
                            Modifier.weight(1f).height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .then(if (interactive) Modifier.clickable { onSelect(d) } else Modifier),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                d.toString(), fontSize = 16.sp,
                                fontWeight = if (selected || date == today) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                textDecoration = if (selected) TextDecoration.Underline else null
                            )
                            val label = if (interactive) LunarUtil.dayLabel(date) else ""
                            Text(
                                label, fontSize = 9.sp, maxLines = 1,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f).height(42.dp))
                    }
                }
            }
        }
    }
}

/**
 * 紧凑时间滚轮：选中项黑色大字、上下灰色小字渐隐，无高亮条。
 * 手感：慢速拖动精确跟手、松手吸附最近一格；快速甩动按速度施加适度惯性跨多格；
 * 点击任意行直达精确值。兼顾「快速滑动」与「精确定位」。
 */
@Composable
private fun TimeWheelColumn(
    items: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    label: (Int) -> String,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 34.dp,
    visibleRows: Int = 5
) {
    val density = LocalDensity.current
    val rowHpx = with(density) { rowHeight.toPx() }
    val scope = rememberCoroutineScope()
    var pos by remember { mutableFloatStateOf(items.indexOf(selected).coerceAtLeast(0).toFloat()) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var lastVelocity by remember { mutableFloatStateOf(0f) }   // 松手前速度（格/秒）
    var lastDragAt by remember { mutableLongStateOf(0L) }
    val half = visibleRows / 2

    // selected 由外部（吸附完成/点击）改变时，同步内部位置，避免显示与真实值错位
    LaunchedEffect(selected) {
        val target = items.indexOf(selected).coerceAtLeast(0).toFloat()
        if (settleJob == null && kotlin.math.abs(pos - target) > 0.01f) pos = target
    }

    fun settleTo(targetIndex: Int) {
        settleJob?.cancel()
        settleJob = scope.launch {
            val target = targetIndex.coerceIn(0, items.lastIndex).toFloat()
            Animatable(pos).animateTo(target, spring()) { pos = value }
            pos = target
            onSelect(items[targetIndex.coerceIn(0, items.lastIndex)])
            settleJob = null
        }
    }

    Box(
        modifier.height(rowHeight * visibleRows).clipToBounds()
            // 关键：key 用 Unit，不能用 items（每次重组新建 List 会取消正在进行的拖动手势）
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        settleJob?.cancel(); settleJob = null
                        lastVelocity = 0f
                        lastDragAt = System.currentTimeMillis()
                    },
                    onDragEnd = {
                        // 慢速（速度小）吸附最近一格精确定位；快速甩动按速度多跨几格
                        val fling = if (abs(lastVelocity) > 4f) (lastVelocity * 0.20f).coerceIn(-12f, 12f) else 0f
                        settleTo((pos + fling).roundToInt())
                    },
                    onDragCancel = { settleTo(pos.roundToInt()) }
                ) { _, dy ->
                    // 拖动只更新本地位置；不每帧 onSelect，避免父重组打断手势
                    val step = -dy / rowHpx
                    pos = (pos + step).coerceIn(0f, items.lastIndex.toFloat())
                    val now = System.currentTimeMillis()
                    val dt = (now - lastDragAt).coerceAtLeast(8L)
                    lastDragAt = now
                    val v = step * 1000f / dt   // 格/秒
                    lastVelocity = lastVelocity * 0.6f + v * 0.4f
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val base = pos.roundToInt()
        for (d in -half..half) {
            val idx = base + d
            if (idx !in items.indices) continue
            val yPx = (idx - pos) * rowHpx
            val dist = abs(idx - pos)
            val isCenter = dist < 0.5f
            val alpha = when {
                dist < 0.6f -> 1f
                dist < 1.5f -> 0.5f
                else -> 0.25f
            }
            Text(
                label(items[idx]),
                modifier = Modifier.align(Alignment.Center)
                    .graphicsLayer { translationY = yPx; this.alpha = alpha }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { settleTo(idx) },
                fontSize = if (isCenter) 26.sp else 16.sp,
                fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
