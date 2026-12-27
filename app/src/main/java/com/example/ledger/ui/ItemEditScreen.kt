package com.example.ledger.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ItemStatus
import com.example.ledger.data.ValidityType
import com.example.ledger.data.ValidityUnit
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 物品录入 / 编辑页。id=0 为新增。
 * 风格：与物品详情页一致的行内编辑（浅灰底 + 白色圆角卡片 + 左标签右值，点击就地编辑）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemEditScreen(vm: AppViewModel, nav: NavHostController, id: Long, fromRecordId: Long = 0L) {
    val allItems by vm.allItems.collectAsState()
    val itemCats by vm.itemCategories.collectAsState()
    val books by vm.books.collectAsState()
    val allRecords by vm.allRecords.collectAsState()
    val existing = remember(id, allItems) { allItems.find { it.id == id } }
    // 从账单详情「记录物品」进入：用账单信息预填物品
    val sourceRecord = remember(fromRecordId, allRecords) {
        if (fromRecordId != 0L) allRecords.firstOrNull { it.id == fromRecordId } else null
    }

    var name by remember { mutableStateOf(existing?.name ?: sourceRecord?.note ?: "") }
    var selectedCat by remember { mutableLongStateOf(existing?.categoryId ?: 0L) }
    var imagePath by remember { mutableStateOf(existing?.imagePath ?: "") }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var price by remember { mutableStateOf(
        existing?.price?.takeIf { it > 0 }?.toString()
            ?: sourceRecord?.amount?.takeIf { it > 0 }?.toString() ?: ""
    ) }
    var purchaseDate by remember { mutableLongStateOf(existing?.purchaseDate ?: sourceRecord?.timestamp ?: 0L) }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var quantity by remember { mutableStateOf(existing?.quantity?.toString() ?: "1") }
    var status by remember { mutableIntStateOf(existing?.status ?: ItemStatus.IN_USE) }
    var note by remember { mutableStateOf(existing?.note ?: sourceRecord?.note ?: "") }
    var bookId by remember { mutableLongStateOf(existing?.bookId ?: sourceRecord?.bookId ?: vm.currentBookId.value) }
    // v7 新字段
    var extraCost by remember { mutableStateOf(existing?.extraCost?.takeIf { it > 0 }?.toString() ?: "") }
    var countInDailyCost by remember { mutableStateOf(existing?.countInDailyCost ?: false) }
    var remindEnabled by remember { mutableStateOf(existing?.remindEnabled ?: false) }
    var remindDaysBefore by remember { mutableIntStateOf(existing?.remindDaysBefore ?: -1) }
    // v9 有效期字段：旧数据已迁移到 validityType/validityAmount，旧 shelfLifeDays 作为兜底
    var validityType by remember { mutableIntStateOf(existing?.validityType ?: ValidityType.NONE) }
    var validityAmount by remember { mutableIntStateOf(
        existing?.validityAmount?.takeIf { it > 0 } ?: existing?.shelfLifeDays ?: 0
    ) }
    var validityUnit by remember { mutableIntStateOf(existing?.validityUnit ?: ValidityUnit.DAY) }
    var fixedExpiryDate by remember { mutableLongStateOf(existing?.fixedExpiryDate ?: 0L) }
    val soonDays by vm.expirySoonDays.collectAsState()

    var showDate by rememberSaveable { mutableStateOf(false) }
    var catPicker by remember { mutableStateOf(false) }
    var statusPicker by remember { mutableStateOf(false) }
    var bookPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }

    val parents = itemCats.filter { it.parentId == 0L }
    val childMap = itemCats.filter { it.parentId != 0L }.groupBy { it.parentId }

    LaunchedEffect(itemCats) {
        if (selectedCat == 0L || itemCats.none { it.id == selectedCat }) {
            selectedCat = parents.firstOrNull()?.id ?: 0L
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch { vm.saveItemImage(uri)?.let { imagePath = it } }
    }

    val cat = itemCats.firstOrNull { it.id == selectedCat }
    val catLabel = listOfNotNull(cat?.icon, cat?.name).joinToString(" ")
    val bookName = books.firstOrNull { it.id == bookId }?.name ?: "日常账本"
    val priceValue = price.toDoubleOrNull() ?: 0.0
    val extraValue = extraCost.toDoubleOrNull() ?: 0.0

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (id == 0L) "添加物品" else "编辑物品") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                if (id != 0L) IconButton(onClick = {
                    existing?.let { vm.deleteItem(it) }
                    nav.popBackStack()
                }) { Icon(Icons.Filled.Delete, "删除") }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)
                .clearFocusOnTap(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ===== 主图 + 名称 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (imagePath.isNotBlank() && File(imagePath).exists()) {
                        val bmp = remember(imagePath) {
                            com.example.ledger.data.ImageStorage.loadThumbnail(imagePath, 600)
                        }
                        if (bmp != null) {
                            Image(
                                bmp.asImageBitmap(), null,
                                Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        zoomBitmap = com.example.ledger.data.ImageStorage
                                            .loadThumbnail(imagePath, 1600)
                                    },
                                contentScale = ContentScale.Crop
                            )
                        }
                        TextButton(onClick = { imagePath = "" }) { Text("移除图片") }
                    } else {
                        Box(
                            Modifier.fillMaxWidth().height(110.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { pickImage.launch("image/*") },
                            Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.AddPhotoAlternate, null,
                                    Modifier.size(32.dp), tint = MaterialTheme.colorScheme.outline)
                                Text("添加主图（选填）", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    MultilineEditRow(
                        label = "物品名称",
                        value = name,
                        placeholder = "点击填写名称",
                        valueStyle = MaterialTheme.typography.titleMedium,
                        valueBold = true,
                        onSave = { name = it.trim() }
                    )
                }
            }

            // ===== 基本信息 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SectionTitle("基本信息")
                    InlineEditRow("购买价格",
                        value = if (priceValue > 0) price else "",
                        displayText = if (priceValue > 0) money(priceValue) else "",
                        placeholder = "点击添加", numeric = true, prefix = "¥",
                        onSave = { price = it })
                    InlineEditRow("数量",
                        value = if (quantity == "1") "" else quantity,
                        displayText = quantity,
                        placeholder = "1", numeric = true, intOnly = true,
                        onSave = { quantity = it })
                    InlineActionRow("购买日期",
                        value = if (purchaseDate > 0) dateFmt.format(Date(purchaseDate)) else "",
                        placeholder = "点击添加", onClick = { showDate = true })
                    InlineActionRow("物品分类", value = catLabel,
                        placeholder = "点击选择", onClick = { catPicker = true })
                }
            }

            // ===== 费用 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SectionTitle("费用")
                    InlineEditRow("额外费用",
                        value = if (extraValue > 0) extraCost else "",
                        displayText = if (extraValue > 0) money(extraValue) else "",
                        placeholder = "点击添加", numeric = true, prefix = "¥",
                        onSave = { extraCost = it })
                    InlineSwitchRow("计入日均成本",
                        subtitle = "按持有天数摊销购买价与额外费用",
                        checked = countInDailyCost,
                        onCheckedChange = { countInDailyCost = it })
                }
            }

            // ===== 有效期（保质期 / 保修期 / 有效期至） =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SectionTitle("有效期")
                    ValidityEditor(
                        type = validityType, amount = validityAmount, unit = validityUnit,
                        fixedDate = fixedExpiryDate, purchaseDate = purchaseDate, soonDays = soonDays,
                        onTypeChange = { validityType = it },
                        onAmountChange = { validityAmount = it },
                        onUnitChange = { validityUnit = it },
                        onFixedDateChange = { fixedExpiryDate = it }
                    )
                }
            }

            // ===== 到期提醒 =====
            WhiteCard {
                Column(Modifier.padding(16.dp)) {
                    SectionTitle("到期提醒")
                    Spacer(Modifier.height(4.dp))
                    InlineSwitchRow("开启到期提醒",
                        subtitle = "需先填写购买日期和有效期",
                        checked = remindEnabled,
                        onCheckedChange = { remindEnabled = it })
                    if (remindEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Text("提醒时间", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(-1, 1, 3, 7, 15, 30).forEach { d ->
                                FilterChip(
                                    selected = remindDaysBefore == d,
                                    onClick = { remindDaysBefore = d },
                                    label = { Text(if (d < 0) "到期当天" else "提前 $d 天") }
                                )
                            }
                        }
                    }
                }
            }

            // ===== 其他信息 =====
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SectionTitle("其他信息")
                    InlineEditRow("存放位置", value = location,
                        placeholder = "点击添加", onSave = { location = it.trim() })
                    InlineActionRow("物品状态", value = ItemStatus.label(status),
                        onClick = { statusPicker = true })
                    MultilineEditRow("备注说明", value = note,
                        placeholder = "请输入备注", onSave = { note = it.trim() })
                    InlineActionRow("所属账本", value = bookName,
                        onClick = { bookPicker = true })
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    if (name.isBlank()) return@Button
                    val item = ItemEntity(
                        id = id,
                        name = name.trim(),
                        categoryId = selectedCat,
                        imagePath = imagePath,
                        price = price.toDoubleOrNull() ?: 0.0,
                        purchaseDate = purchaseDate,
                        location = location.trim(),
                        quantity = quantity.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                        status = status,
                        note = note.trim(),
                        bookId = bookId,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                        // 保质期类型同步写 shelfLifeDays，兼容旧备份格式；保修/有效期至写 0
                        shelfLifeDays = if (validityType == ValidityType.SHELF_LIFE) validityAmount else 0,
                        extraCost = extraCost.toDoubleOrNull() ?: 0.0,
                        countInDailyCost = countInDailyCost,
                        remindEnabled = remindEnabled,
                        remindDaysBefore = remindDaysBefore,
                        recordId = if (fromRecordId != 0L) fromRecordId else (existing?.recordId ?: 0L),
                        validityType = validityType,
                        validityAmount = validityAmount,
                        validityUnit = validityUnit,
                        fixedExpiryDate = fixedExpiryDate
                    )
                    if (fromRecordId != 0L) {
                        vm.saveItemForRecord(item, fromRecordId) { nav.popBackStack() }
                    } else {
                        vm.saveItem(item) { nav.popBackStack() }
                    }
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("保存") }
        }
    }

    // 购买日期（中文日历，修正 Material3 中文星期缩写与 UTC 日期偏移问题）
    if (showDate) {
        DateWheelDialog(
            initialMillis = purchaseDate,
            title = "选择购买日期",
            onDismiss = { showDate = false },
            onConfirm = { picked ->
                purchaseDate = picked
                showDate = false
            }
        )
    }

    // 分类选择
    if (catPicker) {
        AlertDialog(
            onDismissRequest = { catPicker = false },
            title = { Text("选择物品分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    parents.forEach { p ->
                        Text(p.icon + " " + p.name, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(vertical = 6.dp).clickable {
                                selectedCat = p.id; catPicker = false
                            })
                        childMap[p.id].orEmpty().forEach { c ->
                            Text("    ${c.icon} ${c.name}", style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 4.dp).clickable {
                                    selectedCat = c.id; catPicker = false
                                })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { catPicker = false }) { Text("关闭") } }
        )
    }

    // 状态选择
    if (statusPicker) {
        AlertDialog(
            onDismissRequest = { statusPicker = false },
            title = { Text("物品状态") },
            text = {
                Column {
                    listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED).forEach { s ->
                        Row(Modifier.fillMaxWidth().height(48.dp).clickable {
                            status = s; statusPicker = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Text(ItemStatus.label(s), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { statusPicker = false }) { Text("关闭") } }
        )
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
                            Text("${b.icon} ${b.name} ${if (b.id == bookId) "✓" else ""}",
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bookPicker = false }) { Text("关闭") } }
        )
    }

    zoomBitmap?.let { FullScreenImageDialog(it, "物品图片", onDismiss = { zoomBitmap = null }) }
}

/** 分区标题：与物品详情页保持一致的加粗小标题。 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )
}
