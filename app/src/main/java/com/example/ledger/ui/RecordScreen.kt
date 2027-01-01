package com.example.ledger.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import com.example.ledger.data.Attachment
import com.example.ledger.data.Category
import com.example.ledger.data.RecordSource
import com.example.ledger.data.joinTags
import com.example.ledger.data.parseTags
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 记账 / 编辑账单统一页：
 * 顶部支出·收入药丸 + 分类网格（二级就地展开）+ 账单信息卡 + 底部数字键盘。
 * 新增（record/0）与编辑（record/{id}）共用本页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(vm: AppViewModel, nav: NavHostController, id: Long) {
    val cats by vm.categories.collectAsState()
    val allRecords by vm.allRecords.collectAsState()
    val books by vm.books.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val scope = rememberCoroutineScope()
    val existing = remember(id, allRecords) { allRecords.find { it.id == id } }

    var type by remember { mutableIntStateOf(existing?.type ?: 0) }
    var amountText by remember {
        mutableStateOf(existing?.amount?.takeIf { it > 0 }?.let { fmtAmount(it) } ?: "")
    }
    var selectedCat by remember { mutableLongStateOf(existing?.categoryId ?: 0L) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: "") }
    val tagHistory by vm.tagHistory.collectAsState()
    var timestamp by remember { mutableLongStateOf(existing?.timestamp ?: System.currentTimeMillis()) }
    var bookId by remember { mutableLongStateOf(existing?.bookId ?: vm.currentBookId.value) }
    var accountId by remember { mutableLongStateOf(existing?.accountId ?: vm.effectiveDefaultAccountId()) }
    var source by remember { mutableIntStateOf(existing?.source ?: RecordSource.MANUAL) }
    var showDate by remember { mutableStateOf(false) }
    var bookPicker by remember { mutableStateOf(false) }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    // 就地新增分类：0=一级，其他=对应一级的 id；null=关闭
    var quickAddParent by remember { mutableStateOf<Long?>(null) }

    // 分类网格
    val parents = cats.filter { it.type == type && it.parentId == 0L }
    var expandedParent by remember {
        mutableLongStateOf(
            cats.firstOrNull { it.id == (existing?.categoryId ?: 0L) }?.let {
                if (it.parentId != 0L) it.parentId else it.id
            } ?: 0L
        )
    }
    LaunchedEffect(type, cats) {
        if (parents.none { it.id == expandedParent }) {
            expandedParent = parents.firstOrNull()?.id ?: 0L
        }
        val chosen = cats.firstOrNull { it.id == selectedCat }
        if (chosen == null || chosen.type != type) {
            selectedCat = parents.firstOrNull()?.id ?: 0L
        }
    }
    val children = cats.filter { it.type == type && it.parentId == expandedParent }
    val chosen = cats.firstOrNull { it.id == selectedCat }

    // 物品联动
    val itemCategories by vm.itemCategories.collectAsState()
    val itemCatMap by vm.itemCategoryMap.collectAsState()
    val allItems by vm.allItems.collectAsState()
    val linkedItem = allItems.firstOrNull { it.id == (existing?.itemId ?: 0L) }
    var alsoAddItem by remember { mutableStateOf(false) }
    var itemName by remember { mutableStateOf("") }
    var itemCatId by remember { mutableLongStateOf(0L) }
    var itemCatPicker by remember { mutableStateOf(false) }
    LaunchedEffect(itemCategories) {
        if (itemCatId == 0L || itemCategories.none { it.id == itemCatId }) {
            itemCatId = itemCategories.firstOrNull { it.parentId == 0L }?.id
                ?: itemCategories.firstOrNull()?.id ?: 0L
        }
    }

    // 附件：缓存 flow 实例，避免重组时重新订阅空 flow 导致缩略图闪动
    val attachmentsFlow = remember(id) { vm.attachmentsFor(id) }
    val attachments by attachmentsFlow.collectAsState()
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    val pickAttachment = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            if (id == 0L) pendingUri = u
            else scope.launch { vm.saveImageToAttachments(u)?.let { p -> vm.addDbAttachment(id, p) } }
        }
    }

    val dateFmt = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.CHINA) }

    fun currentAmount(): Double = amountText.toDoubleOrNull() ?: 0.0

    fun save(again: Boolean) {
        val value = currentAmount()
        if (value <= 0 || selectedCat == 0L) return
        if (id == 0L) {
            if (alsoAddItem && itemName.isNotBlank()) {
                vm.addRecordWithItem(
                    type, selectedCat, value, note.trim(), timestamp,
                    bookId = bookId, source = source, imageUri = pendingUri,
                    itemName = itemName.trim(), itemCategoryId = itemCatId, tags = tags,
                    accountId = accountId
                )
            } else {
                vm.addRecord(
                    type, selectedCat, value, note.trim(), timestamp,
                    bookId = bookId, source = source, imageUri = pendingUri, tags = tags,
                    accountId = accountId
                )
            }
        } else {
            vm.rememberTags(tags.parseTags())
            existing?.copy(
                type = type, categoryId = selectedCat, amount = value,
                note = note.trim(), timestamp = timestamp, bookId = bookId, source = source,
                tags = joinTags(tags.parseTags()), accountId = accountId
            )?.let { vm.updateRecord(it) }
        }
        if (again && id == 0L) {
            amountText = ""
            note = ""; tags = ""; pendingUri = null; itemName = ""; alsoAddItem = false
            timestamp = System.currentTimeMillis()
        } else {
            nav.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(Modifier.padding(3.dp)) {
                                listOf(0 to "支出", 1 to "收入").forEach { (t, label) ->
                                    val on = type == t
                                    Box(
                                        Modifier.width(76.dp).clip(RoundedCornerShape(50))
                                            .background(if (on) LedgerGreen else Color.Transparent)
                                            .clickable {
                                                type = t
                                                expandedParent = cats.firstOrNull { it.type == t && it.parentId == 0L }?.id ?: 0L
                                                selectedCat = expandedParent
                                            }
                                            .padding(vertical = 7.dp),
                                        Alignment.Center
                                    ) {
                                        Text(label, maxLines = 1, softWrap = false,
                                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { nav.navigate("categories") }) {
                        Text("编辑", color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick = { save(false) }) {
                        Text("完成", color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .clearFocusOnTap()
        ) {
            // 分类网格（每行 5 个；二级分类插在对应一级分类那一行下方）
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    if (parents.isEmpty()) {
                        Text("暂无分类，点右上角「编辑」添加",
                            Modifier.padding(20.dp), color = MaterialTheme.colorScheme.outline)
                    }
                    // 一级分类末尾追加一个「新增」入口，一起按每行 5 个排版
                    val parentTiles: List<Category?> = parents + listOf(null)
                    for (row in parentTiles.chunked(5)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                            row.forEach { c ->
                                if (c == null) {
                                    CategoryAddTile(Modifier.weight(1f)) { quickAddParent = 0L }
                                } else {
                                    val hasChildren = cats.any { it.parentId == c.id }
                                    val isOn = selectedCat == c.id || expandedParent == c.id
                                    EditorCategoryTile(
                                        name = c.name, icon = c.icon, selected = isOn,
                                        hasChildren = hasChildren, modifier = Modifier.weight(1f)
                                    ) {
                                        // 互斥：任何一级分类被点击时都清掉旧展开项，
                                        // 只有"有二级分类"的一级才重新展开并高亮；
                                        // 无二级分类的一级直接选中，二级分类随之收回。
                                        expandedParent = 0L
                                        if (hasChildren) expandedParent = c.id
                                        selectedCat = c.id
                                        type = c.type
                                    }
                                }
                            }
                            repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        if (expandedParent != 0L && children.isNotEmpty() && row.any { it?.id == expandedParent }) {
                            // 二级分类可换行：每行 5 个，末尾同样带「新增」
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFF4F5F7))
                            ) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    val childTiles: List<Category?> = children + listOf(null)
                                    for (childRow in childTiles.chunked(5)) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                                            childRow.forEach { c ->
                                                if (c == null) {
                                                    CategoryAddTile(Modifier.weight(1f)) {
                                                        quickAddParent = expandedParent
                                                    }
                                                } else {
                                                    EditorCategoryTile(
                                                        name = c.name, icon = c.icon,
                                                        selected = selectedCat == c.id,
                                                        hasChildren = false, modifier = Modifier.weight(1f)
                                                    ) { selectedCat = c.id; type = c.type }
                                                }
                                            }
                                            repeat(5 - childRow.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 资金划转引导：提现/还款/账户间划转不是收支，点到资产页用「转账」记录
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { nav.navigate("assets") },
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Info, null, Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "提现、还款、账户间划转请到「资产 → 转账」记录，避免重复计入收支",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 账单信息卡
            WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val sign = if (type == 0) "-" else "+"
                        val signColor = if (type == 0) expenseAmountColor() else incomeAmountColor()
                        // 符号只在显示层加前缀；value 保持纯数字，光标不会因 value 变化而跳位。
                        // OffsetMapping 把光标偏移 +1（跳过前缀符号），保证编辑定位正确。
                        val signTransform = VisualTransformation { text ->
                            // 空值时不加符号，避免与 decorationBox 的占位 -0.00 重叠
                            if (text.text.isEmpty()) {
                                TransformedText(AnnotatedString(""), OffsetMapping.Identity)
                            } else {
                                TransformedText(
                                    AnnotatedString(sign + text.text),
                                    object : OffsetMapping {
                                        override fun originalToTransformed(offset: Int): Int = offset + 1
                                        override fun transformedToOriginal(offset: Int): Int =
                                            (offset - 1).coerceAtLeast(0)
                                    }
                                )
                            }
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = amountText,
                            onValueChange = { v ->
                                val s = v.filter { it.isDigit() || it == '.' }
                                amountText = s.split(".").let { parts ->
                                    if (parts.size > 2) parts[0] + "." + parts.drop(1).joinToString("")
                                    else s
                                }
                            },
                            singleLine = true,
                            visualTransformation = signTransform,
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = signColor,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                androidx.compose.foundation.layout.Box(
                                    Modifier.fillMaxWidth(), Alignment.CenterEnd
                                ) {
                                    if (amountText.isEmpty()) {
                                        Text(sign + "0.00", style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.outline))
                                    }
                                    inner()
                                }
                            }
                        )
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outline.copy(0.12f))
                    NoteEditRow(note, placeholder = "点击添加备注",
                        onSave = { note = it })
                    TagEditRow(tags, tagHistory, onSave = { tags = it })
                    AccountSelectorRow(accountId, accounts, onSelect = { accountId = it },
                        onManage = { nav.navigate("assets") })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        InfoChip(Icons.Filled.CalendarMonth,
                            "${dateFmt.format(Date(timestamp))} ${timeFmt.format(Date(timestamp))}") {
                            showDate = true
                        }
                        InfoChip(Icons.Filled.Wallet,
                            books.firstOrNull { it.id == bookId }?.name ?: "日常账本") {
                            bookPicker = true
                        }
                        InfoChip(Icons.Filled.Attachment,
                            if (attachments.isEmpty() && pendingUri == null) "附件" else "附件·${attachments.size + if (pendingUri == null) 0 else 1}") {
                            pickAttachment.launch("image/*")
                        }
                    }
                }
            }

            // 附件预览（编辑已有账单）：缩略图横向排列，点击放大，右上角删除
            if (attachments.isNotEmpty() || pendingUri != null) {
                WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            attachments.forEach { a ->
                                val file = File(a.filePath)
                                if (file.exists()) {
                                    val bmp = remember(a.filePath) {
                                        runCatching { BitmapFactory.decodeFile(a.filePath) }.getOrNull()
                                    }
                                    if (bmp != null) {
                                        Box(Modifier.size(64.dp)) {
                                            Image(bmp.asImageBitmap(), null,
                                                Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                                                    .clickable { zoomBitmap = bmp },
                                                contentScale = ContentScale.Crop)
                                            IconButton(
                                                onClick = { scope.launch { vm.deleteAttachment(a) } },
                                                modifier = Modifier.align(Alignment.TopEnd).size(22.dp)
                                            ) {
                                                Icon(Icons.Filled.Delete, "删除附件",
                                                    Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (pendingUri != null) {
                            Text("将随账单保存 1 张图片", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }

            // 物品联动
            if (id != 0L && linkedItem != null) {
                WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        InlineActionRow("关联物品", linkedItem.name,
                            onClick = { nav.navigate("itemDetail/${linkedItem.id}") })
                    }
                }
            } else if (id == 0L) {
                WhiteCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        InlineSwitchRow("同时记入物品", checked = alsoAddItem,
                            onCheckedChange = {
                                alsoAddItem = it
                                if (it && itemName.isBlank()) itemName = note
                            })
                        if (alsoAddItem) {
                            InlineEditRow("物品名称", itemName, placeholder = "点击填写名称",
                                onSave = { itemName = it.trim() })
                            InlineActionRow("物品分类", itemCatMap[itemCatId]?.name ?: "点击选择") {
                                itemCatPicker = true
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    // 账本选择
    if (bookPicker) {
        AlertDialog(
            onDismissRequest = { bookPicker = false },
            title = { Text("所属账本") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    books.forEach { b ->
                        Row(Modifier.fillMaxWidth().height(48.dp).clickable {
                            bookId = b.id; bookPicker = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Text("${b.icon} ${b.name} ${if (b.id == bookId) "✓" else ""}")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bookPicker = false }) { Text("关闭") } }
        )
    }

    if (itemCatPicker) {
        AlertDialog(
            onDismissRequest = { itemCatPicker = false },
            title = { Text("选择物品分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    itemCategories.filter { it.parentId == 0L }.forEach { c ->
                        Text("${c.icon} ${c.name}", style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(vertical = 8.dp).clickable {
                                itemCatId = c.id; itemCatPicker = false
                            })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { itemCatPicker = false }) { Text("关闭") } }
        )
    }

    if (showDate) {
        BillDateTimePickerDialog(
            initialMillis = timestamp,
            onDismiss = { showDate = false },
            onConfirm = { picked ->
                timestamp = picked   // 新选择器已包含日期 + 时间
                showDate = false
            }
        )
    }

    quickAddParent?.let { pid ->
        QuickCategoryDialog(
            parentId = pid,
            parentName = cats.firstOrNull { it.id == pid }?.name,
            type = type,
            defaultColor = cats.firstOrNull { it.id == pid }?.colorHex
                ?: QUICK_CAT_COLORS.first(),
            onDismiss = { quickAddParent = null },
            onSave = { c ->
                vm.addCategory(c)
                if (pid == 0L) {
                    // 新建一级：自动展开并选中，便于立即记账
                    expandedParent = 0L
                } else {
                    // 新建二级：保持该一级展开，方便继续添加
                    expandedParent = pid
                }
                quickAddParent = null
            }
        )
    }

    zoomBitmap?.let { FullScreenImageDialog(it, "账单附件", onDismiss = { zoomBitmap = null }) }
}

private fun fmtAmount(v: Double): String =
    if (v == Math.floor(v)) v.toLong().toString()
    else String.format(Locale.CHINA, "%.2f", v).trimEnd('0').trimEnd('.')

val LedgerGreen = Color(0xFF5AA791)

private val QUICK_CAT_COLORS = listOf(
    "#42A5F5", "#EF5350", "#66BB6A", "#FFA726", "#AB47BC", "#26A69A", "#8D6E63", "#EC407A"
)

/** 分类网格里的「新增」格子，与分类格子等宽等高。 */
@Composable
private fun CategoryAddTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFF0F1F3)),
            Alignment.Center
        ) {
            Icon(Icons.Filled.Add, null, Modifier.size(20.dp), tint = Color(0xFF8A9099))
        }
        Spacer(Modifier.height(4.dp))
        Text("新增", style = MaterialTheme.typography.labelMedium,
            fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
    }
}

/** 就地新增分类弹窗：parentId=0 建一级，否则建该一级下的二级。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickCategoryDialog(
    parentId: Long,
    parentName: String?,
    type: Int,
    defaultColor: String,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(defaultColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parentId == 0L) "新增一级分类" else "新增二级分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (parentId != 0L && parentName != null) {
                    Text("上级：$parentName", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline)
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("分类名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = icon, onValueChange = { icon = it },
                    label = { Text("图标 emoji（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("颜色", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QUICK_CAT_COLORS.forEach { hex ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(parseColor(hex))
                                .border(2.dp, if (color == hex) MaterialTheme.colorScheme.onSurface
                                    else Color.Transparent, CircleShape)
                                .clickable { color = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(Category(0, name.trim(), type, color, icon.trim(), parentId = parentId))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 编辑页分类格子。 */
@Composable
private fun EditorCategoryTile(
    name: String,
    icon: String?,
    selected: Boolean,
    hasChildren: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            CategoryGlyph(
                name = name, icon = icon, size = 40.dp,
                containerColor = if (selected) LedgerGreen.copy(alpha = 0.18f)
                else Color(0xFFF0F1F3),
                contentColor = if (selected) LedgerGreen else Color(0xFF263238)
            )
            if (hasChildren) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF4CAF50))
                    .align(Alignment.BottomEnd))
            }
            if (selected) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(LedgerGreen)
                    .align(Alignment.TopEnd), Alignment.Center) {
                    Icon(Icons.Filled.Check, null, Modifier.size(10.dp), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(shortCategoryName(name), style = MaterialTheme.typography.labelMedium,
            fontSize = 11.sp, maxLines = 1,
            color = if (selected) LedgerGreen else MaterialTheme.colorScheme.onSurface)
    }
}

/** 信息卡里的小图标入口。 */
@Composable
private fun InfoChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(2.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

