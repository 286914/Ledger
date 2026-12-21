package com.example.ledger.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.mcp.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpSettingsScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val prefs = remember { McpConfigStore(context) }
    var cfg by remember { mutableStateOf(prefs.load()) }
    val running by McpRuntime.running.collectAsState()

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 无论结果如何都尝试启动；被拒则通知不显示，但服务仍可运行 */ }

    fun startService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        McpForegroundService.start(context)
    }

    fun persist(next: McpConfig) {
        cfg = next
        prefs.save(next)
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("本地 MCP 服务") },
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
                "把记账本暴露为本地 MCP 服务，AI 客户端可据此直接记账、查账与统计。服务在本机前台常驻，数据不出设备。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            // 运行状态 + 开关（合并为一张卡）
            WhiteCard {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = MaterialTheme.shapes.small
                        ) { Box(Modifier.size(12.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (running) "服务运行中" else "服务未运行", style = MaterialTheme.typography.bodyMedium)
                            if (!running && McpRuntime.lastError.isNotBlank()) {
                                Text(McpRuntime.lastError, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Switch(
                            checked = cfg.enabled,
                            onCheckedChange = { checked ->
                                persist(cfg.copy(enabled = checked))
                                if (checked) startService()
                                else McpForegroundService.stop(context)
                            }
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outline.copy(0.1f))
                    Text("开启后以前台服务常驻并生成通知", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }

            // 端口与 Token
            WhiteCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("连接设置", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = cfg.port.toString(),
                        onValueChange = { v ->
                            val port = v.toIntOrNull() ?: return@OutlinedTextField
                            persist(cfg.copy(port = port.coerceIn(1024, 65535)))
                        },
                        label = { Text("监听端口（推荐 8765）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cfg.token,
                        onValueChange = { persist(cfg.copy(token = it)) },
                        label = { Text("访问 Token（可选，留空不校验）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "修改端口或 Token 后请关闭再打开开关使配置生效。建议设置 Token，避免局域网内他人误连。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            // 连接信息
            if (cfg.enabled) {
                val addr = "http://${localIpAddress()}:${cfg.port}/mcp"
                WhiteCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("连接地址（点击复制）", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            addr,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                copyText(context, addr)
                                Toast.makeText(context, "已复制地址", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Text(
                            "局域网直接用上面地址；电脑端可先 adb reverse tcp:${cfg.port} tcp:${cfg.port} 再用 http://127.0.0.1:${cfg.port}/mcp。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            if (cfg.token.isNotBlank()) "鉴权：Bearer ${cfg.token}" else "鉴权：无（未设置 Token）",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            // 可用工具说明
            WhiteCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("可用工具（MCP tools）", style = MaterialTheme.typography.bodyMedium)
                    ToolLine("add_record", "添加一笔收入/支出，可指定金额、分类、备注、日期")
                    ToolLine("list_records", "查询账单，可按天数和收支类型过滤")
                    ToolLine("query_bills", "账单查询别名，推荐语音助手使用")
                    ToolLine("delete_record", "按 ID 删除账单")
                    ToolLine("get_stats", "查看本月/今年/全部收支统计与分类汇总")
                    ToolLine("list_categories", "列出所有账单分类")
                    ToolLine("add_category", "新增账单分类")
                    ToolLine("export_csv", "导出全部数据为 CSV 文本")
                    ToolLine("add_item", "添加物品，可指定分类/价格/日期/有效期(保质期/保修/有效期至)")
                    ToolLine("list_items", "查询物品，可按分类或关键词过滤")
                    ToolLine("query_items", "物品查询别名，推荐语音助手使用")
                    ToolLine("delete_item", "按 ID 删除物品")
                    ToolLine("list_item_categories", "列出所有物品分类及物品数")
                    ToolLine("add_item_category", "新增物品分类")
                    ToolLine("delete_item_category", "按 ID 删除空的物品分类")
                }
            }

            // 客户端配置示例
            WhiteCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("WorkBuddy / Claude 配置示例", style = MaterialTheme.typography.bodyMedium)
                    val sample = buildString {
                        append("{\n")
                        append("  \"mcpServers\": {\n")
                        append("    \"ledger\": {\n")
                        append("      \"url\": \"http://127.0.0.1:${cfg.port}/mcp\"")
                        if (cfg.token.isNotBlank()) {
                            append(",\n      \"headers\": { \"Authorization\": \"Bearer ${cfg.token}\" }")
                        }
                        append("\n    }\n")
                        append("  }\n")
                        append("}")
                    }
                    Text(sample, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.clickable {
                            copyText(context, sample)
                            Toast.makeText(context, "已复制配置", Toast.LENGTH_SHORT).show()
                        })
                    Text("点击配置文本可复制。Streamable HTTP，单端点 /mcp。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            }

            Text(
                "提示：服务仅在本机监听，锁屏或杀进程可能导致服务停止；保持通知常驻可提升稳定性。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun ToolLine(name: String, desc: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(name, fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(118.dp))
        Text(desc, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("mcp", text))
}
