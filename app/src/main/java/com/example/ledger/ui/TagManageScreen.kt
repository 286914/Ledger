package com.example.ledger.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.parseTags
import com.example.ledger.data.tagList

/**
 * 标签管理页：查看所有已用/历史标签，支持新增、重命名与删除。
 * 重命名与删除会同步更新历史标签、所有账单与周期规则（不会删除账单本身）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagManageScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val tagHistory by vm.tagHistory.collectAsState()
    val records by vm.allRecords.collectAsState()
    val rules by vm.recurringRules.collectAsState()

    val usageCount = remember(records) {
        records.flatMap { it.tagList() }.groupingBy { it }.eachCount()
    }
    val allTags = remember(tagHistory, records, rules) {
        (tagHistory + records.flatMap { it.tagList() } + rules.flatMap { it.tagList() })
            .map { it.trim().replace("#", "") }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    var input by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("标签管理") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "管理账单标签；重命名或删除会同步更新所有账单与周期规则，不会删除账单本身。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // 新增标签
            WhiteCard {
                Column(Modifier.padding(14.dp)) {
                    Text("新增标签", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it.replace("#", "") },
                            label = { Text("标签名称") },
                            placeholder = { Text("如：报销、旅行（多个用逗号分隔）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val parts = input.parseTags()
                                if (parts.isEmpty()) {
                                    Toast.makeText(context, "请输入标签名称", Toast.LENGTH_SHORT).show()
                                } else {
                                    val added = parts.filterNot { it in allTags }
                                    vm.rememberTags(parts)
                                    input = ""
                                    Toast.makeText(
                                        context,
                                        if (added.isEmpty()) "标签已存在" else "已添加 ${added.size} 个标签",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier.height(56.dp)
                        ) { Text("添加") }
                    }
                }
            }

            // 标签列表
            Text(
                "全部标签（${allTags.size}）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
            if (allTags.isEmpty()) {
                WhiteCard {
                    Text(
                        "还没有标签\n在记账或账单详情里添加标签后，会集中显示在这里",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth().padding(32.dp)
                    )
                }
            } else {
                WhiteCard {
                    Column {
                        allTags.forEachIndexed { index, tag ->
                            if (index > 0) {
                                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TagPill(tag, large = true)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "${usageCount[tag] ?: 0} 笔账单",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    renaming = tag
                                    renameInput = tag
                                }) {
                                    Icon(Icons.Filled.Edit, "重命名标签")
                                }
                                IconButton(onClick = { pendingDelete = tag }) {
                                    Icon(Icons.Filled.Delete, "删除标签",
                                        tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 重命名弹窗
    renaming?.let { old ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("重命名标签") },
            text = {
                Column {
                    Text("将「$old」同步改为新名称，所有账单中的该标签都会更新。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it.replace("#", "") },
                        label = { Text("新名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val new = renameInput.trim().replace("#", "")
                    when {
                        new.isBlank() -> Toast.makeText(context, "请输入新名称", Toast.LENGTH_SHORT).show()
                        new == old -> renaming = null
                        new in allTags -> Toast.makeText(context, "标签「$new」已存在", Toast.LENGTH_SHORT).show()
                        else -> {
                            vm.renameTag(old, new) { count ->
                                Toast.makeText(
                                    context,
                                    "已重命名，同步更新 $count 笔账单",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            renaming = null
                        }
                    }
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } }
        )
    }

    // 删除确认弹窗
    pendingDelete?.let { tag ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除标签") },
            text = {
                Text("确定删除标签「$tag」吗？该标签会从所有账单与周期规则中移除，账单本身不受影响。")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTag(tag) { count ->
                        Toast.makeText(
                            context,
                            "已删除标签，并从 $count 笔账单中移除",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    pendingDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}
