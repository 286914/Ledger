package com.example.ledger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.UniversalCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/** 导入导出入口：账单 / 记物分区，二者格式互不混用 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportExportScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableIntStateOf(0) } // 0=账单 1=记物
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }
    // 当前待导入的类型，决定 dialog 文案与导入 scope
    var pendingKind by remember { mutableIntStateOf(1) }
    val includeImages by vm.includeAttachmentsInBackup.collectAsState()

    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
    val itemFileName = "ledger-items-backup-$stamp.csv"
    val billsFileName = "ledger-bills-backup-$stamp.csv"

    // ---- 记物专用备份导出/导入（可含主图）----
    val itemExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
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

    // ---- 账单专用备份导出/导入（本 App 格式，可含附件图片）----
    val billsBackupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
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

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pendingKind = kind
        scope.launch {
            busy = true; resultText = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            busy = false
            handlePickedText(text, { pendingText = it }, { resultText = it })
        }
    }

    fun doPendingImport(replace: Boolean) {
        val text = pendingText ?: return
        val importScope = if (pendingKind == 0) ImportScope.BILLS else ImportScope.ITEMS
        scope.launch {
            busy = true; pendingText = null
            val r = runCatching { vm.importCsv(text, replace, importScope) }.getOrNull()
            busy = false
            resultText = if (r == null) {
                "❌ 导入失败，请确认备份文件完整"
            } else if (pendingKind == 0) {
                val mode = if (replace) "覆盖" else "追加"
                buildString {
                    append("✅ ${mode}导入完成：分类 ${r.categories} 个，账单 ${r.records} 笔")
                    if (r.attachments > 0) append("，恢复附件 ${r.attachments} 张")
                }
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
                "账单、记物各有本 App 专用备份（可含图片），互不混用；账单另提供与其他记账 App 互导的通用格式。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = kind == 0,
                    onClick = { kind = 0; resultText = null },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Filled.Payments, null, Modifier.size(18.dp)) }
                ) { Text("账单") }
                SegmentedButton(
                    selected = kind == 1,
                    onClick = { kind = 1; resultText = null },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Filled.Inventory2, null, Modifier.size(18.dp)) }
                ) { Text("记物") }
            }

            if (kind == 0) {
                AttachmentSwitchCard(
                    checked = includeImages,
                    onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                    title = "备份包含附件图片"
                )
                WhiteCard {
                    Column {
                        ImportEntry(Icons.Filled.UploadFile, "导出账单备份", "本 App 专用 CSV 格式，可含附件图片") {
                            billsBackupExportLauncher.launch(billsFileName)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                        ImportEntry(Icons.Filled.Download, "导入账单备份", "从账单备份恢复，可追加或覆盖") {
                            backupImportLauncher.launch("*/*")
                        }
                    }
                }
                Text(
                    "以下为与其他记账 App 互导的通用格式（不含图片）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                WhiteCard {
                    Column {
                        ImportEntry(Icons.Filled.UploadFile, "导出账单（通用）", "钱迹 / Excel 通用格式，可导入其他 App") {
                            nav.navigate("exportBills")
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                        ImportEntry(Icons.Filled.Download, "导入账单（通用）", "识别钱迹、微信、支付宝等格式") {
                            nav.navigate("importBills")
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                        ImportEntry(Icons.Filled.DeleteSweep, "导入账单管理", "按批次查看并删除已导入账单") {
                            nav.navigate("importManage")
                        }
                    }
                }
            } else {
                AttachmentSwitchCard(
                    checked = includeImages,
                    onCheckedChange = { vm.setIncludeAttachmentsInBackup(it) },
                    title = "备份包含物品主图"
                )
                WhiteCard {
                    Column {
                        ImportEntry(Icons.Filled.UploadFile, "导出记物备份", "本 App 专用 CSV 格式，可含主图") {
                            itemExportLauncher.launch(itemFileName)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                        ImportEntry(Icons.Filled.Download, "导入记物备份", "从记物备份恢复，可追加或覆盖") {
                            backupImportLauncher.launch("*/*")
                        }
                    }
                }
                Text(
                    "记物没有跨 App 的通用交换格式，导出的是本 App 专用备份，仅能导回本 App；如需云备份请用「云同步」。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    ImportModeDialogs(
        pendingText = pendingText,
        scopeLabel = if (pendingKind == 0) "账单" else "记物",
        showReplaceConfirm = showReplaceConfirm,
        onPendingClear = { pendingText = null },
        onShowReplace = { showReplaceConfirm = true },
        onDismissReplace = { showReplaceConfirm = false },
        onImport = { doPendingImport(it) }
    )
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

// ==================== 导出账单 ====================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBillsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var exportFormat by remember { mutableStateOf(UniversalCsv.ExportFormat.QIANJI) }

    val exportName = remember(exportFormat) {
        val suffix = if (exportFormat == UniversalCsv.ExportFormat.EXCEL) "xlsx" else "csv"
        "账单-" + SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) + ".$suffix"
    }
    val exportMime = if (exportFormat == UniversalCsv.ExportFormat.EXCEL)
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "text/csv"

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(exportMime)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; resultText = null
            val format = exportFormat
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        if (format == UniversalCsv.ExportFormat.EXCEL) {
                            out.write(vm.exportUniversalExcel())
                        } else {
                            out.write(vm.exportUniversal(format).toByteArray(Charsets.UTF_8))
                        }
                    } ?: error("无法打开文件")
                }
            }.isSuccess
            busy = false
            resultText = if (ok) "✅ 已导出 ${format.label()}" else "❌ 导出失败，请重试"
            Toast.makeText(context, resultText, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("导出账单") },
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
            Text("导出全部账本账单，含分类与二级分类；不含附件图片。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            WhiteCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("导出格式", style = MaterialTheme.typography.titleSmall)
                    listOf(
                        UniversalCsv.ExportFormat.QIANJI to
                                "时间,分类,二级分类,类型,金额,账户… —— 可被钱迹、一木等大多数应用导入",
                        UniversalCsv.ExportFormat.SIMPLE to
                                "日期,类型,金额,分类,二级分类,备注 —— 最简洁，表格软件友好",
                        UniversalCsv.ExportFormat.EXCEL to
                                "Excel 表格（.xlsx）—— Excel / WPS 直接打开，也可导入支持 xlsx 的应用"
                    ).forEach { (fmt, desc) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { exportFormat = fmt }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = exportFormat == fmt, onClick = { exportFormat = fmt })
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(fmt.label(), style = MaterialTheme.typography.bodyMedium)
                                Text(desc, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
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
            Button(
                onClick = { exportLauncher.launch(exportName) }, enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.UploadFile, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("选择位置并导出")
            }
        }
    }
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
            title = { Text("导入账单") },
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
        }
    }

    pendingPreview?.let { preview ->
        ImportPreviewDialog(
            preview = preview,
            onDismiss = { pendingPreview = null },
            onConfirm = { replace -> doImport(preview, replace) }
        )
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

private fun UniversalCsv.ExportFormat.label() = when (this) {
    UniversalCsv.ExportFormat.QIANJI -> "钱迹通用格式"
    UniversalCsv.ExportFormat.SIMPLE -> "简洁通用格式"
    UniversalCsv.ExportFormat.EXCEL -> "Excel 表格"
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
