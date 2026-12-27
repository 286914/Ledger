package com.example.ledger.ui

import android.graphics.Bitmap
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanReceiptScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cats by vm.categories.collectAsState()
    val cfg by vm.visionConfig.collectAsState()
    val books by vm.books.collectAsState()
    val autoSaveAttachment by vm.autoSaveScanAttachment.collectAsState()

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var zoomBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val draft = rememberBillDraftState()

    fun decode(uri: Uri): Bitmap? =
        com.example.ledger.data.ImageStorage.decodeUri(context, uri)

    fun recognize(bitmap: Bitmap, sourceUri: Uri? = null, source: Int = com.example.ledger.data.RecordSource.SCAN) {
        preview = bitmap
        draft.hasResult = false
        draft.imageUri = sourceUri
        draft.source = source
        draft.bookId = vm.currentBookId.value
        hint = null
        scope.launch {
            busy = true
            val r = runCatching { vm.recognizeImage(bitmap) }
            busy = false
            r.onSuccess { bill ->
                // 自动分类匹配规则优先于 AI 建议分类，并按规则备注写法填充备注
                val rule = vm.merchantRules.matchRule(bill.merchant, bill.goodsDesc, bill.type, cats)
                draft.applyBill(bill, cats, rule)
                hint = if (bill.amount == null) "没识别到金额，请手动填写后保存"
                    else if (rule != null) "识别完成，已按自动分类匹配规则分类并填写备注，请核对"
                    else "识别完成，请核对信息"
            }.onFailure { e ->
                hint = "识别失败：${e.message}"
            }
        }
    }

    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { u -> decode(u)?.let { recognize(it, u) } ?: run { hint = "照片读取失败" } }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { u -> decode(u)?.let { bmp -> recognize(bmp, u) } ?: run { hint = "图片读取失败" } }
            ?: run { hint = null }
    }

    // 外部分享进来的图片：进入页面后自动识别一次，并标记为"分享识图"
    val externalUri by vm.externalImageUri.collectAsState()
    LaunchedEffect(externalUri) {
        externalUri?.let { uri ->
            decode(uri)?.let { bmp ->
                recognize(bmp, uri, com.example.ledger.data.RecordSource.SHARE)
            } ?: run { hint = "分享的图片读取失败" }
            vm.clearExternalImage()
        }
    }

    fun startCamera() {
        val dir = File(context.cacheDir, "images").apply {
            mkdirs()
            // 每次拍照前清掉上一张临时照片，避免同一会话多次拍照累积缓存
            runCatching { listFiles()?.forEach { runCatching { it.delete() } } }
        }
        val file = File(dir, "receipt-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        cameraUri = uri
        takePicture.launch(uri)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("识图记账") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                IconButton(onClick = { nav.navigate("visionModelConfig") }) {
                    Icon(Icons.Filled.Settings, "AI 识别设置")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (cfg.apiKey.isBlank()) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(
                        "尚未配置 AI 服务，请点右上角齿轮到「设置 → AI 识别设置」填写 API Key。",
                        Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            WhiteCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "拍下小票或支付截图，自动识别金额、商户和分类。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 自动保存原图到附件的开关，与 AI 识别设置页共用同一份状态
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("自动保存原图到附件", style = MaterialTheme.typography.bodyMedium)
                            Text("关闭后保存账单不会附带这张图片",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = autoSaveAttachment,
                            onCheckedChange = { vm.setAutoSaveScanAttachment(it) }
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { startCamera() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.PhotoCamera, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("拍照识别")
                        }
                        OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Image, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("从相册选")
                        }
                    }
                }
            }

            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(36.dp))
                }
            }

            preview?.let { bmp ->
                Surface(
                    Modifier.fillMaxWidth().height(200.dp)
                        .clickable { zoomBitmap = bmp },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.Crop)
                }
            }

            hint?.let {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) { Text(it, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
            }

            if (draft.hasResult) {
                BillDraftEditor(draft, cats, vm, context, books, nav = nav, onSaved = { nav.popBackStack() })
            }
        }
    }

    zoomBitmap?.let { FullScreenImageDialog(it, "正在识别的图片", onDismiss = { zoomBitmap = null }) }
}
