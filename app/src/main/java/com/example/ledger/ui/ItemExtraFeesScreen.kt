package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavHostController
import com.example.ledger.data.ItemExtraFeeEntity
import com.example.ledger.data.ItemExtraFeeTypes
import java.text.SimpleDateFormat
import java.util.*

/**
 * 物品额外费用管理页：一个物品可添加多条额外费用，
 * 每条含费用说明、金额、类型（支出/收入）、日期时间、是否计入日均成本。
 * 支出增加物品成本，收入冲减物品成本。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemExtraFeesScreen(vm: AppViewModel, nav: NavHostController, itemId: Long) {
    val context = LocalContext.current
    val item by vm.allItems.collectAsState()
    val feeMap by vm.itemExtraFeeMap.collectAsState()
    val curItem = remember(itemId, item) { item.find { it.id == itemId } }
    val fees = feeMap[itemId].orEmpty()
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }

    var showEditor by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<ItemExtraFeeEntity?>(null) }

    BackHandler { nav.popBackStack() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("额外费用") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                IconButton(onClick = {
                    if (curItem == null) {
                        Toast.makeText(context, "物品不存在", Toast.LENGTH_SHORT).show()
                    } else {
                        editingId = 0L
                        showEditor = true
                    }
                }) {
                    Icon(Icons.Filled.Add, "新增费用", tint = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val expenseTotal = fees.filter { it.type != ItemExtraFeeTypes.INCOME }.sumOf { it.amount }
            val incomeTotal = fees.filter { it.type == ItemExtraFeeTypes.INCOME }.sumOf { it.amount }
            val netTotal = expenseTotal - incomeTotal
            val dailyTotal = fees.filter { it.countInDailyCost }.sumOf { it.signedAmount() }
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(curItem?.name ?: "物品", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("费用净额", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                        Text(signedMoney(netTotal), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("支出合计", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                        Text(money(expenseTotal), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("收入合计", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                        Text(money(incomeTotal), style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("计入日均成本", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                        Text(signedMoney(dailyTotal), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                    Text("共 ${fees.size} 笔 · 支出增加成本、收入冲减成本；勾选的费用按持有天数摊销",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            }

            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("费用明细", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    if (fees.isEmpty()) {
                        Text("暂无额外费用，点击右上角 + 添加",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(vertical = 18.dp))
                    } else {
                        fees.forEach { fee ->
                            val isIncome = fee.type == ItemExtraFeeTypes.INCOME
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    editingId = fee.id
                                    showEditor = true
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isIncome) MaterialTheme.colorScheme.tertiaryContainer
                                            else MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(if (isIncome) "收入" else "支出",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isIncome) MaterialTheme.colorScheme.onTertiaryContainer
                                                else MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                        Text(fee.description.ifBlank { "费用" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium, maxLines = 1)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(if (fee.date > 0) dateFmt.format(Date(fee.date)) else "未填日期时间",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.outline)
                                        if (fee.countInDailyCost) {
                                            Text("计入日均成本",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary)
                                        } else {
                                            Text("不计入日均成本",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline)
                                        }
                                    }
                                }
                                Text(
                                    money(fee.amount),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isIncome) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.primary
                                )
                                IconButton(onClick = { pendingDelete = fee }) {
                                    Icon(Icons.Filled.Delete, "删除费用",
                                        tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            if (fee != fees.last()) HorizontalDivider()
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showEditor && curItem != null) {
        val editing = fees.firstOrNull { it.id == editingId }
        ExtraFeeEditor(
            existing = editing,
            defaultDate = curItem.purchaseDate.takeIf { it > 0 } ?: System.currentTimeMillis(),
            onDismiss = { showEditor = false },
            onSave = { desc, amount, type, date, countInDaily ->
                if (editing == null) {
                    vm.addItemExtraFee(
                        ItemExtraFeeEntity(
                            itemId = itemId, description = desc, amount = amount, type = type,
                            date = date, countInDailyCost = countInDaily
                        )
                    )
                } else {
                    vm.updateItemExtraFee(
                        editing.copy(
                            description = desc, amount = amount, type = type,
                            date = date, countInDailyCost = countInDaily
                        )
                    )
                }
                showEditor = false
            }
        )
    }

    pendingDelete?.let { fee ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这笔额外费用？") },
            text = { Text("${fee.type} ${money(fee.amount)}${if (fee.description.isBlank()) "" else " · ${fee.description}"}") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteItemExtraFee(fee)
                    pendingDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtraFeeEditor(
    existing: ItemExtraFeeEntity?,
    defaultDate: Long,
    onDismiss: () -> Unit,
    onSave: (String, Double, String, Long, Boolean) -> Unit
) {
    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
    var desc by remember(existing?.id) { mutableStateOf(existing?.description ?: "") }
    var amount by remember(existing?.id) {
        mutableStateOf(existing?.amount?.takeIf { it > 0 }?.toString() ?: "")
    }
    var type by remember(existing?.id) {
        mutableStateOf(if (existing?.type == ItemExtraFeeTypes.INCOME)
            ItemExtraFeeTypes.INCOME else ItemExtraFeeTypes.EXPENSE)
    }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.takeIf { it > 0 } ?: defaultDate) }
    var countInDaily by remember(existing?.id) {
        mutableStateOf(existing?.countInDailyCost ?: true)
    }
    var showDate by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(if (existing == null) "新增额外费用" else "编辑额外费用",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = desc, onValueChange = { desc = it },
                    label = { Text("费用说明（选填）") },
                    placeholder = { Text("如：顺丰运费、上门安装、售后赔付") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = amount, onValueChange = { amount = it },
                    label = { Text("金额") }, prefix = { Text("¥") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("费用类型", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ItemExtraFeeTypes.TYPES.forEach { t ->
                            FilterChip(
                                selected = type == t,
                                onClick = { type = t },
                                label = { Text(t) }
                            )
                        }
                    }
                    Text("支出增加成本，收入冲减成本",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }

                Row(
                    Modifier.fillMaxWidth().clickable { showDate = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("费用日期时间", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f))
                    Text(dateFmt.format(Date(date)), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("计入日均成本", style = MaterialTheme.typography.bodyMedium)
                        Text("开启后按持有天数摊销到物品日均成本",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    Switch(checked = countInDaily, onCheckedChange = { countInDaily = it })
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val v = amount.trim().toDoubleOrNull()
                        if (v == null || v <= 0) {
                            Toast.makeText(context, "请输入大于 0 的金额", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        onSave(desc.trim(), v, type, date, countInDaily)
                    }) { Text("保存") }
                }
            }
        }
    }

    if (showDate) {
        BillDateTimePickerDialog(
            initialMillis = date,
            onDismiss = { showDate = false },
            onConfirm = { picked ->
                date = picked
                showDate = false
            }
        )
        DisableDialogDim()
    }
}

/** 带负号的净额显示，避免 money() 输出 ¥-10.00 */
internal fun signedMoney(v: Double): String = if (v < 0) "-${money(-v)}" else money(v)
