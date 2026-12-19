package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ledger.data.ExpiryInfo
import com.example.ledger.data.ExpiryLevel
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ValidityType
import com.example.ledger.data.ValidityUnit
import com.example.ledger.data.expiryInfo
import java.text.SimpleDateFormat
import java.util.*

/**
 * 有效期编辑组件（保质期 / 保修期 / 有效期至 / 无），添加页与详情页共用。
 * 左标签右值的行内风格，与整体 UI 统一。到期状态用统一函数计算。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ValidityEditor(
    type: Int,
    amount: Int,
    unit: Int,
    fixedDate: Long,
    purchaseDate: Long,
    soonDays: Int,
    onTypeChange: (Int) -> Unit,
    onAmountChange: (Int) -> Unit,
    onUnitChange: (Int) -> Unit,
    onFixedDateChange: (Long) -> Unit
) {
    var typePicker by remember { mutableStateOf(false) }
    var unitPicker by remember { mutableStateOf(false) }
    var datePicker by remember { mutableStateOf(false) }

    val dateFmt = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }
    // 构造临时对象复用统一到期计算，避免逻辑重复
    val preview = remember(type, amount, unit, fixedDate, purchaseDate, soonDays) {
        ItemEntity(
            name = "", purchaseDate = purchaseDate, validityType = type,
            validityAmount = amount, validityUnit = unit, fixedExpiryDate = fixedDate
        ).expiryInfo(soonDays)
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        InlineActionRow("有效期类型", ValidityType.label(type), onClick = { typePicker = true })
        when (type) {
            ValidityType.SHELF_LIFE -> InlineEditRow(
                "保质期时长",
                value = if (amount > 0) amount.toString() else "",
                displayText = if (amount > 0) "$amount 天" else "",
                placeholder = "点击填写天数", numeric = true, intOnly = true,
                onSave = { onAmountChange(it.toIntOrNull()?.coerceAtLeast(0) ?: 0) }
            )
            ValidityType.WARRANTY -> {
                InlineEditRow(
                    "保修时长",
                    value = if (amount > 0) amount.toString() else "",
                    displayText = if (amount > 0) "$amount ${ValidityUnit.label(unit)}" else "",
                    placeholder = "点击填写时长", numeric = true, intOnly = true,
                    onSave = { onAmountChange(it.toIntOrNull()?.coerceAtLeast(0) ?: 0) }
                )
                InlineActionRow("保修单位", ValidityUnit.label(unit), onClick = { unitPicker = true })
            }
            ValidityType.FIXED_DATE -> InlineActionRow(
                "到期日期",
                value = if (fixedDate > 0) dateFmt.format(Date(fixedDate)) else "",
                placeholder = "点击选择日期", onClick = { datePicker = true }
            )
        }
        if (preview.endDate > 0) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("到期日：${dateFmt.format(Date(preview.endDate))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f))
                ExpiryBadge(preview)
            }
        }
    }

    if (typePicker) {
        AlertDialog(
            onDismissRequest = { typePicker = false },
            title = { Text("有效期类型") },
            text = {
                Column {
                    listOf(ValidityType.NONE, ValidityType.SHELF_LIFE, ValidityType.WARRANTY, ValidityType.FIXED_DATE)
                        .forEach { t ->
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).clickable {
                                    onTypeChange(t); typePicker = false
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = type == t, onClick = {
                                    onTypeChange(t); typePicker = false
                                })
                                Text(ValidityType.label(t), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                }
            },
            confirmButton = { TextButton(onClick = { typePicker = false }) { Text("关闭") } }
        )
    }

    if (unitPicker) {
        AlertDialog(
            onDismissRequest = { unitPicker = false },
            title = { Text("保修单位") },
            text = {
                Column {
                    listOf(ValidityUnit.DAY, ValidityUnit.MONTH, ValidityUnit.YEAR).forEach { u ->
                        Row(
                            Modifier.fillMaxWidth().height(48.dp).clickable {
                                onUnitChange(u); unitPicker = false
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = unit == u, onClick = {
                                onUnitChange(u); unitPicker = false
                            })
                            Text(ValidityUnit.label(u), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { unitPicker = false }) { Text("关闭") } }
        )
    }

    if (datePicker) {
        DateWheelDialog(
            initialMillis = fixedDate,
            title = "选择到期日期",
            onDismiss = { datePicker = false },
            onConfirm = { picked -> onFixedDateChange(picked); datePicker = false }
        )
    }
}

/** 到期状态胶囊：充足绿 / 临期橙 / 已过期红 */
@Composable
fun ExpiryBadge(info: ExpiryInfo, modifier: Modifier = Modifier) {
    if (info.level == ExpiryLevel.NONE) return
    val (bg, fg, text) = when (info.level) {
        ExpiryLevel.EXPIRED -> Triple(Color(0xFFFDECEC), Color(0xFFC62828), info.label)
        ExpiryLevel.SOON -> Triple(Color(0xFFFFF3E0), Color(0xFFE65100), info.label)
        else -> Triple(Color(0xFFE8F5E9), Color(0xFF2E7D32), info.label)
    }
    Surface(shape = RoundedCornerShape(8.dp), color = bg, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium,
            color = fg, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
