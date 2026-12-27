package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavHostController
import com.example.ledger.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 周期记账规则管理页：到期自动生成账单，可开关、立即生成、编辑与删除 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringRulesScreen(vm: AppViewModel, nav: NavHostController) {
    val rules by vm.recurringRules.collectAsState()
    val cats by vm.categories.collectAsState()
    val books by vm.books.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val catMap by vm.categoryMap.collectAsState()
    val tagHistory by vm.tagHistory.collectAsState()
    var editing by remember { mutableStateOf<RecurringRule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RecurringRule?>(null) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA) }
    val zone = remember { ZoneId.systemDefault() }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("周期记账") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        editing = null
                        showEditor = true
                    }) { Icon(Icons.Filled.Add, "新增周期规则") }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "按固定周期自动生成账单；打开 App 时会自动补齐已到期的规则，单条最多补 24 期。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            if (rules.isEmpty()) {
                WhiteCard {
                    Text(
                        "还没有周期记账规则\n点右上角「＋」添加，例如每月房租、固定订阅",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                rules.forEach { rule ->
                    val cat = catMap[rule.categoryId]
                    val nextDate = Instant.ofEpochMilli(rule.nextDate).atZone(zone).toLocalDate()
                    val tags = rule.tagList()
                    WhiteCard {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        (if (rule.type == 0) "-" else "+") + money(rule.amount),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (rule.type == 0) expenseAmountColor() else incomeAmountColor()
                                    )
                                    Text(
                                        listOfNotNull(
                                            cat?.name,
                                            accountShortLabel(accounts, rule.accountId).ifBlank { null },
                                            rule.note.ifBlank { null }
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { vm.setRecurringRuleEnabled(rule, it) }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${rule.periodLabel()} · 下次 ${dateFmt.format(nextDate)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    books.firstOrNull { it.id == rule.bookId }?.name ?: "日常账本",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            if (tags.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tags.forEach { TagPill(it) }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(0.12f))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TextButton(
                                    onClick = { vm.generateRecurringNow(rule) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("立即记一笔") }
                                TextButton(
                                    onClick = { editing = rule; showEditor = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Edit, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("编辑")
                                }
                                TextButton(onClick = { pendingDelete = rule }) {
                                    Icon(Icons.Filled.Delete, null, Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        RecurringRuleDialog(
            vm = vm,
            rule = editing,
            cats = cats,
            books = books,
            accounts = accounts,
            tagHistory = tagHistory,
            defaultBookId = vm.currentBookId.value,
            defaultAccountId = vm.effectiveDefaultAccountId(),
            onManageAccounts = { showEditor = false; editing = null; nav.navigate("assets") },
            onDismiss = { showEditor = false; editing = null },
            onSave = { saved ->
                vm.saveRecurringRule(saved)
                showEditor = false
                editing = null
            }
        )
    }

    pendingDelete?.let { rule ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除周期规则") },
            text = { Text("删除后不再自动生成账单，已生成的账单不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecurringRule(rule)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

/** 新增 / 编辑周期记账规则弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringRuleDialog(
    vm: AppViewModel,
    rule: RecurringRule?,
    cats: List<Category>,
    books: List<LedgerBook>,
    accounts: List<AccountEntity>,
    tagHistory: Set<String>,
    defaultBookId: Long,
    defaultAccountId: Long,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (RecurringRule) -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val dateFmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA) }
    var type by remember { mutableIntStateOf(rule?.type ?: 0) }
    var amount by remember { mutableStateOf(rule?.amount?.takeIf { it > 0 }?.let {
        if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()
    } ?: "") }
    var catId by remember { mutableLongStateOf(rule?.categoryId ?: 0L) }
    var note by remember { mutableStateOf(rule?.note ?: "") }
    var tags by remember { mutableStateOf(rule?.tags ?: "") }
    var bookId by remember { mutableLongStateOf(rule?.bookId ?: defaultBookId) }
    var accountId by remember { mutableLongStateOf(rule?.accountId ?: defaultAccountId) }
    var unit by remember { mutableIntStateOf(rule?.intervalUnit ?: RecurringUnit.MONTH) }
    var step by remember { mutableStateOf((rule?.intervalValue ?: 1).toString()) }
    var startDate by remember {
        mutableLongStateOf(
            rule?.startDate ?: LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }
    var nextDate by remember {
        mutableLongStateOf(
            rule?.nextDate ?: LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var showCatPicker by remember { mutableStateOf(false) }
    var pickerType by remember { mutableIntStateOf(type) }
    var bookExpanded by remember { mutableStateOf(false) }
    var quickAddParent by remember { mutableStateOf<Long?>(null) }
    var pendingCatName by remember { mutableStateOf<Pair<String, Int>?>(null) }

    LaunchedEffect(cats, pendingCatName) {
        pendingCatName?.let { (name, t) ->
            cats.firstOrNull { it.name == name && it.type == t }?.let { c ->
                type = c.type
                catId = c.id
                pendingCatName = null
            }
        }
    }
    LaunchedEffect(type, cats) {
        val valid = cats.filter { it.type == type }
        if (valid.none { it.id == catId }) {
            catId = valid.firstOrNull { it.parentId == 0L }?.id ?: valid.firstOrNull()?.id ?: 0L
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    if (rule == null) "新增周期记账" else "编辑周期记账",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    ExpenseIncomeSwitch(type = type, onChange = { type = it })
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { v ->
                            amount = v.filter { it.isDigit() || it == '.' }.let { s ->
                                s.split(".").let { parts ->
                                    if (parts.size > 2) parts[0] + "." + parts.drop(1).joinToString("")
                                    else s
                                }
                            }
                        },
                        label = { Text("金额") },
                        prefix = { Text("¥ ") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    InlineActionRow(
                        label = "账单分类",
                        value = cats.firstOrNull { it.id == catId }?.name ?: "点击选择分类",
                        placeholder = "点击选择分类"
                    ) { pickerType = type; showCatPicker = true }
                    AccountSelectorRow(
                        selectedId = accountId,
                        accounts = accounts,
                        onSelect = { accountId = it },
                        onManage = onManageAccounts
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（选填）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TagEditRow(tags, tagHistory, onSave = { tags = it })
                    Spacer(Modifier.height(6.dp))
                    Text("重复周期", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(RecurringUnit.DAY, RecurringUnit.WEEK, RecurringUnit.MONTH, RecurringUnit.YEAR)
                            .forEach { u ->
                                FilterChip(
                                    selected = unit == u,
                                    onClick = { unit = u },
                                    label = { Text("每${RecurringUnit.label(u)}") }
                                )
                            }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = step,
                        onValueChange = { step = it.filter { c -> c.isDigit() } },
                        label = { Text("间隔（${RecurringUnit.label(unit)}）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    InlineActionRow(
                        label = "下次生成日期",
                        value = dateFmt.format(Instant.ofEpochMilli(nextDate).atZone(zone).toLocalDate()),
                        placeholder = "选择日期"
                    ) { showDatePicker = true }
                    if (books.isNotEmpty()) {
                        ExposedDropdownMenuBox(
                            expanded = bookExpanded,
                            onExpandedChange = { bookExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = books.firstOrNull { it.id == bookId }?.name ?: "日常账本",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("账本") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(bookExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = bookExpanded,
                                onDismissRequest = { bookExpanded = false }
                            ) {
                                books.forEach { b ->
                                    DropdownMenuItem(
                                        text = { Text("${b.icon} ${b.name}") },
                                        onClick = { bookId = b.id; bookExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = (amount.toDoubleOrNull() ?: 0.0) > 0 && catId != 0L &&
                            (step.toIntOrNull() ?: 0) > 0,
                        onClick = {
                            val amt = amount.toDoubleOrNull() ?: 0.0
                            val n = (step.toIntOrNull() ?: 1).coerceAtLeast(1)
                            val now = System.currentTimeMillis()
                            onSave(
                                RecurringRule(
                                    id = rule?.id ?: 0L,
                                    amount = amt,
                                    type = type,
                                    categoryId = catId,
                                    note = note.trim(),
                                    tags = joinTags(tags.parseTags()),
                                    bookId = bookId,
                                    accountId = accountId,
                                    intervalUnit = unit,
                                    intervalValue = n,
                                    startDate = if (rule != null) startDate else minOf(startDate, nextDate),
                                    nextDate = nextDate,
                                    lastGeneratedAt = rule?.lastGeneratedAt ?: 0L,
                                    enabled = rule?.enabled ?: true,
                                    createdAt = rule?.createdAt ?: now
                                )
                            )
                        }
                    ) { Text("保存") }
                }
            }
        }
    }

    if (showCatPicker) {
        AlertDialog(
            onDismissRequest = { showCatPicker = false },
            title = { Text("选择账单分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ExpenseIncomeSwitch(type = pickerType, onChange = { pickerType = it })
                    Spacer(Modifier.height(10.dp))
                    CategoryPickerCard(
                        cats = cats,
                        type = pickerType,
                        selected = catId,
                        onPick = { id ->
                            type = pickerType
                            catId = id
                            showCatPicker = false
                        },
                        onAddCategory = { pid -> quickAddParent = pid },
                        onExpandSelect = { id ->
                            type = pickerType
                            catId = id
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showCatPicker = false }) { Text("关闭") } }
        )
    }

    quickAddParent?.let { pid ->
        CategoryQuickAddDialog(
            parentId = pid,
            parentName = cats.firstOrNull { it.id == pid }?.name,
            type = pickerType,
            defaultColor = cats.firstOrNull { it.id == pid }?.colorHex ?: "#42A5F5",
            onDismiss = { quickAddParent = null },
            onSave = { c ->
                vm.addCategory(c)
                pendingCatName = c.name to pickerType
                quickAddParent = null
            }
        )
    }

    if (showDatePicker) {
        val currentLocal = Instant.ofEpochMilli(nextDate).atZone(zone).toLocalDate()
        val utcMillis = currentLocal.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        ChineseDatePickerDialog(
            initialMillis = utcMillis,
            title = "选择下次生成日期",
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                val pickedLocal = Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate()
                val localStart = pickedLocal.atStartOfDay(zone).toInstant().toEpochMilli()
                nextDate = localStart
                if (rule == null) startDate = localStart
                showDatePicker = false
            }
        )
    }
}
