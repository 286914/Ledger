package com.example.ledger.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ledger.data.Category
import com.example.ledger.data.ItemCategory
import com.example.ledger.data.LedgerBook
import com.example.ledger.data.MerchantRule
import com.example.ledger.data.MerchantRuleStore
import com.example.ledger.data.RecognizedBill
import com.example.ledger.data.RecordSource
import java.text.SimpleDateFormat
import java.util.*

/**
 * AI 识别结果的可编辑草稿状态，识图记账与文本识别共用。
 */
class BillDraftState {
    var hasResult by mutableStateOf(false)
    var type by mutableIntStateOf(0)          // 0=支出 1=收入
    var amount by mutableStateOf("")
    var merchant by mutableStateOf("")
    var goodsDesc by mutableStateOf("")   // 商品说明（识别自「商品说明」行，供规则双条件匹配）
    var note by mutableStateOf("")        // 最终写入账单的备注（命中规则时按 noteMode 自动填写）
    var tags by mutableStateOf("")        // 账单标签（逗号分隔）
    var accountId by mutableLongStateOf(0L) // 收支账户 id（0=未指定）
    var noteFromRule by mutableStateOf(false)
    var noteUserEdited by mutableStateOf(false)
    var catId by mutableLongStateOf(0L)
    var timestamp by mutableLongStateOf(System.currentTimeMillis())
    var bookId by mutableLongStateOf(com.example.ledger.data.DEFAULT_BOOK_ID)
    var source by mutableIntStateOf(RecordSource.MANUAL)
    var imageUri by mutableStateOf<Uri?>(null)   // 识图/分享的图片，保存时存为附件
    // 识图后可同时记物（与手动记账页一致）
    var alsoAddItem by mutableStateOf(false)
    var itemName by mutableStateOf("")
    var itemCatId by mutableLongStateOf(0L)

    /**
     * 把识别结果填入草稿，并自动匹配本地分类与备注。
     * 优先级：自动分类匹配规则（含备注写法）> AI 建议分类名 > 该类型第一个分类。
     */
    fun applyBill(b: RecognizedBill, cats: List<Category>, rule: MerchantRule? = null) {
        type = b.type
        amount = b.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""
        merchant = b.merchant
        goodsDesc = b.goodsDesc
        noteUserEdited = false
        timestamp = b.dateMillis ?: System.currentTimeMillis()
        if (rule != null) {
            catId = rule.catId
            note = MerchantRuleStore.formatNote(rule, merchant, goodsDesc)
            noteFromRule = true
        } else {
            val candidates = cats.filter { it.type == b.type }
            val matched = candidates.firstOrNull { it.name.equals(b.categoryName, ignoreCase = true) }
                ?: candidates.firstOrNull { b.categoryName.isNotBlank() && it.name.contains(b.categoryName) }
            catId = (matched ?: candidates.firstOrNull())?.id ?: 0L
            note = merchant.trim()
            noteFromRule = false
        }
        hasResult = true
    }

    /** 商家 / 商品说明 / 收支类型变动后重新跑规则，同步分类与备注（用户手改过备注则不覆盖） */
    fun reapplyRule(store: MerchantRuleStore, cats: List<Category>) {
        val rule = store.matchRule(merchant, goodsDesc, type, cats)
        if (rule != null) {
            catId = rule.catId
            if (!noteUserEdited) {
                note = MerchantRuleStore.formatNote(rule, merchant, goodsDesc)
                noteFromRule = true
            }
        } else {
            noteFromRule = false
            if (!noteUserEdited) note = merchant.trim()
        }
    }
}

@Composable
fun rememberBillDraftState(): BillDraftState = remember { BillDraftState() }

