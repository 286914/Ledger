package com.example.ledger.ui

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ledger.data.LunarUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/**
 * 中文日期选择器（筛选自定义日期用）。
 *
 * - 顶部不显示标题与已选日期，界面只有年月导航 + 日历网格；
 * - 点击年月文字弹出滚轮，快速选择年 / 月；左右箭头逐月翻页；
 * - 日历网格复用日历页的三页平移：拖动跟手、松手 spring 吸附翻月；
 * - 自绘日历：周一开头、完整星期名、固定 6 行、每格显示农历或节日；
 * - 用无遮罩 Dialog，避免嵌套在筛选弹窗里时两层 scrim 叠加变全黑。
 *
 * @param initialMillis 已有的本地时间毫秒；<=0 表示未选择，默认落到今天。
 * @param onConfirm 返回所选日期的本地 00:00 毫秒。
 */
@Composable
fun ChineseDatePickerDialog(
    initialMillis: Long,
    title: String = "选择日期",
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialDate = remember(initialMillis) {
        if (initialMillis > 0)
            Instant.ofEpochMilli(initialMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        else LocalDate.now()
    }
    var cursor by remember(initialMillis) { mutableStateOf(initialDate.withDayOfMonth(1)) }
    var selected by remember(initialMillis) {
        mutableStateOf(if (initialMillis > 0) initialDate else null)
    }
    // 点击年月弹出的滚轮选择
    var showMonthWheel by remember { mutableStateOf(false) }

    // ---------- 三页平移滑动（复用日历页逻辑） ----------
    val swipeScope = rememberCoroutineScope()
    var dragPages by remember { mutableFloatStateOf(0f) }   // 单位：屏，[-1, 1]
    var lastVelocity by remember { mutableFloatStateOf(0f) }
    var lastDragAt by remember { mutableLongStateOf(0L) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // 页宽：弹窗内日历约 300dp，作为平移与速度换算基准
    val pageWidthPx = with(LocalDensity.current) { 300.dp.toPx() }

    val monthFmt = remember { java.text.SimpleDateFormat("yyyy年M月", Locale.CHINA) }
    val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getDefault()).apply {
        clear()
        set(cursor.year, cursor.monthValue - 1, 1)
    }
    val monthText = monthFmt.format(calendar.time)

    // 三页：上月 / 本月 / 下月
    val pageMonths = listOf(cursor.minusMonths(1), cursor, cursor.plusMonths(1))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        DisableDialogDim()
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.width(340.dp)
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = {
                        settleJob?.cancel()
                        if (cursor.year > 1900) cursor = cursor.minusMonths(1)
                    }) { Icon(Icons.Filled.ChevronLeft, "上个月") }
                    // 点击年月：滚轮快速选择
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.clickable { showMonthWheel = true }
                    ) {
                        Text(
                            monthText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                    IconButton(onClick = {
                        settleJob?.cancel()
                        if (cursor.year < 2100) cursor = cursor.plusMonths(1)
                    }) { Icon(Icons.Filled.ChevronRight, "下个月") }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                        Text(
                            w,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).height(28.dp).wrapContentHeight(Alignment.CenterVertically)
                        )
                    }
                }
                // 三页并排 + 跟手平移 + 松手吸附
                Box(
                    Modifier.fillMaxWidth().height(300.dp).clipToBounds()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    settleJob?.cancel()
                                    lastVelocity = 0f
                                    lastDragAt = System.currentTimeMillis()
                                },
                                onDragEnd = {
                                    val cur = dragPages
                                    val fling = kotlin.math.abs(lastVelocity) > 1.2f &&
                                        kotlin.math.abs(cur) > 0.04f
                                    val target = when {
                                        cur < -0.18f || (fling && lastVelocity < 0f) -> -1f  // 左滑 → 下月
                                        cur > 0.18f || (fling && lastVelocity > 0f) -> 1f   // 右滑 → 上月
                                        else -> 0f
                                    }
                                    settleJob = swipeScope.launch {
                                        Animatable(cur).animateTo(target, spring()) { dragPages = value }
                                        dragPages = 0f
                                        when {
                                            target < 0f -> cursor = cursor.plusMonths(1)
                                            target > 0f -> cursor = cursor.minusMonths(1)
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
                    pageMonths.forEachIndexed { index, month ->
                        val isCenter = index == 1
                        MonthGrid(
                            month = month,
                            selected = if (isCenter) selected else null,
                            interactive = isCenter,
                            modifier = Modifier.width(300.dp).graphicsLayer {
                                translationX = ((index - 1) + dragPages) * pageWidthPx
                            },
                            onSelect = { selected = it }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        enabled = selected != null,
                        onClick = {
                            val date = selected ?: return@TextButton
                            onConfirm(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                        }
                    ) { Text("确定") }
                }
            }
        }
    }

    // 点击年月 -> 滚轮快速选年月（复用同一套 WheelColumn 交互）
    if (showMonthWheel) {
        MonthWheelDialog(
            initial = YearMonth.of(cursor.year, cursor.monthValue),
            onConfirm = { ym ->
                cursor = ym.atDay(1)
                selected = null
                showMonthWheel = false
            },
            onDismiss = { showMonthWheel = false },
            transparentScrim = true
        )
    }
}

/**
 * 去掉所在 Dialog 的黑色遮罩（dim behind）。
 * 嵌套弹窗（筛选 → 日期 → 年月滚轮）多层 scrim 叠加会变成全黑，这里在最内层清掉。
 */
@Composable
internal fun DisableDialogDim() {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }
}

/** 单月网格：固定 6 行，跟手滑动时相邻页仅占位不可点；每格显示农历或节日 */
@Composable
private fun MonthGrid(
    month: LocalDate,
    selected: LocalDate?,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (LocalDate) -> Unit
) {
    val firstOffset = month.dayOfWeek.value - 1 // Monday=1 -> 第 0 列
    val daysInMonth = month.lengthOfMonth()
    Column(modifier) {
        for (row in 0 until 6) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val index = row * 7 + col
                    val day = index - firstOffset + 1
                    val date = if (day in 1..daysInMonth) month.withDayOfMonth(day) else null
                    val isSelected = date != null && date == selected
                    val isToday = date == LocalDate.now()
                    // 相邻页不算农历（ICU 换算较重），只在中央可交互页计算
                    val lunar = if (date != null && interactive) LunarUtil.dayLabel(date) else ""
                    Box(
                        Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    isToday -> MaterialTheme.colorScheme.primaryContainer
                                    else -> Color.Transparent
                                }
                            )
                            .then(if (date != null && interactive) Modifier.clickable { onSelect(date) } else Modifier),
                        Alignment.Center
                    ) {
                        if (date != null) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    day.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                if (lunar.isNotBlank()) {
                                    Text(
                                        lunar,
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(0.85f)
                                        else if (date.dayOfWeek.value > 5) MaterialTheme.colorScheme.error.copy(0.75f)
                                        else MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
