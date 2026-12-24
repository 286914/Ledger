package com.example.ledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextScanScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cats by vm.categories.collectAsState()
    val cfg by vm.textVisionConfig.collectAsState()
    val books by vm.books.collectAsState()

    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val draft = rememberBillDraftState()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("文本识别记账") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                IconButton(onClick = { nav.navigate("textModelConfig") }) {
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
                        "把支付通知、聊天记录或小票上的文字粘贴进来，自动识别金额、商户和分类。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; draft.hasResult = false },
                        label = { Text("账单描述") },
                        placeholder = { Text("例如：今天在永辉超市买菜花了 68.5 元\n或者：12月17日 星巴克 消费 ¥32") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                        maxLines = 8
                    )

                    Button(
                        onClick = {
                            draft.hasResult = false
                            hint = null
                            scope.launch {
                                busy = true
                                val r = runCatching { vm.recognizeText(text) }
                                busy = false
                                r.onSuccess { bill ->
                                    // 自动分类匹配规则优先于 AI 建议分类，并按规则备注写法填充备注
                                    val rule = vm.merchantRules.matchRule(bill.merchant, bill.goodsDesc, bill.type, cats)
                                    draft.applyBill(bill, cats, rule)
                                    draft.source = com.example.ledger.data.RecordSource.TEXT
                                    draft.bookId = vm.currentBookId.value
                                    hint = if (bill.amount == null) "没识别到金额，请手动填写后保存"
                                        else if (rule != null) "识别完成，已按自动分类匹配规则分类并填写备注，请核对"
                                        else "识别完成，请核对信息"
                                }.onFailure { e ->
                                    hint = "识别失败：${e.message}"
                                }
                            }
                        },
                        enabled = text.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else { Icon(Icons.Filled.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text("识别账单") }
                    }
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
}
