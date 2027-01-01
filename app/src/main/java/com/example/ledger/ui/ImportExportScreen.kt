package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.CsvUtil
import com.example.ledger.data.UniversalCsv
import com.example.ledger.data.tagList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

private val EXPORT_DAY_FMT = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
private val EXPORT_STAMP_FMT = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA)
private fun exportStamp() = EXPORT_STAMP_FMT.format(Date())

/** 导入导出入口：账单导入 / 账单导出 / 记物导入 / 记物导出四个独立页面 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportExportScreen(nav: NavHostController) {
    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("导入导出") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "账单与记物数据格式互不混用，请按数据类型选择对应功能。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            WhiteCard {
                Column {
                    ImportEntry(Icons.Filled.Download, "账单导入", "通用格式导入、本 App 账单备份恢复与导入批次管理") {
                        nav.navigate("importBills")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ImportEntry(Icons.Filled.UploadFile, "账单导出", "Excel 表格或 CSV 文件，可按账本、日期、类型、账户、标签、分类筛选") {
                        nav.navigate("exportBills")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ImportEntry(Icons.Filled.Download, "记物导入", "从本 App 记物备份恢复，可追加或覆盖") {
                        nav.navigate("importItems")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ImportEntry(Icons.Filled.UploadFile, "记物导出", "导出本 App 记物备份，可包含物品主图") {
                        nav.navigate("exportItems")
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportEntry(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp), Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

// ==================== 导出账单（行式筛选 + Excel / CSV） ====================
private enum class ExportFilterDialog { FORMAT, BOOKS, DATE, TYPES, ACCOUNTS, TAGS, CATEGORIES }

private fun exportDayText(ms: Long?): String =
    if (ms == null) "不限" else synchronized(EXPORT_DAY_FMT) { EXPORT_DAY_FMT.format(Date(ms)) }

private fun <T> selectionSummary(
    selected: Set<T>,
    options: List<Pair<T, String>>,
    allLabel: String
): String {
    if (selected.isEmpty()) return allLabel
    val labels = options.filter { it.first in selected }.map { it.second.replace("└ ", "") }
    return when (labels.size) {
        0 -> allLabel
        1 -> labels.first()
        else -> "${labels.take(2).joinToString("、")} 等 ${labels.size} 项"
    }
}

@Composable
private fun ExportSelectRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(0.9f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.3f)
        )
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** 所有导出筛选弹窗共用的选项行：整行高亮 + 统一勾选框，选中样式一致 */
@Composable
private fun ExportOptionRow(
    label: String,
    subLabel: String? = null,
    checked: Boolean,
    onToggle: () -> Unit,
    indent: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else Color.Transparent
            )
            .padding(start = if (indent) 16.dp else 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.weight(1f).clickable(onClick = onToggle).padding(vertical = 7.dp)
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (subLabel != null) {
                Text(subLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        if (trailing != null) trailing()
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportOptionSearch(query: String, onQueryChange: (String) -> Unit, placeholder: String) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(18.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, "清除搜索", Modifier.size(18.dp))
                }
            }
        },
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> MultiSelectDialog(
    title: String,
    allLabel: String,
    options: List<Pair<T, String>>,
    selected: Set<T>,
    onToggle: (T) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
    searchable: Boolean = options.size > 6
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val visible = remember(options, q, searchable) {
        if (!searchable || q.isEmpty()) options
        else options.filter { it.second.contains(q, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f))
                if (selected.isNotEmpty()) {
                    TextButton(onClick = {
                        onClear()
                        query = ""
                    }) { Text("清空已选", fontSize = 12.sp) }
                }
            }
        },
        text = {
            Column {
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp))
                }
                if (searchable) ExportOptionSearch(query, { query = it }, "搜索$title")
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    if (q.isEmpty()) {
                        ExportOptionRow(allLabel, checked = selected.isEmpty(), onToggle = onClear)
                        if (visible.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                    visible.forEach { (key, label) ->
                        ExportOptionRow(label, checked = key in selected, onToggle = { onToggle(key) })
                    }
                    if (visible.isEmpty()) {
                        Text("没有匹配的选项", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(vertical = 16.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("确定") } }
    )
}

/** 分类专用弹窗：默认只列一级分类，点箭头展开二级；支持按名称搜索自动展开 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryMultiSelectDialog(
    categories: List<com.example.ledger.data.Category>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(emptySet<Long>()) }
    val q = query.trim()
    val parents = remember(categories) { categories.filter { it.parentId == 0L } }
    val childrenByParent = remember(categories) {
        categories.filter { it.parentId != 0L }.groupBy { it.parentId }
    }
    val filteredParents = remember(parents, childrenByParent, q) {
        if (q.isEmpty()) parents else parents.filter { p ->
            p.name.contains(q, ignoreCase = true) ||
                childrenByParent[p.id]?.any { it.name.contains(q, ignoreCase = true) } == true
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分类", modifier = Modifier.weight(1f))
                if (selected.isNotEmpty()) {
                    TextButton(onClick = {
                        onClear()
                        query = ""
                    }) { Text("清空已选", fontSize = 12.sp) }
                }
            }
        },
        text = {
            Column {
                Text("选一级自动包含其下二级；点箭头展开二级，或直接搜索名称",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp))
                ExportOptionSearch(query, { query = it }, "搜索一级 / 二级分类")
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    if (q.isEmpty()) {
                        ExportOptionRow("全部分类", checked = selected.isEmpty(), onToggle = onClear)
                        if (filteredParents.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                    filteredParents.forEach { p ->
                        val children = childrenByParent[p.id].orEmpty()
                        val parentMatches = q.isNotEmpty() && p.name.contains(q, ignoreCase = true)
                        val shownChildren = if (q.isEmpty() || parentMatches) children
                        else children.filter { it.name.contains(q, ignoreCase = true) }
                        val isExpanded = q.isNotEmpty() || p.id in expanded
                        ExportOptionRow(
                            label = p.name,
                            checked = p.id in selected,
                            onToggle = { onToggle(p.id) },
                            trailing = if (children.isNotEmpty()) {
                                {
                                    IconButton(onClick = {
                                        expanded = if (p.id in expanded) expanded - p.id else expanded + p.id
                                    }) {
                                        Icon(
                                            if (isExpanded) Icons.Filled.KeyboardArrowUp
                                            else Icons.Filled.KeyboardArrowDown,
                                            "展开或收起二级分类"
                                        )
                                    }
                                }
                            } else null
                        )
                        if (isExpanded) {
                            shownChildren.forEach { c ->
                                ExportOptionRow(
                                    label = "└ ${c.name}",
                                    checked = c.id in selected,
                                    onToggle = { onToggle(c.id) },
                                    indent = true
                                )
                            }
                        }
                    }
                    if (filteredParents.isEmpty()) {
                        Text("没有匹配的分类", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(vertical = 16.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("确定") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBillsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var excel by remember { mutableStateOf(true) }

    val allRecords by vm.allRecords.collectAsState()
    val categories by vm.categories.collectAsState()
    val books by vm.books.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val tagHistory by vm.tagHistory.collectAsState()
    val includeImages by vm.includeAttachmentsInBackup.collectAsState()

    // 筛选状态：空集合 = 全部
    var fromDay by remember { mutableStateOf<Long?>(null) }
    var toDay by remember { mutableStateOf<Long?>(null) }
    var types by remember { mutableStateOf(emptySet<Int>()) }
    var bookIds by remember { mutableStateOf(emptySet<Long>()) }
    var accountIds by remember { mutableStateOf(emptySet<Long>()) }
    var tags by remember { mutableStateOf(emptySet<String>()) }
    var categoryIds by remember { mutableStateOf(emptySet<Long>()) }
    var dialog by remember { mutableStateOf<ExportFilterDialog?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var datePickerIsStart by remember { mutableStateOf(true) }

    val filter = remember(fromDay, toDay, types, bookIds, accountIds, tags, categoryIds) {
        UniversalCsv.BillExportFilter(fromDay, toDay, types, bookIds, accountIds, tags, categoryIds)
    }
    val matched = remember(allRecords, categories, filter) {
        allRecords.filter { filter.matches(it, categories) }
    }
    val matchExpense = remember(matched) { matched.filter { it.type == 0 }.sumOf { it.amount } }
    val matchIncome = remember(matched) { matched.filter { it.type == 1 }.sumOf { it.amount } }

    val availableTags = remember(allRecords, tagHistory) {
        (tagHistory + allRecords.flatMap { it.tagList() }).sorted()
    }
    val orderedCats = remember(categories) {
        val result = mutableListOf<com.example.ledger.data.Category>()
        categories.filter { it.parentId == 0L }.forEach { p ->
            result.add(p)
            result.addAll(categories.filter { it.parentId == p.id })
        }
        result
    }

    val bookOptions = remember(books) { books.map { it.id to "${it.icon} ${it.name}" } }
    val typeOptions = listOf(0 to "支出", 1 to "收入")
    val accountOptions = remember(accounts) {
        accounts.map { it.id to it.name } + listOf(0L to "未指定账户")
    }
    val tagOptions = remember(availableTags) { availableTags.map { it to "#$it" } }
    val categoryOptions = remember(orderedCats) {
        orderedCats.map { c -> c.id to (if (c.parentId == 0L) c.name else "└ ${c.name}") }
    }
    val dateSummary = when {
        fromDay == null && toDay == null -> "全部日期"
        fromDay != null && toDay == null -> "${exportDayText(fromDay)} 起"
        fromDay == null -> "截至 ${exportDayText(toDay)}"
        else -> "${exportDayText(fromDay)} ~ ${exportDayText(toDay)}"
    }

    val exportName = remember(excel) {
        "账单-" + SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) + if (excel) ".xlsx" else ".csv"
    }
    val backupFileName = "ledger-bills-backup-${exportStamp()}.csv"

    // 筛选导出（使用 */* 让格式切换时 launcher 保持稳定）
    val filteredExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val isExcel = excel
            val r = runCatching {
                val (bytes, count) = vm.exportFilteredBills(filter, isExcel)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("无法打开文件")
                }
                count
            }
            busy = false
            resultText = r.fold(
                onSuccess = { "✅ 已导出 $it 笔账单（${if (isExcel) "Excel 表格" else "CSV 文件"}）" },
                onFailure = { "❌ 导出失败，请重试" }
            )
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    // 本 App 专用账单备份（含分类/附件图片）
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val ok = runCatching {
                val csv = vm.exportBillsCsv(includeImages)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ 账单备份已导出到所选位置" else "❌ 导出失败，请重试"
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("账单导出") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("本页提供两种导出方式：「本 App 专用备份」可导回本 App 完整恢复；「筛选导出」为通用 Excel / CSV 表格，不含附件图片。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 本 App 专用备份（含附件图片）置于页面上方
            SectionTitle("本 App 专用备份（可导回恢复）")
            AttachmentSwitchCard(
                checked = includeImages,
                onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                title = "备份包含附件图片"
            )
            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "导出账单备份",
                desc = "含账本、分类、账单与附件图片的专用 CSV，可导回本 App 完整恢复",
                enabled = !busy,
                onClick = { backupExportLauncher.launch(backupFileName) }
            )

            // 行式筛选：每项一行，右侧显示当前选择，点击弹出选择窗
            SectionTitle("筛选导出（Excel / CSV 表格）")
            WhiteCard {
                Column {
                    ExportSelectRow("导出格式", if (excel) "Excel 表格" else "CSV 文件") {
                        dialog = ExportFilterDialog.FORMAT
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("导出账本", selectionSummary(bookIds, bookOptions, "全部账本")) {
                        dialog = ExportFilterDialog.BOOKS
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("日期范围", dateSummary) { dialog = ExportFilterDialog.DATE }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("账单类型", selectionSummary(types, typeOptions, "全部类型")) {
                        dialog = ExportFilterDialog.TYPES
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("关联账户", selectionSummary(accountIds, accountOptions, "全部账户")) {
                        dialog = ExportFilterDialog.ACCOUNTS
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("标签", selectionSummary(tags, tagOptions, "全部标签")) {
                        dialog = ExportFilterDialog.TAGS
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("分类", selectionSummary(categoryIds, categoryOptions, "全部分类")) {
                        dialog = ExportFilterDialog.CATEGORIES
                    }
                }
            }
            Text(
                "点击每一行更改选项，多选条件默认「全部」；CSV / Excel 均不含附件图片。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            // 符合条件统计
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("符合条件：${matched.size} 笔", style = MaterialTheme.typography.titleSmall)
                    Text("支出 ${money(matchExpense)}  ·  收入 ${money(matchIncome)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Button(
                onClick = { filteredExportLauncher.launch(exportName) },
                enabled = !busy && matched.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.UploadFile, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("选择位置并导出（${matched.size} 笔）")
            }

            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    when (dialog) {
        ExportFilterDialog.FORMAT -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("导出格式") },
            text = {
                Column {
                    listOf(
                        true to ("Excel 表格" to "Excel / WPS 可直接打开（.xlsx）"),
                        false to ("CSV 文件" to "日期,类型,金额,分类,二级分类,收支账户,标签,备注（.csv）")
                    ).forEach { (isExcel, info) ->
                        ExportOptionRow(
                            label = info.first,
                            subLabel = info.second,
                            checked = excel == isExcel,
                            onToggle = { excel = isExcel; dialog = null }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("确定") } }
        )

        ExportFilterDialog.BOOKS -> MultiSelectDialog(
            title = "导出账本", allLabel = "全部账本",
            options = bookOptions, selected = bookIds,
            onToggle = { id -> bookIds = if (id in bookIds) bookIds - id else bookIds + id },
            onClear = { bookIds = emptySet() }, onDismiss = { dialog = null }
        )

        ExportFilterDialog.DATE -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("日期范围") },
            text = {
                Column {
                    ExportSelectRow("开始日期", exportDayText(fromDay)) {
                        datePickerIsStart = true; showDatePicker = true
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ExportSelectRow("结束日期", exportDayText(toDay)) {
                        datePickerIsStart = false; showDatePicker = true
                    }
                    if (fromDay != null || toDay != null) {
                        TextButton(onClick = { fromDay = null; toDay = null }) { Text("清除日期") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("确定") } }
        )

        ExportFilterDialog.TYPES -> MultiSelectDialog(
            title = "账单类型", allLabel = "全部类型",
            options = typeOptions, selected = types,
            onToggle = { t -> types = if (t in types) types - t else types + t },
            onClear = { types = emptySet() }, onDismiss = { dialog = null }
        )

        ExportFilterDialog.ACCOUNTS -> MultiSelectDialog(
            title = "关联账户", allLabel = "全部账户",
            options = accountOptions, selected = accountIds,
            onToggle = { id -> accountIds = if (id in accountIds) accountIds - id else accountIds + id },
            onClear = { accountIds = emptySet() }, onDismiss = { dialog = null }
        )

        ExportFilterDialog.TAGS -> MultiSelectDialog(
            title = "标签", allLabel = "全部标签",
            options = tagOptions, selected = tags,
            onToggle = { t -> tags = if (t in tags) tags - t else tags + t },
            onClear = { tags = emptySet() }, onDismiss = { dialog = null },
            note = "含任一所选标签即命中"
        )

        ExportFilterDialog.CATEGORIES -> CategoryMultiSelectDialog(
            categories = categories, selected = categoryIds,
            onToggle = { id -> categoryIds = if (id in categoryIds) categoryIds - id else categoryIds + id },
            onClear = { categoryIds = emptySet() }, onDismiss = { dialog = null }
        )

        null -> Unit
    }

    if (showDatePicker) {
        ChineseDatePickerDialog(
            initialMillis = if (datePickerIsStart) fromDay ?: 0L else toDay ?: 0L,
            title = if (datePickerIsStart) "开始日期" else "结束日期",
            onDismiss = { showDatePicker = false },
            onConfirm = { millis ->
                if (datePickerIsStart) {
                    fromDay = millis
                    if (toDay != null && millis > toDay!!) toDay = millis
                } else {
                    toDay = millis
                    if (fromDay != null && millis < fromDay!!) fromDay = millis
                }
                showDatePicker = false
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp))
}

// ==================== 导入账单 ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportBillsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }

    val books by vm.books.collectAsState()
    val currentBookId by vm.currentBookId.collectAsState()
    var targetBookId by remember { mutableStateOf(currentBookId) }
    LaunchedEffect(currentBookId) { targetBookId = currentBookId }
    var pendingPreview by remember { mutableStateOf<UniversalCsv.ParseResult?>(null) }
    var importFileName by remember { mutableStateOf("") }

    // 本 App 账单备份恢复
    var pendingBackupText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

    fun displayName(uri: android.net.Uri): String {
        var name = ""
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: ""
            }
        }
        return name.ifBlank { "导入文件" }
    }

    // 解析 uri 为账单预览：文件选择器与外部「用本应用打开」共用
    suspend fun parseImportUri(uri: android.net.Uri) {
        busy = true; resultText = null
        importFileName = displayName(uri)
        val bytes = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        if (bytes == null) { busy = false; resultText = "❌ 文件无法读取"; return }
        val isXlsx = bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        val parsed = runCatching {
            if (isXlsx) vm.previewUniversalExcel(bytes)
            else vm.previewUniversal(String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"))
        }.getOrNull()
        busy = false
        if (parsed == null) {
            resultText = "❌ 文件解析失败，请确认是有效的 CSV 或 Excel 文件"
        } else if (parsed.records.isEmpty()) {
            resultText = "❌ 未识别到有效账单，请确认表头含「时间/日期」和「金额」列"
        } else {
            pendingPreview = parsed
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch { parseImportUri(uri) }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            busy = false
            handlePickedBackup(text, CsvUtil.BackupKind.BILLS,
                { pendingBackupText = it }, { resultText = it })
        }
    }

    fun doBackupImport(replace: Boolean) {
        val text = pendingBackupText ?: return
        scope.launch {
            busy = true; pendingBackupText = null
            val r = runCatching { vm.importCsv(text, replace, ImportScope.BILLS) }.getOrNull()
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认备份文件完整"
            } else {
                val mode = if (replace) "覆盖" else "追加"
                buildString {
                    append("✅ ${mode}导入完成：分类 ${r.categories} 个，账单 ${r.records} 笔")
                    if (r.attachments > 0) append("\n恢复附件图片 ${r.attachments} 张")
                    if (r.skippedRecords > 0) append("\n跳过 ${r.skippedRecords} 笔（分类缺失）")
                }
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    // 文件管理器打开 CSV/Excel：自动解析一次并消费，避免旋转/重组重复触发
    val externalImportUri by vm.externalImportUri.collectAsState()
    LaunchedEffect(externalImportUri) {
        externalImportUri?.let { uri ->
            parseImportUri(uri)
            vm.clearExternalImport()
        }
    }

    fun doImport(preview: UniversalCsv.ParseResult, replace: Boolean) {
        // 关键：先把预览对话框关掉，否则导入完成后"确认导入"界面会一直留在屏幕上。
        pendingPreview = null
        scope.launch {
            busy = true
            val r = runCatching {
                vm.importUniversal(preview, replace, targetBookId, importFileName)
            }.getOrNull()
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请检查文件内容"
            } else {
                buildString {
                    append("✅ ${if (replace) "覆盖" else "追加"}导入完成：账单 ${r.records} 笔")
                    if (r.categoriesAdded > 0) append("\n新建一级分类 ${r.categoriesAdded} 个")
                    if (r.subcategoriesAdded > 0) append("\n新建二级分类 ${r.subcategoriesAdded} 个")
                    if (r.skipped > 0) append("\n跳过转账等 ${r.skipped} 笔；如需同步账户余额，请到资产页补记转账或调整余额")
                    if (r.errors > 0) append("\n有误 ${r.errors} 条（未导入）")
                    append("\n来源：${r.platform}")
                }
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("账单导入") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "支持钱迹、随手记、鲨鱼记账、一木记账、微信支付、支付宝等导出的 CSV / Excel，自动识别表头与日期/金额/收支格式；转账类账单自动跳过。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var bookMenu by remember { mutableStateOf(false) }
            val targetName = books.firstOrNull { it.id == targetBookId }?.name ?: "日常账本"
            Box {
                OutlinedButton(onClick = { bookMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("导入到账本：$targetName")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.ArrowDropDown, null)
                }
                DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false }) {
                    books.forEach { b ->
                        DropdownMenuItem(
                            text = { Text("${b.icon} ${b.name}") },
                            onClick = { targetBookId = b.id; bookMenu = false }
                        )
                    }
                }
            }
            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Button(onClick = { importLauncher.launch("*/*") }, enabled = !busy,
                modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.FileOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("选择文件并预览")
            }
            Text(
                "导入会生成独立批次，可在「导入账单管理」中整批删除。同名分类自动合并，缺失分类自动创建。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            SectionTitle("本 App 专用备份")
            WhiteCard {
                Column {
                    ImportEntry(Icons.Filled.Restore, "从账单备份恢复", "本 App 专用 CSV 备份（可含附件图片），支持追加或覆盖") {
                        backupImportLauncher.launch("*/*")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    ImportEntry(Icons.Filled.DeleteSweep, "导入账单管理", "按批次查看并删除已导入账单") {
                        nav.navigate("importManage")
                    }
                }
            }
        }
    }

    pendingPreview?.let { preview ->
        ImportPreviewDialog(
            preview = preview,
            onDismiss = { pendingPreview = null },
            onConfirm = { replace -> doImport(preview, replace) }
        )
    }
    ImportModeDialogs(
        pendingText = pendingBackupText,
        scopeLabel = "账单",
        showReplaceConfirm = showReplaceConfirm,
        onPendingClear = { pendingBackupText = null },
        onShowReplace = { showReplaceConfirm = true },
        onDismissReplace = { showReplaceConfirm = false },
        onImport = { doBackupImport(it) }
    )
}

// ==================== 记物导入 ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportItemsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            busy = false
            handlePickedBackup(text, CsvUtil.BackupKind.ITEMS,
                { pendingText = it }, { resultText = it })
        }
    }

    fun doImport(replace: Boolean) {
        val text = pendingText ?: return
        scope.launch {
            busy = true; pendingText = null
            val r = runCatching { vm.importCsv(text, replace, ImportScope.ITEMS) }.getOrNull()
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认备份文件完整"
            } else {
                val mode = if (replace) "覆盖" else "追加"
                "✅ ${mode}导入完成：物品分类 ${r.itemCategories} 个，物品 ${r.items} 件"
            }
            Toast.makeText(context, resultText, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("记物导入") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "记物仅支持导回本 App 的记物备份文件（可含物品主图与额外费用），请选择「记物导出」生成的文件。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            BackupCard(
                icon = Icons.Filled.Download,
                title = "选择记物备份文件",
                desc = "从记物备份恢复，可选择追加或覆盖",
                enabled = !busy,
                onClick = { importLauncher.launch("*/*") }
            )
            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    ImportModeDialogs(
        pendingText = pendingText,
        scopeLabel = "记物",
        showReplaceConfirm = showReplaceConfirm,
        onPendingClear = { pendingText = null },
        onShowReplace = { showReplaceConfirm = true },
        onDismissReplace = { showReplaceConfirm = false },
        onImport = { doImport(it) }
    )
}

// ==================== 记物导出 ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportItemsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    val includeImages by vm.includeAttachmentsInBackup.collectAsState()
    val fileName = "ledger-items-backup-${exportStamp()}.csv"

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val ok = runCatching {
                val csv = vm.exportItemsCsv(includeImages)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ 记物备份已导出到所选位置" else "❌ 导出失败，请重试"
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("记物导出") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "导出本 App 专用记物备份（含物品分类、物品与额外费用），仅能导回本 App；如需云端备份请用「数据备份 → 云同步」。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AttachmentSwitchCard(
                checked = includeImages,
                onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                title = "备份包含物品主图"
            )
            BackupCard(
                icon = Icons.Filled.UploadFile,
                title = "导出记物备份",
                desc = "把所有物品、物品分类和额外费用保存到一个 CSV 文件",
                enabled = !busy,
                onClick = { exportLauncher.launch(fileName) }
            )
            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// ==================== 导入账单管理 ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportManageScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val batches by vm.importBatches.collectAsState()
    var pendingDelete by remember { mutableStateOf<ImportBatchInfo?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("导入账单管理") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("按批次查看并删除已导入账单，手工与识图账单不受影响。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            WhiteCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (batches.isEmpty()) {
                        Text("暂无导入批次。导入账单后可在此按批次删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(8.dp))
                    } else {
                        val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
                        batches.forEach { info ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${info.batch.platform} · ${info.batch.fileName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1
                                    )
                                    Text(
                                        "${fmt.format(Date(info.batch.createdAt))}  ${info.count} 笔  " +
                                                "支 ${money(info.expense)}  收 ${money(info.income)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline,
                                        maxLines = 1
                                    )
                                }
                                IconButton(onClick = { pendingDelete = info }) {
                                    Icon(Icons.Filled.DeleteOutline, "删除该批次")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(0.12f))
                        }
                        TextButton(onClick = { pendingClear = true }) {
                            Text("清空全部导入账单", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            resultText?.let {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "提示：删除导入批次会连带删除附件图片，分类保留。旧版本已导入的账单没有批次标记，需重新导入后才能在此管理。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    pendingDelete?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除导入批次？") },
            text = {
                Text("将删除「${info.batch.fileName}」导入的 ${info.count} 笔账单及其附件图片，手工账单不受影响。分类会保留。")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteImportBatch(info.batch)
                    pendingDelete = null
                    resultText = "✅ 已删除该批次的 ${info.count} 笔导入账单"
                    Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("清空全部导入账单？") },
            text = { Text("所有批次导入的账单及附件都会被删除，手工/识图账单保留。分类不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearImportBatches()
                    pendingClear = false
                    resultText = "✅ 已清空全部导入账单"
                    Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportPreviewDialog(
    preview: UniversalCsv.ParseResult,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    var showReplaceConfirm by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    val df = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入预览") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("识别来源：${preview.platform}", style = MaterialTheme.typography.titleSmall)
                // 解析总数 = 有效 + 有误 + 跳过，避免把"有效笔数"误当成"解析总数"导致对不上
                val totalParsed = preview.records.size + preview.errors + preview.skipped
                Text(
                    buildString {
                        append("解析：共 $totalParsed 笔")
                        if (preview.errors > 0) append("，其中 ${preview.errors} 条有误")
                        else append("，全部有效")
                        if (preview.skipped > 0) append("\n已跳过转账等 ${preview.skipped} 笔（不计入有效账单）\n如需同步账户余额，请到资产页补记转账或调整余额")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!preview.recognized) {
                    Text("⚠️ 未识别到标准表头，已按「日期,类型,金额,分类,备注」尝试解析，请核对结果。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text("前几笔示例：", style = MaterialTheme.typography.labelMedium)
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    preview.records.take(5).forEach { r ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${df.format(Date(r.timestamp))}  ${r.category}" +
                                        (if (r.subCategory.isNotBlank()) "/${r.subCategory}" else ""),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)
                            )
                            Text(
                                (if (r.type == 0) "-" else "+") + "¥%.2f".format(Locale.CHINA, r.amount),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (r.type == 0) expenseAmountColor() else incomeAmountColor()
                            )
                        }
                    }
                }
                if (preview.errorDetails.isNotEmpty()) {
                    TextButton(onClick = { showErrors = !showErrors }) {
                        Text("${if (showErrors) "收起" else "查看"} ${preview.errorDetails.size} 条有误明细")
                    }
                    if (showErrors) {
                        Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                            preview.errorDetails.forEach { e ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Text("第 ${e.line} 行：${e.reason}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                    Text(e.raw, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline, maxLines = 2)
                                }
                            }
                        }
                    }
                }
                Text("追加：保留现有账单，仅新增。\n覆盖：清空当前所有账单后导入（分类保留）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(false) }) { Text("追加导入") } },
        dismissButton = {
            Row {
                TextButton(onClick = { showReplaceConfirm = true }) {
                    Text("覆盖", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
    if (showReplaceConfirm) {
        AlertDialog(
            onDismissRequest = { showReplaceConfirm = false },
            title = { Text("⚠️ 确认覆盖？") },
            text = { Text("当前所有账单会被清空，替换成导入的账单，此操作不可撤销（分类不会被删除）。") },
            confirmButton = {
                TextButton(onClick = { showReplaceConfirm = false; onConfirm(true) }) {
                    Text("确认覆盖", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showReplaceConfirm = false }) { Text("取消") } }
        )
    }
}
