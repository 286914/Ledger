package com.example.ledger.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ItemStatus
import com.example.ledger.data.RecordEntity
import com.example.ledger.data.ValidityType
import com.example.ledger.data.ValidityUnit
import com.example.ledger.data.dailyCost
import com.example.ledger.data.extraFeeTotal
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 物品详情页：行内直接编辑风格（浅灰底 + 白色圆角卡片 + 左标签右值）。
 * 点击任意字段就地编辑，无需跳转编辑页；关联账单可点击跳转到对应账单。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(vm: AppViewModel, nav: NavHostController, id: Long) {
    val allItems by vm.allItems.collectAsState()
    val itemCatMap by vm.itemCategoryMap.collectAsState()
    val allRecords by vm.allRecords.collectAsState()
    val categoryMap by vm.categoryMap.collectAsState()
    val books by vm.books.collectAsState()
    val cats by vm.itemCategories.collectAsState()
    val soonDays by vm.expirySoonDays.collectAsState()
    val feeMap by vm.itemExtraFeeMap.collectAsState()
    val fees = feeMap[id].orEmpty()
    val item = remember(id, allItems) { allItems.find { it.id == id } }
    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }
    val scope = rememberCoroutineScope()

    // 草稿：编辑先落到本地 draft，点右上角「确认」才一次性保存全部修改
    var draft by remember(id) { mutableStateOf(item) }
    LaunchedEffect(item) { if (draft == null && item != null) draft = item }

    // 日期弹窗状态用 rememberSaveable，避免横竖屏/进程重建后弹窗消失但状态丢失。
    var showDate by rememberSaveable { mutableStateOf(false) }
    var catPicker by remember { mutableStateOf(false) }
    var statusPicker by remember { mutableStateOf(false) }
    var linkPicker by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf(false) }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    // 确认保存：一次性落库草稿，并同步账单 <-> 物品双向关联
    fun confirmSave() {
        val d = draft ?: return
        val oldRid = item?.recordId ?: 0L
        val newRid = d.recordId
        vm.saveItem(d)
        if (newRid != 0L) {
            allRecords.firstOrNull { it.id == newRid }?.let { r ->
                if (r.itemId != d.id) vm.updateRecord(r.copy(itemId = d.id))
            }
        }
        if (oldRid != 0L && oldRid != newRid) {
            allRecords.firstOrNull { it.id == oldRid }?.let { r ->
                if (r.itemId == d.id) vm.updateRecord(r.copy(itemId = 0L))
            }
        }
        Toast.makeText(context, "已保存修改", Toast.LENGTH_SHORT).show()
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch { vm.saveItemImage(uri)?.let { p -> draft = draft?.copy(imagePath = p) } }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("物品详情") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                IconButton(onClick = { pendingDelete = true }) {
                    Icon(Icons.Filled.Delete, "删除")
                }
                IconButton(onClick = { confirmSave() }) {
                    Icon(Icons.Filled.Check, "确认保存", tint = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }) { pad ->
        val cur = draft ?: item
        if (cur == null) {
            Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) {
                Text("物品不存在或已删除", color = MaterialTheme.colorScheme.outline)
            }
            return@Scaffold
        }
        val cat = itemCatMap[cur.categoryId]
        val bookName = books.firstOrNull { it.id == cur.bookId }?.name ?: "日常账本"
        val linkedRecord = allRecords.firstOrNull { it.id == cur.recordId }
        val statusColor = when (cur.status) {
            ItemStatus.IDLE -> Color(0xFF9E9E9E)
            ItemStatus.DISPOSED -> Color(0xFFB71C1C)
            else -> Color(0xFF43A047) // 使用中：绿色胶囊（呼应参考图）
        }

        // 所有编辑先改本地草稿，不立即落库；点确认才统一保存
        fun update(transform: (ItemEntity) -> ItemEntity) {
            draft = draft?.let(transform)
        }

        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)
                .clearFocusOnTap(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ===== 卡片1：主图 + 名称 + 价格 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MultilineEditRow(
                        label = "物品名称",
                        value = cur.name,
                        placeholder = "点击填写名称",
                        valueStyle = MaterialTheme.typography.titleMedium,
                        valueBold = true,
                        leadingContent = {
                            if (cur.imagePath.isNotBlank() && File(cur.imagePath).exists()) {
                                val bmp = remember(cur.imagePath) {
                                    com.example.ledger.data.ImageStorage.loadThumbnail(cur.imagePath, 200)
                                }
                                if (bmp != null) {
                                    Image(bmp.asImageBitmap(), null,
                                        Modifier.size(46.dp).clip(RoundedCornerShape(8.dp))
                                            .padding(end = 8.dp)
                                            .clickable {
                                                zoomBitmap = com.example.ledger.data.ImageStorage
                                                    .loadThumbnail(cur.imagePath, 1600)
                                            },
                                        contentScale = ContentScale.Crop)
                                }
                            }
                        },
                        onSave = { v -> update { it.copy(name = v.trim()) } }
                    )
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    DetailEditableRow("购入价格",
                        value = if (cur.price > 0) cur.price.toString() else "",
                        displayText = if (cur.price > 0) money(cur.price) else "",
                        placeholder = "点击添加", numeric = true, prefix = "¥",
                        onSave = { v -> update { it.copy(price = v.toDoubleOrNull() ?: 0.0) } })
                    run {
                        val feeTotal = cur.extraFeeTotal(fees)
                        val feeText = if (feeTotal != 0.0)
                            "${signedMoney(feeTotal)}${if (fees.isNotEmpty()) " · ${fees.size} 笔" else ""}" else ""
                        DetailEditableRow("额外费用",
                            value = feeText, displayText = feeText,
                            placeholder = "点击添加",
                            onClickOverride = {
                                if (draft != item) confirmSave()
                                nav.navigate("itemExtraFees/$id")
                            })
                    }
                    DetailEditableRow(
                        "购买日期", if (cur.purchaseDate > 0) dateFmt.format(Date(cur.purchaseDate)) else "",
                        "点击添加", onClickOverride = { showDate = true }
                    )
                    DetailEditableRow(
                        "物品分类", listOfNotNull(cat?.icon, cat?.name).joinToString(" "),
                        "点击选择", onClickOverride = { catPicker = true }
                    )
                }
            }

            // ===== 卡片2：状态 / 位置 / 主图 / 数量 / 备注 / 账本 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { statusPicker = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("物品状态", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.weight(1f))
                        Surface(shape = RoundedCornerShape(8.dp), color = statusColor.copy(alpha = 0.16f)) {
                            Text(ItemStatus.label(cur.status),
                                style = MaterialTheme.typography.labelLarge,
                                color = statusColor, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                    }
                    DetailEditableRow("存放位置", cur.location, "点击添加",
                        onSave = { v -> update { it.copy(location = v.trim()) } })
                    DetailEditableRow("图片附件", if (cur.imagePath.isNotBlank()) "1 张" else "",
                        "点击添加", onClickOverride = { pickImage.launch("image/*") })
                    DetailEditableRow("数量", if (cur.quantity > 0) "${cur.quantity}" else "",
                        "点击添加", numeric = true, intOnly = true,
                        onSave = { v -> update { it.copy(quantity = v.toIntOrNull()?.coerceAtLeast(1) ?: 1) } })
                    MultilineEditRow("备注说明", cur.note,
                        placeholder = "请输入备注",
                        onSave = { v -> update { it.copy(note = v.trim()) } })
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("所属账本", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                        Text(bookName, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // ===== 卡片3：账单联动（单击跳转账单；点右侧编辑图标才进入关联编辑） =====
            WhiteCard {
                Column(Modifier.padding(16.dp)) {
                    Text("账单联动", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 首次点击：跳转到关联账单（未关联时退化为打开选择器）
                        Row(
                            Modifier.weight(1f).heightIn(min = 52.dp).clickable {
                                if (linkedRecord != null) nav.navigate("recordDetail/${linkedRecord.id}")
                                else linkPicker = true
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("关联账单", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.weight(1f))
                            if (linkedRecord != null) {
                                val catName = categoryMap[linkedRecord.categoryId]?.name ?: "账单"
                                Text("${if (linkedRecord.type == 0) "-" else "+"}${money(linkedRecord.amount)} · $catName",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Filled.ChevronRight, null, Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.outline)
                            } else {
                                Text("点击关联", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                        }
                        // 二次点击（编辑图标）：更换/解除关联账单
                        IconButton(onClick = { linkPicker = true }) {
                            Icon(Icons.Filled.Link, "编辑关联账单",
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text("点击整行跳转账单 · 点右侧图标更换关联",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            }

            // ===== 卡片4：成本与提醒 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("计入日均成本", style = MaterialTheme.typography.bodyMedium)
                            val daily = cur.dailyCost(fees)
                            Text(
                                if (cur.countInDailyCost && daily != null) "当前日均 ${money(daily)}/天"
                                else "按持有天数摊销购买价与计入的额外费用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Switch(checked = cur.countInDailyCost,
                            onCheckedChange = { v -> update { it.copy(countInDailyCost = v) } })
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text("有效期", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    ValidityEditor(
                        type = cur.validityType, amount = cur.validityAmount, unit = cur.validityUnit,
                        fixedDate = cur.fixedExpiryDate, purchaseDate = cur.purchaseDate, soonDays = soonDays,
                        onTypeChange = { v -> update {
                            it.copy(validityType = v,
                                shelfLifeDays = if (v == ValidityType.SHELF_LIFE) it.validityAmount else 0)
                        } },
                        onAmountChange = { v -> update {
                            it.copy(validityAmount = v,
                                shelfLifeDays = if (it.validityType == ValidityType.SHELF_LIFE) v else 0)
                        } },
                        onUnitChange = { v -> update { it.copy(validityUnit = v) } },
                        onFixedDateChange = { v -> update { it.copy(fixedExpiryDate = v) } }
                    )
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("到期提醒", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (!cur.remindEnabled) "未开启"
                                else if (cur.validityEndDate() <= 0) "需先填写有效期"
                                else if (cur.remindDaysBefore < 0) "到期当天提醒"
                                else "提前 ${cur.remindDaysBefore} 天提醒",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Switch(checked = cur.remindEnabled,
                            onCheckedChange = { v -> update { it.copy(remindEnabled = v) } })
                    }
                    if (cur.remindEnabled) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(-1, 1, 3, 7, 15, 30).forEach { d ->
                                FilterChip(
                                    selected = cur.remindDaysBefore == d,
                                    onClick = { update { it.copy(remindDaysBefore = d) } },
                                    label = { Text(if (d < 0) "到期当天" else "提前 ${d} 天") }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    // 购买日期选择（中文日历，修正中文星期缩写与 UTC 日期偏移问题）
    if (showDate && draft != null) {
        DateWheelDialog(
            initialMillis = draft!!.purchaseDate,
            title = "选择购买日期",
            onDismiss = { showDate = false },
            onConfirm = { picked ->
                draft = draft?.copy(purchaseDate = picked)
                showDate = false
            }
        )
    }

    // 分类选择
    if (catPicker && draft != null) {
        val parents = cats.filter { it.parentId == 0L }
        AlertDialog(
            onDismissRequest = { catPicker = false },
            title = { Text("选择物品分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    parents.forEach { p ->
                        Text(p.icon + " " + p.name, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(vertical = 6.dp).clickable {
                                draft = draft?.copy(categoryId = p.id); catPicker = false
                            })
                        cats.filter { it.parentId == p.id }.forEach { c ->
                            Text("    ${c.icon} ${c.name}", style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 4.dp).clickable {
                                    draft = draft?.copy(categoryId = c.id); catPicker = false
                                })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { catPicker = false }) { Text("关闭") } }
        )
    }

    // 状态选择
    if (statusPicker && draft != null) {
        AlertDialog(
            onDismissRequest = { statusPicker = false },
            title = { Text("物品状态") },
            text = {
                Column {
                    listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).forEach { s ->
                        Row(Modifier.fillMaxWidth().height(48.dp).clickable {
                            draft = draft?.copy(status = s); statusPicker = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Text(ItemStatus.label(s), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { statusPicker = false }) { Text("关闭") } }
        )
    }

    // 关联账单选择（只改草稿，确认时统一同步）
    if (linkPicker && draft != null) {
        AlertDialog(
            onDismissRequest = { linkPicker = false },
            title = { Text("关联账单") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("选择要关联到该物品的账单（最近 50 笔）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    // 解除关联
                    Row(Modifier.fillMaxWidth().height(52.dp).clickable {
                        draft = draft?.copy(recordId = 0L); linkPicker = false
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Text("无 · 解除关联", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider()
                    allRecords.take(50).forEach { r: RecordEntity ->
                        val catName = categoryMap[r.categoryId]?.name ?: "账单"
                        Row(Modifier.fillMaxWidth().height(52.dp).clickable {
                            draft = draft?.copy(recordId = r.id); linkPicker = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("$catName ${if (r.note.isNotBlank()) "· ${r.note}" else ""}",
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(dateFmt.format(Date(r.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                            Text("${if (r.type == 0) "-" else "+"}${money(r.amount)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (r.type == 0) expenseAmountColor() else incomeAmountColor())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linkPicker = false }) { Text("关闭") } }
        )
    }

    // 删除确认
    if (pendingDelete && item != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = false },
            title = { Text("删除物品") },
            text = { Text("确定删除「${item.name}」？关联账单不会被删除。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteItem(item) { nav.popBackStack() } }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = false }) { Text("取消") } }
        )
    }

    zoomBitmap?.let { FullScreenImageDialog(it, "物品图片", onDismiss = { zoomBitmap = null }) }
}

/**
 * 行内可编辑行：左标签、右值。点击值就地把 TextField 编辑；
 * onClickOverride 存在时改为自定义点击（日期/分类/选图等）。
 */
@Composable
private fun DetailEditableRow(
    label: String,
    value: String,
    placeholder: String = "点击添加",
    displayText: String = "",      // 已格式化的显示文本（如带 ¥ 千分位）；为空时用 value
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueBold: Boolean = false,
    numeric: Boolean = false,
    intOnly: Boolean = false,
    prefix: String = "",
    leadingImage: String = "",
    onClickOverride: (() -> Unit)? = null,
    onImageClick: (() -> Unit)? = null,
    onSave: ((String) -> Unit)? = null
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value) }
    var focusedOnce by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(editing) {
        if (editing) { draft = value; focusedOnce = false; focusRequester.requestFocus() }
    }
    fun finish() {
        if (editing) editing = false
    }

    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leadingImage.isNotBlank() && File(leadingImage).exists()) {
            val bmp = remember(leadingImage) {
                com.example.ledger.data.ImageStorage.loadThumbnail(leadingImage, 600)
            }
            if (bmp != null) {
                Image(bmp.asImageBitmap(), null,
                    Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).padding(end = 8.dp)
                        .then(if (onImageClick != null) Modifier.clickable { onImageClick() } else Modifier),
                    contentScale = ContentScale.Crop)
            }
        }
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f))

        if (editing) {
            CompactInlineTextField(
                value = draft,
                onValueChange = { new ->
                    val filtered = if (intOnly) new.filter { it.isDigit() }
                    else if (numeric) new.filter { it.isDigit() || it == '.' }
                    else new
                    draft = filtered
                    onSave?.invoke(filtered) // 填写即保存：每次输入即刻落库
                },
                textStyle = valueStyle,
                prefix = prefix,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    finish(); focusManager.clearFocus()
                }),
                focusRequester = focusRequester,
                onFocusChanged = { focused ->
                    if (focused) focusedOnce = true
                    else if (focusedOnce) finish()
                },
                modifier = Modifier.weight(1.2f)
            )
        } else {
            Row(
                Modifier.clickable {
                    if (onClickOverride != null) onClickOverride()
                    else if (onSave != null) { draft = value; editing = true }
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (value.isBlank()) placeholder
                    else if (displayText.isNotBlank()) displayText
                    else if (prefix.isNotBlank()) prefix + value
                    else value,
                    style = valueStyle,
                    fontWeight = if (valueBold) FontWeight.Bold else FontWeight.Normal,
                    color = if (value.isBlank()) MaterialTheme.colorScheme.outline
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.ChevronRight, null, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
}
