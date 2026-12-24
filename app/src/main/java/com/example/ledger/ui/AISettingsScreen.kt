package com.example.ledger.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.AiProvider
import com.example.ledger.data.VisionConfig
import com.example.ledger.data.VisionConfigStore
import com.example.ledger.data.TextVisionConfig
import com.example.ledger.data.TextVisionConfigStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AISettingsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scanCfg by vm.visionConfig.collectAsState()
    val textCfg by vm.textVisionConfig.collectAsState()
    val autoSaveAttachment by vm.autoSaveScanAttachment.collectAsState()

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("AI 识别设置") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "识图与文本识别可分别配置服务商和模型；自动分类规则仅在设置中配置，识别时自动套用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            // —— 识图附件开关 ——
            WhiteCard {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        Alignment.Center
                    ) {
                        Icon(Icons.Filled.Image, null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("识图自动保存原图到附件", style = MaterialTheme.typography.bodyMedium)
                        Text("关闭后识图账单不再写入图片附件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    Switch(
                        checked = autoSaveAttachment,
                        onCheckedChange = { vm.setAutoSaveScanAttachment(it) }
                    )
                }
            }

            // —— 自动分类匹配规则入口 ——
            NavCard(
                icon = Icons.Filled.AutoAwesome,
                title = "自动分类匹配规则",
                subtitle = "按商家 + 商品说明自动套用分类与备注",
                onClick = { nav.navigate("merchantRules") }
            )

            // —— 两个模型配置入口放在最下方 ——
            Text(
                "模型配置",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp)
            )
            NavCard(
                icon = Icons.Filled.Image,
                title = "识图模型配置",
                subtitle = "服务商 / 模型 / API Key · 当前：${scanCfg.model.ifBlank { "未配置" }}",
                onClick = { nav.navigate("visionModelConfig") }
            )
            NavCard(
                icon = Icons.Filled.TextFields,
                title = "文本识别模型配置",
                subtitle = "服务商 / 模型 / API Key · 当前：${textCfg.model.ifBlank { "未配置" }}",
                onClick = { nav.navigate("textModelConfig") }
            )
        }
    }
}

/** AI 设置里的可点击跳转卡片 */
@Composable
private fun NavCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    WhiteCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                Alignment.Center
            ) {
                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** 识图 / 文本识别的独立模型配置页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelConfigScreen(vm: AppViewModel, nav: NavHostController, mode: Int) {
    val context = LocalContext.current
    val customProviders by vm.customProviders.collectAsState()
    val scanCfg by vm.visionConfig.collectAsState()
    val textCfg by vm.textVisionConfig.collectAsState()
    val isScan = mode == 0

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text(if (isScan) "识图模型配置" else "文本识别模型配置") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (isScan) {
                ScanConfigCard(vm, scanCfg, customProviders, context)
            } else {
                TextConfigCard(vm, textCfg, customProviders, context)
            }
        }
    }
}

