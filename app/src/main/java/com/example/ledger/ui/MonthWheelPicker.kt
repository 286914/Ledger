package com.example.ledger.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 滚轮式年月选择器（参考图样式：中间选中项放大高亮，上下渐隐）。
 * 零依赖，纯 Compose 实现，支持上下拖动滚动。
 */
@Composable
fun MonthWheelDialog(
    initial: YearMonth,
    onConfirm: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
    transparentScrim: Boolean = false
) {
    val years = remember { (1970..2100).toList() }
    val months = remember { (1..12).toList() }
    var year by remember { mutableIntStateOf(initial.year) }
    var month by remember { mutableIntStateOf(initial.monthValue) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties()
    ) {
        if (transparentScrim) DisableDialogDim()
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f), Alignment.Center) {
                        WheelColumn(
                            items = years,
                            selected = year,
                            onSelect = { year = it },
                            label = { "${it} 年" }
                        )
                    }
                    Spacer(Modifier.width(24.dp))
                    Box(Modifier.weight(1f), Alignment.Center) {
                        WheelColumn(
                            items = months,
                            selected = month,
                            onSelect = { month = it },
                            label = { "${it} 月" }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton(onClick = { onConfirm(YearMonth.of(year, month)) }) {
                        Text("确定", style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/**
 * 年月日滚轮选择器：购买日期等需要快速选择的场景，直接上下滚动年/月/日。
 * 与年月滚轮共用同一套交互，返回本地 00:00 毫秒。
 */
@Composable
fun DateWheelDialog(
    initialMillis: Long,
    title: String = "选择日期",
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val initialDate = remember(initialMillis) {
        if (initialMillis > 0)
            Instant.ofEpochMilli(initialMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        else LocalDate.now()
    }
    var year by remember { mutableIntStateOf(initialDate.year) }
    var month by remember { mutableIntStateOf(initialDate.monthValue) }
    val maxDay = remember(year, month) { YearMonth.of(year, month).lengthOfMonth() }
    var day by remember { mutableIntStateOf(initialDate.dayOfMonth.coerceAtMost(maxDay)) }

    // 月份变化时（如 1 月 31 日切到 2 月），把日收敛到当月最大天数。
    LaunchedEffect(maxDay) { day = day.coerceAtMost(maxDay) }

    val years = remember { (1970..2100).toList() }
    val months = remember { (1..12).toList() }
    val days = remember(maxDay) { (1..maxDay).toList() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f), Alignment.Center) {
                        WheelColumn(items = years, selected = year, onSelect = { year = it },
                            label = { "${it} 年" })
                    }
                    Box(Modifier.weight(1f), Alignment.Center) {
                        WheelColumn(items = months, selected = month, onSelect = { month = it },
                            label = { "${it} 月" })
                    }
                    Box(Modifier.weight(1f), Alignment.Center) {
                        WheelColumn(items = days, selected = day, onSelect = { day = it },
                            label = { "${it} 日" })
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = {
                        onConfirm(
                            LocalDate.of(year, month, day.coerceAtMost(maxDay))
                                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        )
                    }) {
                        Text("确定", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/**
 * 只选年份的滚轮弹窗（年统计用）。与月份选择器共用同一套滚轮交互。
 */
@Composable
fun YearWheelDialog(
    initialYear: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val years = remember { (1970..2100).toList() }
    var year by remember { mutableIntStateOf(initialYear) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(Modifier.padding(horizontal = 32.dp, vertical = 20.dp)) {
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    WheelColumn(
                        items = years,
                        selected = year,
                        onSelect = { year = it },
                        label = { "${it} 年" }
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton(onClick = { onConfirm(year) }) {
                        Text("确定", style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/** 单列滚轮。items 为可选整数值，selected 为当前值，label 决定显示文本。 */
@Composable
fun WheelColumn(
    items: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    label: (Int) -> String,
    modifier: Modifier = Modifier,
    visibleRows: Int = 5
) {
    val rowH = 46.dp
    val halfRows = visibleRows / 2
    val density = LocalDensity.current
    val rowHpx = with(density) { rowH.toPx() }
    var index by remember(items) { mutableIntStateOf(items.indexOf(selected).coerceAtLeast(0)) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    // 外部 selected 变化时同步内部索引
    LaunchedEffect(selected) {
        val target = items.indexOf(selected).coerceAtLeast(0)
        if (target != index) { index = target; dragOffset = 0f }
    }

    Box(
        modifier
            .height(rowH * visibleRows)
            // 用稳定 key：items 由 remember 持有本就稳定，但显式 Unit 避免调用方传入新建 List 时中断手势
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        // 松手后把剩余偏移吸附回 0（最多半格）
                        val from = dragOffset
                        scope.launch {
                            animate(
                                initialValue = from,
                                targetValue = 0f,
                                animationSpec = tween(140)
                            ) { value, _ -> dragOffset = value }
                        }
                    },
                    onDragCancel = { dragOffset = 0f }
                ) { _, dy ->
                    var next = dragOffset + dy
                    // 拖动跨过一格时推进索引，让列表连续滚动
                    while (next >= rowHpx && index > 0) {
                        index -= 1; next -= rowHpx; onSelect(items[index])
                    }
                    while (next <= -rowHpx && index < items.lastIndex) {
                        index += 1; next += rowHpx; onSelect(items[index])
                    }
                    dragOffset = next
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // 中间选中高亮条
        Box(
            Modifier.fillMaxWidth().height(rowH)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(10.dp)
                )
        )
        // 显示上下各 2 行 + 中间行
        for (d in -halfRows..halfRows) {
            val i = index + d
            if (i !in items.indices) continue
            val yPx = d * rowHpx + dragOffset
            val distance = abs(d * rowHpx + dragOffset) / rowHpx
            val alpha = when {
                distance < 0.5f -> 1f
                distance < 1.5f -> 0.55f
                else -> 0.25f
            }
            Text(
                label(items[i]),
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        translationY = yPx
                        this.alpha = alpha
                    },
                fontSize = if (distance < 0.5f) 24.sp else 19.sp,
                fontWeight = if (distance < 0.5f) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
