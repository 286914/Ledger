package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.sp
import com.example.ledger.data.Category
import com.example.ledger.data.LedgerBook
import com.example.ledger.data.RecordEntity
import com.example.ledger.data.UniversalCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 多选操作公共组件：底部操作栏（全选/取消/统计/导出/编辑/删除）+ 对应弹窗。
 * 明细页与搜索页共用；selected 为空集合时整个组件不显示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectHost(
    vm: AppViewModel,
    selected: Set<Long>,
    allCount: Int,
    onSelectAll: () -> Unit,
    onFinish: () -> Unit
) {
    // 取消全选后 selected 为空时底部栏仍需保留，用户才能再次点「全选」
    val allSelected = allCount > 0 && selected.size >= allCount
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allRecords by vm.allRecords.collectAsState()
    val categories by vm.categories.collectAsState()
    val books by vm.books.collectAsState()
    val selectedRecords = remember(allRecords, selected) { allRecords.filter { it.id in selected } }

    var showStats by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportBusy by remember { mutableStateOf(false) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportBusy = true
            val ok = runCatching {
                val text = vm.exportRecordsCsv(selected, UniversalCsv.ExportFormat.SIMPLE)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            exportBusy = false
            Toast.makeText(context, if (ok) "已导出 ${selected.size} 笔账单" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }
    val xlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportBusy = true
            val ok = runCatching {
                val bytes = vm.exportRecordsExcel(selected)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法打开文件")
                }
            }.isSuccess
            exportBusy = false
            Toast.makeText(context, if (ok) "已导出 ${selected.size} 笔账单" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }
    val fileName = "账单-" + SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(java.util.Date()) + ".csv"

    // 极简扁平操作栏（参考图样式）：一排小图标+小字，无底色、无汇总金额；最左"全选"、最右"✓完成"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        tonalElevation = 0.dp
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 全选 / 取消全选（纯文字，靠左；二次点击可取消全部选择）
            Text(
                if (allSelected) "取消全选" else "全选",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onSelectAll)
                    .padding(horizontal = 6.dp, vertical = 8.dp)
            )
            Spacer(Modifier.weight(1f))
            FlatAction(Icons.Filled.BarChart, "统计", enabled = selected.isNotEmpty()) { showStats = true }
            FlatAction(Icons.Filled.IosShare, "导出", enabled = selected.isNotEmpty()) { showExport = true }
            FlatAction(Icons.Filled.Edit, "编辑", enabled = selected.isNotEmpty()) { showEdit = true }
            FlatAction(Icons.Filled.Delete, "删除", danger = true, enabled = selected.isNotEmpty()) { confirmDelete = true }
            Spacer(Modifier.width(4.dp))
            // 完成（✓ 退出多选）
            Icon(
                Icons.Filled.CheckCircle,
                "完成",
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onFinish)
                    .padding(7.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }

    if (showStats) {
        val st = buildStats(selectedRecords, categories, false)
        AlertDialog(
            onDismissRequest = { showStats = false },
            title = { Text("选中账单统计（${selectedRecords.size} 笔）") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("支出", style = MaterialTheme.typography.labelMedium)
                            Text(money(st.expense), fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("收入", style = MaterialTheme.typography.labelMedium)
                            Text(money(st.income), fontWeight = FontWeight.Bold,
                                color = Color(0xFF2E7D32))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val items = st.expenseStats + st.incomeStats
                    if (items.isEmpty()) {
                        Text("暂无分类数据", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline)
                    } else {
                        items.forEach { s ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${s.category.icon} ${s.category.name}")
                                Text(money(s.amount), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStats = false }) { Text("关闭") } }
        )
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("导出选中的 ${selected.size} 笔") },
            text = {
                Column {
                    TextButton(onClick = {
                        showExport = false; csvLauncher.launch(fileName)
                    }) { Text("导出为 CSV（通用格式）") }
                    TextButton(onClick = {
                        showExport = false; xlsxLauncher.launch(fileName.removeSuffix(".csv") + ".xlsx")
                    }) { Text("导出为 Excel（.xlsx）") }
                    if (exportBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text("取消") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除选中账单") },
            text = { Text("确定删除选中的 ${selected.size} 笔账单？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteRecords(selectedRecords)
                    onFinish()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }

    if (showEdit) {
        BatchEditDialog(
            vm = vm,
            categories = categories,
            books = books,
            onDismiss = { showEdit = false },
            onApply = { amount, catId, note, ts, bookId, type ->
                scope.launch {
                    val n = vm.batchEdit(selected, amount, catId, note, ts, bookId, type)
                    Toast.makeText(context, "已修改 $n 笔账单", Toast.LENGTH_SHORT).show()
                    showEdit = false
                    onFinish()
                }
            }
        )
    }
}

@Composable
private fun FlatAction(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val content = if (!enabled) MaterialTheme.colorScheme.outline
                  else if (danger) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, Modifier.size(18.dp), tint = content)
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = content)
    }
}

/** 批量编辑弹窗：先选字段，再填新值，确认后对全部选中账单应用 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchEditDialog(
    vm: AppViewModel,
    categories: List<Category>,
    books: List<LedgerBook>,
    onDismiss: () -> Unit,
    onApply: (
        amount: Double?, categoryId: Long?, note: String?,
        timestamp: Long?, bookId: Long?, type: Int?
    ) -> Unit
) {
    var field by remember { mutableStateOf<String?>(null) }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var dateMillis by remember { mutableLongStateOf(0L) }
    var showDatePicker by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
    var editType by remember { mutableIntStateOf(0) }
    var selectedCatId by remember { mutableStateOf(0L) }
    var selectedBookId by remember { mutableStateOf(0L) }
    // 分类选择复用识别记账的「选择账单分类」弹窗
    var showCategoryPicker by remember { mutableStateOf(false) }
    var pickerType by remember { mutableIntStateOf(editType) }
    var quickAddParent by remember { mutableStateOf<Long?>(null) }
    var pendingCatName by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(categories, pendingCatName) {
        pendingCatName?.let { (name, t) ->
            categories.firstOrNull { it.name == name && it.type == t }?.let { c ->
                editType = c.type
                selectedCatId = c.id
                pendingCatName = null
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                Text("批量编辑", style = MaterialTheme.typography.titleLarge)
                Text("选择要修改的字段，未修改的字段保持原样。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                // 要修改的字段：从上到下纵向排列，白色圆角卡片行，选中蓝色强调（与全站风格统一）
                listOf("金额", "分类", "备注", "日期", "账本", "收支").forEach { f ->
                    val isSel = field == f
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSel) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow
                            )
                            .clickable { field = f }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSel) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(0.35f)
                                ),
                            Alignment.Center
                        ) {
                            if (isSel) {
                                Icon(
                                    Icons.Filled.Check, null,
                                    Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            f,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSel) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))

                when (field) {
                    "金额" -> OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("新金额（所有选中账单将改为该金额）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    "备注" -> OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("新备注") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    "日期" -> {
                        // 复用添加账单时的日期时间选择器（日历滑动 + 时:分滚轮）
                        InlineActionRow(
                            label = "新日期时间",
                            value = if (dateMillis > 0L) dateFmt.format(Date(dateMillis)) else "",
                            placeholder = "点击选择日期时间"
                        ) { showDatePicker = true }
                        Text("选中账单的日期与时间将一并更新为所选时刻",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    "分类" -> {
                        val chosen = categories.firstOrNull { it.id == selectedCatId }
                        val parentName = chosen?.parentId?.takeIf { it != 0L }
                            ?.let { pid -> categories.firstOrNull { it.id == pid }?.name }
                        val chosenLabel = chosen?.let { c ->
                            if (parentName != null) "$parentName · ${c.name}" else c.name
                        } ?: ""
                        InlineActionRow(
                            label = "目标分类",
                            value = chosenLabel,
                            placeholder = "点击选择分类"
                        ) {
                            pickerType = editType
                            showCategoryPicker = true
                        }
                        Text("选择后，选中账单的分类与收支将一并更新为该分类",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    "账本" -> {
                        books.forEach { b ->
                            ListItem(
                                headlineContent = { Text("${b.icon} ${b.name}") },
                                leadingContent = {
                                    RadioButton(
                                        selected = selectedBookId == b.id,
                                        onClick = { selectedBookId = b.id }
                                    )
                                },
                                modifier = Modifier.clickable { selectedBookId = b.id }
                            )
                        }
                    }
                    "收支" -> {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(selected = editType == 0, onClick = { editType = 0 },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("支出") }
                            SegmentedButton(selected = editType == 1, onClick = { editType = 1 },
                                shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("收入") }
                        }
                    }
                    else -> Text("请先选择上方字段", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline)
                }

                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            var amount: Double? = null
                            var catId: Long? = null
                            var note: String? = null
                            var ts: Long? = null
                            var bookId: Long? = null
                            var type: Int? = null
                            when (field) {
                                "金额" -> amount = amountText.toDoubleOrNull().takeIf { it != null && it > 0 }
                                "备注" -> note = noteText
                                "日期" -> ts = dateMillis.takeIf { it > 0L }
                                "分类" -> {
                                    catId = selectedCatId.takeIf { it != 0L }
                                    if (catId != null) type = editType
                                }
                                "账本" -> bookId = selectedBookId.takeIf { it != 0L }
                                "收支" -> type = editType
                            }
                            onApply(amount, catId, note, ts, bookId, type)
                        },
                        enabled = field != null &&
                            (field != "分类" || selectedCatId != 0L) &&
                            (field != "日期" || dateMillis > 0L)
                    ) { Text("应用到选中账单") }
                }
            }
        }
    }

    // 复用添加账单的日期时间选择器：日历滑动切月 + 时:分滚轮，白色圆弧卡片底色
    if (showDatePicker) {
        BillDateTimePickerDialog(
            initialMillis = dateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            onConfirm = { dateMillis = it; showDatePicker = false },
            onDismiss = { showDatePicker = false }
        )
    }

    // 与识别记账「选择账单分类」完全一致的弹窗：收支切换 + 一级/二级白卡格子 + 就地新增分类
    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("选择账单分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ExpenseIncomeSwitch(type = pickerType, onChange = { pickerType = it })
                    Spacer(Modifier.height(10.dp))
                    CategoryPickerCard(
                        cats = categories,
                        type = pickerType,
                        selected = selectedCatId,
                        onPick = { id ->
                            editType = pickerType
                            selectedCatId = id
                            showCategoryPicker = false
                        },
                        onAddCategory = { pid -> quickAddParent = pid },
                        onExpandSelect = { id ->
                            editType = pickerType
                            selectedCatId = id
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("关闭") } }
        )
    }

    quickAddParent?.let { pid ->
        CategoryQuickAddDialog(
            parentId = pid,
            parentName = categories.firstOrNull { it.id == pid }?.name,
            type = pickerType,
            defaultColor = categories.firstOrNull { it.id == pid }?.colorHex ?: "#42A5F5",
            onDismiss = { quickAddParent = null },
            onSave = { c ->
                vm.addCategory(c)
                pendingCatName = c.name to pickerType
                quickAddParent = null
            }
        )
    }
}
