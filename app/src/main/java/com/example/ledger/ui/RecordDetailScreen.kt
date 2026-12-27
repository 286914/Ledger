package com.example.ledger.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import com.example.ledger.data.Attachment
import com.example.ledger.data.RecordSource
import com.example.ledger.data.joinTags
import com.example.ledger.data.parseTags
import com.example.ledger.data.tagList
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 账单详情页：账单列表点击后先进入本页；点底部「编辑」才进入编辑页。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RecordDetailScreen(vm: AppViewModel, nav: NavHostController, id: Long) {
    val cats by vm.categories.collectAsState()
    val allRecords by vm.allRecords.collectAsState()
    val books by vm.books.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val allItems by vm.allItems.collectAsState()
    // 缓存 flow 实例：attachmentsFor() 每次会 stateIn 新建 StateFlow，若直接内联调用，
    // 重组时 collectAsState 会重新订阅一个初始为空的 flow，导致附件图片先消失再出现（抽动）。
    val attachmentsFlow = remember(id) { vm.attachmentsFor(id) }
    val attachments by attachmentsFlow.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("record_detail_extras", Context.MODE_PRIVATE) }
    val rec = allRecords.firstOrNull { it.id == id }

    if (rec == null) {
        Scaffold(topBar = {
            TopAppBar(title = { Text("账单详情") }, navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            })
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { Text("账单不存在或已删除") }
        }
        return
    }

    val cat = cats.firstOrNull { it.id == rec.categoryId }
    val simpleCategoryLabels by vm.simpleCategoryLabels.collectAsState()
    val catLabel = billCategoryLabel(cat, cats.associateBy { it.id }, simpleCategoryLabels)
        ?: "未分类"

    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showRefund by remember { mutableStateOf(false) }
    var refundAmount by remember { mutableStateOf("") }
    var zoomBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    // 两个排除开关直接持久化在账单表，统计/预算/备份全链路一致
    val noExpense = rec.excludeFromStats
    val noBudget = rec.excludeFromBudget
    var showTagPicker by remember { mutableStateOf(false) }
    var showAccountPicker by remember { mutableStateOf(false) }
    val tagHistory by vm.tagHistory.collectAsState()
    val pickAttachment = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) scope.launch { vm.saveImageToAttachments(u)?.let { p -> vm.addDbAttachment(id, p) } }
    }

    val fullFmt = remember { SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.CHINA) }
    val dateFmt = remember { SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("账单详情") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "更多") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("删除账单") }, onClick = {
                            menu = false; confirmDelete = true
                        })
                    }
                }
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = { showRefund = true; refundAmount = rec.amount.toString() },
                    Modifier.weight(1f).height(48.dp)) { Text("退款") }
                Button(onClick = { nav.navigate("record/${rec.id}") },
                    Modifier.weight(1.4f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerGreen)) { Text("编辑") }
            }
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 金额卡
            WhiteCard {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CategoryGlyph(
                        name = cat?.name ?: "其他", icon = cat?.icon, size = 40.dp,
                        containerColor = Color(0xFFE8F2EE), contentColor = LedgerGreen
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(catLabel, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                    Text(
                        (if (rec.type == 0) "-" else "+") + money(rec.amount),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (rec.type == 0) expenseAmountColor() else incomeAmountColor()
                    )
                }
            }

            // 基础信息
            WhiteCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DetailRow("账单日期", fullFmt.format(Date(rec.timestamp)))
                    // 备注完整换行显示（不截断），label 固定宽度对齐其他行
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text("备注", Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline)
                        Text(
                            rec.note.ifBlank { "无" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (rec.note.isBlank()) MaterialTheme.colorScheme.outline
                                    else MaterialTheme.colorScheme.onSurface,
                            softWrap = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // 标签始终展示，点击可就地增删（与手动记账页共用同一套标签选择器）
                    val tags = rec.tagList()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { showTagPicker = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("标签", Modifier.width(96.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline)
                        if (tags.isEmpty()) {
                            Text("点击添加标签", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.weight(1f))
                        } else {
                            androidx.compose.foundation.layout.FlowRow(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                tags.forEach { TagPill(it) }
                            }
                        }
                    }
                    DetailRow("收支账户", accountLabel(accounts, rec.accountId)) {
                        showAccountPicker = true
                    }
                    DetailRow("附件", if (attachments.isEmpty()) "点击添加" else "${attachments.size} 张") {
                        pickAttachment.launch("image/*")
                    }
                    // 附件缩略图横向排列，点击放大
                    val validAttachments = attachments.filter { File(it.filePath).exists() }
                    if (validAttachments.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            validAttachments.forEach { a: Attachment ->
                                val bmp = remember(a.filePath) {
                                    runCatching { BitmapFactory.decodeFile(a.filePath) }.getOrNull()
                                }
                                if (bmp != null) {
                                    Image(bmp.asImageBitmap(), null,
                                        Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
                                            .clickable { zoomBitmap = bmp },
                                        contentScale = ContentScale.Crop)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(0.12f))
                    SwitchRow("不计入收支", noExpense) {
                        vm.setRecordExcludeFromStats(id, it)
                    }
                    SwitchRow("不计入预算", noBudget) {
                        vm.setRecordExcludeFromBudget(id, it)
                    }
                    Text(
                        "开启「不计入收支」后，该账单不参与首页收支、统计、日历、分类明细与预算；仍会正常计入收支账户余额。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }

            // 归属信息
            WhiteCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DetailRow("所属账本", books.firstOrNull { it.id == rec.bookId }?.name ?: "日常账本")
                    DetailRow("地点信息", prefs.getString("${id}_location", "").orEmpty().ifBlank { "无" })
                    DetailRow("记录时间", dateFmt.format(Date(rec.timestamp)))
                    DetailRow("记录方式", RecordSource.label(rec.source))
                }
            }

            // 物品关联：已关联则跳转物品详情，否则提供「记录物品」入口（带上账单信息预填）
            WhiteCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    val linkedItem = allItems.firstOrNull { it.id == rec.itemId }
                    if (linkedItem != null) {
                        InlineActionRow("关联物品", linkedItem.name) {
                            nav.navigate("itemDetail/${linkedItem.id}")
                        }
                    } else {
                        InlineActionRow("记录物品", "", placeholder = "为这笔账单记一件物品") {
                            nav.navigate("itemEdit/0?fromRecord=${rec.id}")
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除账单") },
            text = { Text("确定删除这笔账单？删除后无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecord(rec); confirmDelete = false; nav.popBackStack()
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }

    if (showRefund) {
        AlertDialog(
            onDismissRequest = { showRefund = false },
            title = { Text("退款") },
            text = {
                Column {
                    Text("将记一笔相反方向的账单，分类与原账单一致。")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(refundAmount, { refundAmount = it },
                        label = { Text("退款金额") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = (refundAmount.toDoubleOrNull() ?: 0.0) > 0, onClick = {
                    val v = refundAmount.toDoubleOrNull() ?: 0.0
                    if (v > 0) {
                        vm.addRecord(
                            if (rec.type == 0) 1 else 0, rec.categoryId, v,
                            "退款：${rec.note}", System.currentTimeMillis(),
                            bookId = rec.bookId, source = RecordSource.MANUAL, imageUri = null,
                            accountId = rec.accountId
                        )
                        showRefund = false; nav.popBackStack()
                    }
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showRefund = false }) { Text("取消") } }
        )
    }

    if (showTagPicker) {
        TagPickerDialog(
            initial = rec.tags,
            history = tagHistory,
            onConfirm = { raw ->
                val clean = joinTags(raw.parseTags())
                vm.rememberTags(clean.parseTags())
                vm.updateRecord(rec.copy(tags = clean))
                showTagPicker = false
            },
            onDismiss = { showTagPicker = false }
        )
    }

    if (showAccountPicker) {
        AccountPickerDialog(
            selectedId = rec.accountId,
            accounts = accounts,
            onSelect = { vm.updateRecord(rec.copy(accountId = it)); showAccountPicker = false },
            onManage = { showAccountPicker = false; nav.navigate("assets") },
            onDismiss = { showAccountPicker = false }
        )
    }

    zoomBitmap?.let { FullScreenImageDialog(it, "账单附件", onDismiss = { zoomBitmap = null }) }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor,
            modifier = Modifier.weight(1f), softWrap = true)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
