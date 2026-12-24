package com.example.ledger.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.Category
import com.example.ledger.data.MerchantRule
import com.example.ledger.data.NoteMode

/**
 * 自动分类匹配规则管理：新增 / 编辑 / 删除「商户名 + 商品说明 → 固定分类与备注」规则。
 * 仅在设置中配置，识别记账时由 MerchantRuleStore.matchRule 自动套用。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MerchantRulesScreen(vm: AppViewModel, nav: NavHostController) {
    val cats by vm.categories.collectAsState()
    var rules by remember { mutableStateOf(vm.merchantRules.all()) }
    var editing by remember { mutableStateOf<MerchantRule?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    fun refresh() { rules = vm.merchantRules.all() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("自动分类匹配规则") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showAdd = true }) {
                        Icon(Icons.Filled.Add, "新增规则")
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Text(
                "规则仅在此处配置。识别到匹配的商户名（及商品说明）时自动套用分类并填写账单备注；精确匹配优先于包含匹配，双条件优先于单条件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(12.dp))
            if (rules.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有规则\n点右上角 + 添加，按商家与商品说明自动套用分类和备注",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = mainBottomSpace())
                ) {
                    items(rules, key = { it.id }) { rule ->
                        val cat = cats.firstOrNull { it.id == rule.catId }
                        val parentName = cat?.parentId?.takeIf { it != 0L }
                            ?.let { pid -> cats.firstOrNull { it.id == pid }?.name }
                        val catLabel = when {
                            cat == null -> "分类已删除"
                            parentName != null -> "$parentName · ${cat.name}"
                            else -> cat.name
                        }
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth().clickable { editing = rule }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (rule.goodsKeyword.isBlank()) rule.keyword
                                        else "${rule.keyword} + ${rule.goodsKeyword}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    val noteLabel = NoteMode.LABELS.getOrElse(rule.noteMode) { "保持商家名" }
                                    Text(
                                        "${if (rule.exact) "精确" else "包含"} · ${if (rule.type == 0) "支出" else "收入"} · $catLabel · 备注：$noteLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                IconButton(onClick = { editing = rule }) {
                                    Icon(Icons.Filled.Edit, "编辑", Modifier.size(18.dp))
                                }
                                IconButton(onClick = { vm.merchantRules.delete(rule.id); refresh() }) {
                                    Icon(Icons.Filled.Delete, "删除", Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd || editing != null) {
        MerchantRuleDialog(
            rule = editing,
            cats = cats,
            vm = vm,
            onDismiss = { showAdd = false; editing = null },
            onSave = { kw, goods, catId, type, exact, noteMode, noteText ->
                val current = editing
                if (current != null) {
                    vm.merchantRules.update(
                        current.copy(
                            keyword = kw, goodsKeyword = goods, catId = catId, type = type,
                            exact = exact, noteMode = noteMode, noteText = noteText
                        )
                    )
                } else {
                    vm.merchantRules.upsert(
                        kw, catId, type, exact, goodsKeyword = goods,
                        noteMode = noteMode, noteText = noteText
                    )
                }
                refresh()
                showAdd = false
                editing = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MerchantRuleDialog(
    rule: MerchantRule?,
    cats: List<Category>,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onSave: (keyword: String, goodsKeyword: String, catId: Long, type: Int, exact: Boolean,
        noteMode: Int, noteText: String) -> Unit
) {
    var kw by remember { mutableStateOf(rule?.keyword ?: "") }
    var goods by remember { mutableStateOf(rule?.goodsKeyword ?: "") }
    var type by remember { mutableIntStateOf(rule?.type ?: 0) }
    var catId by remember { mutableLongStateOf(rule?.catId ?: 0L) }
    var exact by remember { mutableStateOf(rule?.exact ?: true) }
    var noteMode by remember { mutableIntStateOf(rule?.noteMode ?: NoteMode.KEEP_MERCHANT) }
    var noteText by remember { mutableStateOf(rule?.noteText ?: "") }
    // 与文本识别记账「选择账单分类」完全共用同一套交互
    var showCategoryPicker by remember { mutableStateOf(false) }
    var pickerType by remember { mutableIntStateOf(type) }
    var quickAddParent by remember { mutableStateOf<Long?>(null) }
    var pendingCatName by remember { mutableStateOf<Pair<String, Int>?>(null) }

    val typeCats = cats.filter { it.type == type }
    fun catLabel(c: Category): String {
        val parent = if (c.parentId != 0L) cats.firstOrNull { it.id == c.parentId }?.name else null
        return if (parent != null) "$parent · ${c.name}" else c.name
    }

    // 切换收支类型后，原分类不属于该类型，重置为第一个可用分类
    LaunchedEffect(type) {
        if (typeCats.none { it.id == catId }) catId = typeCats.firstOrNull()?.id ?: 0L
    }
    // 就地新增分类后按名称自动选中
    LaunchedEffect(cats, pendingCatName) {
        pendingCatName?.let { (name, t) ->
            cats.firstOrNull { it.name == name && it.type == t }?.let { c ->
                type = c.type
                catId = c.id
                pendingCatName = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rule == null) "新增自动分类规则" else "编辑自动分类规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = kw,
                    onValueChange = { kw = it },
                    label = { Text("商家名 / 关键词") },
                    placeholder = { Text("如：上海米哈游影铁科技有限公司") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = goods,
                    onValueChange = { goods = it },
                    label = { Text("商品说明关键词（选填）") },
                    placeholder = { Text("如：30天水晶大礼包") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("类型", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    FilterChip(selected = type == 0, onClick = { type = 0 }, label = { Text("支出") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = type == 1, onClick = { type = 1 }, label = { Text("收入") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("匹配", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    FilterChip(selected = exact, onClick = { exact = true }, label = { Text("精确") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = !exact, onClick = { exact = false }, label = { Text("包含") })
                }
                Text("备注写法", style = MaterialTheme.typography.bodyMedium)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NoteMode.LABELS.forEachIndexed { index, label ->
                        FilterChip(
                            selected = noteMode == index,
                            onClick = { noteMode = index },
                            label = { Text(label) }
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
                if (noteMode == NoteMode.CUSTOM) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("自定义备注文本") },
                        placeholder = { Text("如：{goods} 或 游戏充值") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                // 固定分类：套用文本识别记账的「选择账单分类」弹窗
                InlineActionRow(
                    label = "账单分类",
                    value = typeCats.firstOrNull { it.id == catId }?.let { catLabel(it) } ?: "",
                    placeholder = "点击选择分类"
                ) {
                    pickerType = type
                    showCategoryPicker = true
                }
                Text(
                    "精确：商户名与关键词完全一致；包含：商户名中含有关键词。" +
                        "填了商品说明关键词时，须商家与商品说明同时命中才套用分类。" +
                        "自定义文本即最终写入的备注本身，不用再写「备注」二字；支持 {merchant}、{goods} 占位符，留空则退回商家名。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (kw.isNotBlank() && catId != 0L) {
                    onSave(kw.trim(), goods.trim(), catId, type, exact, noteMode, noteText)
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )

    // 选择账单分类弹窗：与文本识别记账（BillDraftEditor）完全一致的分类选择交互
    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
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
                            showCategoryPicker = false
                        },
                        onAddCategory = { pid -> quickAddParent = pid },
                        // 点有二级的一级分类：展开并把选中同步到该一级，弹窗保持打开
                        onExpandSelect = { id ->
                            type = pickerType
                            catId = id
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("关闭") } }
        )
    }

    // 就地新增分类：一级 parentId=0，二级 parentId=展开的一级 id；保存后自动选中新分类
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
}
