package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * 中文日期选择器。
 *
 * Material3 自带的 DatePicker 在中文（resourceConfigurations=zh）下会把星期标题
 * 全部缩写成「星」，并且内部使用 UTC 午夜毫秒，和 App 存本地午夜毫秒的约定冲突，
 * 容易出现「选择日期」显示异常、确定后日期偏移一天等问题。
 * 这里改用自绘日历：周一开头、完整星期名、本地午夜毫秒，交互和主题统一为蓝色。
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

    val monthFmt = remember { java.text.SimpleDateFormat("yyyy年M月", Locale.CHINA) }
    val fullFmt = remember { java.text.SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }
    val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getDefault()).apply {
        clear()
        set(cursor.year, cursor.monthValue - 1, 1)
    }
    val monthText = monthFmt.format(calendar.time)

    val firstOffset = cursor.dayOfWeek.value - 1 // Monday=1 -> 第 0 列
    val daysInMonth = cursor.lengthOfMonth()
    // 固定 6 行，避免月份切换时高度跳动

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = selected?.let { fullFmt.format(java.util.Date.from(it.atStartOfDay(ZoneId.systemDefault()).toInstant())) }
                        ?: "未选择日期",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = {
                        if (cursor.year > 1900) cursor = cursor.minusMonths(1)
                    }) { Icon(Icons.Filled.ChevronLeft, "上个月") }
                    Text(monthText, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    IconButton(onClick = {
                        if (cursor.year < 2100) cursor = cursor.plusMonths(1)
                    }) { Icon(Icons.Filled.ChevronRight, "下个月") }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth()) {
                    listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                        Text(
                            w,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).height(30.dp).wrapContentHeight(Alignment.CenterVertically)
                        )
                    }
                }
                for (row in 0 until 6) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 7) {
                            val index = row * 7 + col
                            val day = index - firstOffset + 1
                            val date = if (day in 1..daysInMonth) cursor.withDayOfMonth(day) else null
                            val isSelected = date != null && date == selected
                            val isToday = date == LocalDate.now()
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            isToday -> MaterialTheme.colorScheme.primaryContainer
                                            else -> androidx.compose.ui.graphics.Color.Transparent
                                        }
                                    )
                                    .then(if (date != null) Modifier.clickable { selected = date } else Modifier),
                                Alignment.Center
                            ) {
                                if (date != null) {
                                    Text(
                                        day.toString(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null,
                onClick = {
                    val date = selected ?: return@TextButton
                    onConfirm(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                }
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