/** 识图（视觉模型）配置卡片 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanConfigCard(
    vm: AppViewModel,
    cfg: VisionConfig,
    custom: List<AiProvider>,
    context: Context
) {
    var baseUrl by remember { mutableStateOf(cfg.baseUrl) }
    var model by remember { mutableStateOf(cfg.model) }
    var apiKey by remember { mutableStateOf(cfg.apiKey) }

    ProviderConfigCard(
        title = "识图服务",
        hint = "识图用视觉模型，推荐智谱 GLM-4V-Flash：长期免费、国内直连。到 open.bigmodel.cn 注册后复制 API Key。",
        presets = VisionConfigStore.PRESETS,
        custom = custom,
        vm = vm,
        baseUrl = baseUrl, onBaseUrl = { baseUrl = it },
        model = model, onModel = { model = it },
        apiKey = apiKey, onApiKey = { apiKey = it },
        context = context,
        onSave = {
            vm.saveVisionConfig(VisionConfig(baseUrl.trim(), apiKey.trim(), model.trim()))
            Toast.makeText(context, "识图配置已保存", Toast.LENGTH_SHORT).show()
        }
    )
}

/** 文本识别配置卡片 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextConfigCard(
    vm: AppViewModel,
    cfg: TextVisionConfig,
    custom: List<AiProvider>,
    context: Context
) {
    var baseUrl by remember { mutableStateOf(cfg.baseUrl) }
    var model by remember { mutableStateOf(cfg.model) }
    var apiKey by remember { mutableStateOf(cfg.apiKey) }

    ProviderConfigCard(
        title = "文本识别服务",
        hint = "文本识别用纯文本模型更省（默认 glm-4-flash）。可与识图用同一家服务商。",
        presets = TextVisionConfigStore.PRESETS,
        custom = custom,
        vm = vm,
        baseUrl = baseUrl, onBaseUrl = { baseUrl = it },
        model = model, onModel = { model = it },
        apiKey = apiKey, onApiKey = { apiKey = it },
        context = context,
        onSave = {
            vm.saveTextVisionConfig(TextVisionConfig(baseUrl.trim(), apiKey.trim(), model.trim()))
            Toast.makeText(context, "文本识别配置已保存", Toast.LENGTH_SHORT).show()
        }
    )
}

/** 通用服务商配置卡片：折叠下拉选择预设 / 自定义服务商 + 地址/模型/Key */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderConfigCard(
    title: String,
    hint: String,
    presets: List<AiProvider>,
    custom: List<AiProvider>,
    vm: AppViewModel,
    baseUrl: String, onBaseUrl: (String) -> Unit,
    model: String, onModel: (String) -> Unit,
    apiKey: String, onApiKey: (String) -> Unit,
    context: Context,
    onSave: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }

    val allProviders = presets + custom
    val selectedName = allProviders.firstOrNull { it.baseUrl == baseUrl && it.model == model }?.name
        ?: "自定义 / 手动填写"

    WhiteCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)

            // 折叠下拉：点击展开服务商列表，选中后自动填入地址与模型
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = selectedName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("快捷选择服务商（点击展开）") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    presets.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(p.name) },
                            onClick = { onBaseUrl(p.baseUrl); onModel(p.model); expanded = false }
                        )
                    }
                    if (custom.isNotEmpty()) {
                        HorizontalDivider()
                        custom.forEachIndexed { idx, p ->
                            DropdownMenuItem(
                                text = { Text("自定义：${p.name}") },
                                onClick = { onBaseUrl(p.baseUrl); onModel(p.model); expanded = false },
                                trailingIcon = {
                                    IconButton(onClick = {
                                        val next = custom.toMutableList().also { it.removeAt(idx) }
                                        vm.saveCustomProviders(next)
                                    }) {
                                        Icon(Icons.Filled.Delete, "删除自定义服务商")
                                    }
                                }
                            )
                        }
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("添加自定义服务商") },
                        leadingIcon = { Icon(Icons.Filled.Add, null) },
                        onClick = { expanded = false; showAddDialog = true }
                    )
                }
            }

            OutlinedTextField(
                value = baseUrl, onValueChange = onBaseUrl,
                label = { Text("服务器地址（OpenAI 兼容 base url）") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = model, onValueChange = onModel,
                label = { Text("模型名") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = apiKey, onValueChange = onApiKey,
                label = { Text("API Key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("保存配置") }
        }
    }

    if (showAddDialog) {
        AddProviderDialog(
            defaultName = "我的服务商",
            defaultBaseUrl = baseUrl,
            defaultModel = model,
            onDismiss = { showAddDialog = false },
            onConfirm = { provider ->
                val next = custom.toMutableList().also { it.add(provider) }
                vm.saveCustomProviders(next)
                onBaseUrl(provider.baseUrl)
                onModel(provider.model)
                showAddDialog = false
                Toast.makeText(context, "已添加自定义服务商：${provider.name}", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddProviderDialog(
    defaultName: String,
    defaultBaseUrl: String,
    defaultModel: String,
    onDismiss: () -> Unit,
    onConfirm: (AiProvider) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var baseUrl by remember { mutableStateOf(defaultBaseUrl) }
    var model by remember { mutableStateOf(defaultModel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加自定义服务商") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it },
                    label = { Text("服务器地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = model, onValueChange = { model = it },
                    label = { Text("模型名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("填写 OpenAI 兼容的 base url（不含 /chat/completions）。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()) {
                    onConfirm(AiProvider(name.trim(), baseUrl.trim(), model.trim()))
                }
            }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