/**
 * 识别结果草稿编辑器：类型 / 金额 / 商户 / 分类 / 日期时间 / 保存到账本。
 * 识图记账与文本识别两页共用，保证交互一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillDraftEditor(
    draft: BillDraftState,
    cats: List<Category>,
    vm: AppViewModel,
    context: Context,
    books: List<LedgerBook> = emptyList(),
    nav: androidx.navigation.NavHostController? = null,
    onSaved: () -> Unit
) {
    var showDateTime by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    val accounts by vm.accounts.collectAsState()
    LaunchedEffect(Unit) {
        if (draft.accountId == 0L) draft.accountId = vm.effectiveDefaultAccountId()
    }
    var pickerType by remember { mutableIntStateOf(draft.type) }
    var quickAddParent by remember { mutableStateOf<Long?>(null) }
    // 新增分类后按名称自动选中（新 id 由数据库生成）
    var pendingCatName by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(cats, pendingCatName) {
        pendingCatName?.let { (name, t) ->
            cats.firstOrNull { it.name == name && it.type == t }?.let { c ->
                draft.type = c.type
                draft.catId = c.id
                pendingCatName = null
            }
        }
    }
    var bookExpanded by remember { mutableStateOf(false) }
    var itemCatExpanded by remember { mutableStateOf(false) }
    val autoSaveAttachment by vm.autoSaveScanAttachment.collectAsState()
    val tagHistory by vm.tagHistory.collectAsState()
    val itemCats by vm.itemCategories.collectAsState()
    // 没有配置自动分类匹配规则时，商品说明与账单备注两个规则相关输入框都不显示，
    // 商户即最终备注，保持草稿页简洁。
    val showRuleFields = remember { vm.merchantRules.all().isNotEmpty() }
    // 关闭开关后，识图/分享得到的图片不再写入附件
    val imageToSave = draft.imageUri.takeIf { autoSaveAttachment }

    LaunchedEffect(books) {
        if (books.isNotEmpty() && books.none { it.id == draft.bookId }) {
            draft.bookId = vm.currentBookId.value
        }
    }
    // 商家 / 商品说明 / 类型变动后自动重新匹配规则：即使识图没返回商品说明，
    // 手动补上「30天水晶大礼包」也会立即切到对应二级分类并改写备注
    LaunchedEffect(draft.hasResult, draft.merchant, draft.goodsDesc, draft.type) {
        if (draft.hasResult) draft.reapplyRule(vm.merchantRules, cats)
    }
    // 同时记物：默认物品名取商户名，默认分类取第一个物品分类
    LaunchedEffect(draft.merchant) {
        if (draft.itemName.isBlank()) draft.itemName = draft.merchant
    }
    LaunchedEffect(itemCats) {
        if (draft.itemCatId == 0L) draft.itemCatId = itemCats.firstOrNull()?.id ?: 0L
    }

    Text("核对并保存", style = MaterialTheme.typography.titleMedium)

    // 支出 / 收入：统一的白色圆弧卡片药丸切换
    ExpenseIncomeSwitch(type = draft.type, onChange = { draft.type = it })

    // 账单基本信息：金额 / 商户 / 分类统一放进白色圆弧卡片
    WhiteCard(Modifier.padding(horizontal = 0.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = draft.amount,
                onValueChange = { if (it.isEmpty() || it.matches(Regex("""\d{0,8}(\.\d{0,2})?"""))) draft.amount = it },
                label = { Text("金额") }, prefix = { Text("¥ ") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            // 无规则时商户即最终备注；有规则时商户仅用于规则匹配，最终备注见下方独立输入框
            OutlinedTextField(
                value = draft.merchant,
                onValueChange = { draft.merchant = it },
                label = { Text(if (showRuleFields) "商户" else "商户 / 备注") },
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.fillMaxWidth()
            )
            if (showRuleFields) {
                // 商品说明：识图时若识别到（如「30天水晶大礼包」）显示于此，也可手动补充，
                // 用于「商家 + 商品说明」双条件分类规则
                OutlinedTextField(
                    value = draft.goodsDesc,
                    onValueChange = { draft.goodsDesc = it },
                    label = { Text("商品说明（选填，用于分类规则）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                // 最终写入账单的备注：默认取商户名，命中规则时按规则备注写法自动填充，可手改
                OutlinedTextField(
                    value = draft.note,
                    onValueChange = { draft.note = it; draft.noteUserEdited = true; draft.noteFromRule = false },
                    label = { Text("账单备注") },
                    supportingText = if (draft.noteFromRule) {
                        { Text("已按自动分类匹配规则填写") }
                    } else null,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 账单分类：直接在当前页弹出 CategoryPicker 选择，避免跳转独立页导致
            // 识别草稿（remember 状态）被销毁、以及 SharedFlow/StateFlow 回传丢失的问题。
            // 同时兼容旧的独立页回传（例如从其他地方 navigate 进来时仍能收到）。
            val catPick by vm.catPick.collectAsState()
            LaunchedEffect(catPick) {
                catPick?.let { pick ->
                    draft.type = pick.type
                    draft.catId = pick.catId
                    vm.consumeCatPick()
                }
            }
            val chosenCat = cats.firstOrNull { it.id == draft.catId }
            InlineActionRow(
                label = "账单分类",
                value = chosenCat?.name ?: "点击选择分类",
                placeholder = "点击选择分类"
            ) { pickerType = draft.type; showCategoryPicker = true }

            TagEditRow(draft.tags, tagHistory, onSave = { draft.tags = it })
            AccountSelectorRow(draft.accountId, accounts, onSelect = { draft.accountId = it },
                onManage = nav?.let { { it.navigate("assets") } })

            LaunchedEffect(draft.type, cats) {
                val valid = cats.filter { it.type == draft.type }
                if (valid.none { it.id == draft.catId }) {
                    draft.catId = valid.firstOrNull { it.parentId == 0L }?.id
                        ?: valid.firstOrNull()?.id ?: 0L
                }
            }
        }
    }

    // 账本 / 日期时间：与「创建账单」页一致，放进白色圆弧卡片
    WhiteCard(Modifier.padding(horizontal = 0.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (books.isNotEmpty()) {
                val bookName = books.firstOrNull { it.id == draft.bookId }?.name ?: "日常账本"
                ExposedDropdownMenuBox(
                    expanded = bookExpanded,
                    onExpandedChange = { bookExpanded = it }
                ) {
                    OutlinedTextField(
                        value = bookName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("账本") },
                        leadingIcon = { Text(books.firstOrNull { it.id == draft.bookId }?.icon ?: "📒") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(bookExpanded)
                        },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = bookExpanded,
                        onDismissRequest = { bookExpanded = false }
                    ) {
                        books.forEach { b ->
                            DropdownMenuItem(
                                text = { Text("${b.icon} ${b.name}") },
                                onClick = { draft.bookId = b.id; bookExpanded = false }
                            )
                        }
                    }
                }
            }

            // 日期时间：与「创建账单」页一致，单一入口打开完整选择器（日历+滚轮）
            FilledTonalButton(onClick = { showDateTime = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CalendarMonth, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(draft.timestamp)))
            }
        }
    }

    // ---- 同时记物（识图后可选，与手动记账页一致） ----
    WhiteCard(Modifier.padding(horizontal = 0.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("同时记入物品", style = MaterialTheme.typography.bodyMedium)
                    Text("用本笔金额与日期创建一件物品，并双向关联",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
                Switch(checked = draft.alsoAddItem, onCheckedChange = { draft.alsoAddItem = it })
            }
            if (draft.alsoAddItem) {
                OutlinedTextField(
                    value = draft.itemName,
                    onValueChange = { draft.itemName = it },
                    label = { Text("物品名称") },
                    placeholder = { Text("默认取商户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // 物品分类下拉
                ExposedDropdownMenuBox(
                    expanded = itemCatExpanded,
                    onExpandedChange = { itemCatExpanded = it }
                ) {
                    val selectedName = itemCats.firstOrNull { it.id == draft.itemCatId }?.let { c ->
                        "${c.icon} ${c.name}"
                    } ?: "未选择分类"
                    OutlinedTextField(
                        value = selectedName, onValueChange = {}, readOnly = true,
                        label = { Text("物品分类") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(itemCatExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = itemCatExpanded,
                        onDismissRequest = { itemCatExpanded = false }
                    ) {
                        itemCats.forEach { c ->
                            DropdownMenuItem(
                                text = { Text("${c.icon} ${c.name}") },
                                onClick = { draft.itemCatId = c.id; itemCatExpanded = false }
                            )
                        }
                    }
                }
            }
        }
    }

    val amountValue = draft.amount.toDoubleOrNull() ?: 0.0
    Button(
        onClick = {
            if (amountValue <= 0 || draft.catId == 0L) return@Button
            val itemName = if (draft.alsoAddItem) draft.itemName.trim() else ""
            if (draft.alsoAddItem && itemName.isBlank()) {
                Toast.makeText(context, "请填写物品名称", Toast.LENGTH_SHORT).show()
                return@Button
            }
            val finalNote = draft.note.trim().ifBlank { draft.merchant.trim() }
            if (draft.alsoAddItem) {
                vm.addRecordWithItem(
                    type = draft.type, categoryId = draft.catId, amount = amountValue,
                    note = finalNote, timestamp = draft.timestamp,
                    bookId = draft.bookId, source = draft.source, imageUri = imageToSave,
                    itemName = itemName, itemCategoryId = draft.itemCatId, tags = draft.tags,
                    accountId = draft.accountId
                )
            } else {
                vm.addRecord(
                    type = draft.type, categoryId = draft.catId, amount = amountValue,
                    note = finalNote, timestamp = draft.timestamp,
                    bookId = draft.bookId, source = draft.source, imageUri = imageToSave,
                    tags = draft.tags, accountId = draft.accountId
                )
            }
            Toast.makeText(
                context,
                "已保存账单${if (itemName.isNotBlank()) "并记入物品「$itemName」" else ""}${if (imageToSave != null) "，图片已存入附件" else ""}",
                Toast.LENGTH_SHORT
            ).show()
            onSaved()
        },
        enabled = amountValue > 0 && draft.catId != 0L,
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text("保存到账本") }

    if (showDateTime) {
        BillDateTimePickerDialog(
            initialMillis = draft.timestamp,
            onDismiss = { showDateTime = false },
            onConfirm = { picked ->
                draft.timestamp = picked   // 选择器已包含日期 + 时间
                showDateTime = false
            }
        )
    }

    // 分类选择弹窗：与「创建账单」页共用同一个 CategoryPicker，选择即刻写回草稿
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
                        selected = draft.catId,
                        onPick = { id ->
                            draft.type = pickerType
                            draft.catId = id
                            showCategoryPicker = false
                        },
                        onAddCategory = { pid -> quickAddParent = pid },
                        // 点有二级的一级分类：展开并把选中同步到该一级，弹窗保持打开。
                        // 让勾/高亮/二级列表指向同一分类，避免"勾在餐饮却显示交通二级"。
                        onExpandSelect = { id ->
                            draft.type = pickerType
                            draft.catId = id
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
            defaultColor = cats.firstOrNull { it.id == pid }?.colorHex
                ?: "#42A5F5",
            onDismiss = { quickAddParent = null },
            onSave = { c ->
                vm.addCategory(c)
                // 新增后自动选中：新分类 id 由数据库生成，这里按名称匹配最新分类
                pendingCatName = c.name to pickerType
                quickAddParent = null
            }
        )
    }
}
