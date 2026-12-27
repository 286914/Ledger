package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ledger.data.joinTags
import com.example.ledger.data.parseTags

/** 账单标签展示与编辑入口（手动记账页共用） */
@Composable
fun TagEditRow(
    tags: String,
    history: Set<String>,
    onSave: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    val selected = tags.parseTags()

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text("标签", Modifier.width(64.dp).padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline)
        if (selected.isEmpty()) {
            Text("点击添加标签", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f).padding(top = 4.dp))
        } else {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                Modifier.weight(1f).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                selected.forEach { tag -> TagPill(tag, onRemove = null) }
            }
        }
    }

    if (showDialog) {
        TagPickerDialog(
            initial = tags,
            history = history,
            onConfirm = {
                onSave(it)
                showDialog = false
            },
            onDismiss = { showDialog = false }
        )
    }
}

/**
 * 标签淡蓝色椭圆胶囊：
 * - [compact] 用于账单列表行内（小号紧贴分类）；
 * - [large] 用于标签选择弹窗与标签管理页（大号易点选）；
 * - 默认用于详情页 / 手动记账页；
 * - [inlineStyle] 非空时用于与分类同行显示：复用分类文字样式与行高、去掉上下内边距，
 *   保证胶囊与分类文字严格等高，不额外撑高行高、不突出。
 */
@Composable
fun TagPill(
    text: String,
    onRemove: (() -> Unit)? = null,
    compact: Boolean = false,
    large: Boolean = false,
    inlineStyle: TextStyle? = null
) {
    val horizontalPadding = if (compact) 7.dp else if (large) 14.dp else 10.dp
    val verticalPadding = if (inlineStyle != null) 0.dp
                          else if (compact) 2.dp else if (large) 7.dp else 4.dp
    val textStyle = inlineStyle ?: if (compact) MaterialTheme.typography.labelSmall
                    else if (large) MaterialTheme.typography.bodyMedium
                    else MaterialTheme.typography.bodySmall
    val iconButtonSize = if (large) 22.dp else 18.dp
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(tagChipBackground())
            .padding(
                start = horizontalPadding,
                end = if (onRemove != null) 4.dp else horizontalPadding,
                top = verticalPadding,
                bottom = verticalPadding
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text, style = textStyle,
            color = tagChipContentColor(),
            fontWeight = if (inlineStyle != null) null else FontWeight.Medium,
            maxLines = 1)
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(iconButtonSize)) {
                Icon(Icons.Filled.Close, "移除标签",
                    modifier = Modifier.size(if (large) 15.dp else 12.dp),
                    tint = tagChipContentColor())
            }
        }
    }
}

/** 标签选择弹窗：支持输入多个标签（逗号/空格分隔）与点选历史标签 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagPickerDialog(
    initial: String,
    history: Set<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(initial.parseTags().toSet()) }
    var input by remember { mutableStateOf("") }
    val allSuggestions = remember(history, selected) { (history + selected).sorted() }

    fun commitInput() {
        val parts = input.split(Regex("[,\\s，]+")).map {
            it.trim().replace("#", "").replace("\n", "")
        }.filter { it.isNotEmpty() }
        if (parts.isNotEmpty()) selected = selected + parts
        input = ""
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("账单标签", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("可输入多个标签，用逗号或空格分隔；也可直接点选已有标签。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { v ->
                        if (v.contains(Regex("[,\\s，]"))) {
                            val parts = v.split(Regex("[,\\s，]+")).map {
                                it.trim().replace("#", "")
                            }.filter { it.isNotEmpty() }
                            if (parts.size > 1) {
                                selected = selected + parts.dropLast(1)
                                input = parts.last()
                            } else {
                                input = v
                            }
                        } else {
                            input = v.replace("#", "")
                        }
                    },
                    label = { Text("新标签") },
                    placeholder = { Text("如：报销、旅行、固定支出") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selected.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("已选", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        selected.sorted().forEach { tag ->
                            TagPill(tag, large = true, onRemove = { selected = selected - tag })
                        }
                    }
                }
                if (allSuggestions.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("已有标签", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(4.dp))
                    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            allSuggestions.forEach { tag ->
                                val on = tag in selected
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (on) tagChipBackground()
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable {
                                            selected = if (on) selected - tag else selected + tag
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(tag, style = MaterialTheme.typography.bodyMedium,
                                        color = if (on) tagChipContentColor()
                                        else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        commitInput()
                        onConfirm(joinTags(selected.toList()))
                    }) { Text("确定") }
                }
            }
        }
    }
}
