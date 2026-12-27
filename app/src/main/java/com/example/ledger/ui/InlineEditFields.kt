package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * 行内编辑通用组件：左标签、右值，点击值就地编辑。
 * 交互：点击值进入编辑态，不显示「勾」按钮；每输入一个字符即刻保存（填写即保存），失焦只退出编辑态。
 */

/** 点击任意空白处清除焦点，从而触发当前编辑框的失焦自动保存。 */
@Composable
fun Modifier.clearFocusOnTap(): Modifier {
    val focusManager = LocalFocusManager.current
    return this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null
    ) { focusManager.clearFocus() }
}

/** 可就地编辑的值行（文本/数字）。onSave 把新值交回调用方（编辑页只改本地状态）。 */
@Composable
fun InlineEditRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "点击添加",
    displayText: String = "",       // 已格式化显示文本（如带 ¥ 千分位）；为空时用 prefix+value
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueBold: Boolean = false,
    numeric: Boolean = false,
    intOnly: Boolean = false,
    prefix: String = "",
    onSave: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value) }
    var focusedOnce by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(editing) {
        if (editing) {
            draft = value
            focusedOnce = false
            focusRequester.requestFocus()
        }
    }

    fun finish() {
        if (editing) editing = false
    }

    Row(modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    onSave(filtered) // 填写即保存：每次输入即刻回传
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
                Modifier.clickable { editing = true },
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

/**
 * 备注专用行：左标签固定宽度竖排不压缩，右侧文字可换行、高度随内容自适应，
 * 显示态与编辑态都可点击继续编辑；填写即保存。
 * 用于账单编辑页，普通短字段仍用 InlineEditRow。
 */
@Composable
fun NoteEditRow(
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "点击添加备注",
    onSave: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value) }
    var focusedOnce by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(editing) {
        if (editing) {
            draft = value
            focusedOnce = false
            focusRequester.requestFocus()
        }
    }

    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp)
            .then(if (editing) Modifier else Modifier.clickable { editing = true }),
        verticalAlignment = Alignment.Top
    ) {
        // 标签固定宽度 64.dp（与 TagEditRow 一致），严禁用 weight——否则文字多时被挤成竖排
        Text(
            "备注", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.width(64.dp).padding(top = 4.dp)
        )
        if (editing) {
            BasicTextField(
                value = draft,
                onValueChange = { new -> draft = new; onSave(new) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 4.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused ->
                        if (focused.isFocused) focusedOnce = true
                        else if (focusedOnce) editing = false
                    },
                decorationBox = { inner ->
                    Column {
                        inner()
                        if (draft.isBlank()) {
                            Text(placeholder, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            )
        } else {
            Text(
                if (value.isBlank()) placeholder else value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (value.isBlank()) MaterialTheme.colorScheme.outline
                        else MaterialTheme.colorScheme.onSurface,
                softWrap = true,   // 全部文字换行显示，不截断
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 4.dp)
            )
        }
    }
}

/**
 * 通用多行自适应行内编辑：左标签固定宽度不被压缩，右侧值区可自动换行、高度随文字增减。
 * 显示态与编辑态都可点击继续编辑；填写即保存。
 * 用于物品名称 / 物品备注等可能很长的字段。
 * leadingContent 可放缩略图等前置内容（如物品详情名称行的图片）。
 */
@Composable
fun MultilineEditRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "点击添加",
    displayText: String = "",
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueBold: Boolean = false,
    labelWidth: androidx.compose.ui.unit.Dp = 72.dp,
    leadingContent: (@Composable () -> Unit)? = null,
    onSave: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value) }
    var focusedOnce by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(editing) {
        if (editing) {
            draft = value
            focusedOnce = false
            focusRequester.requestFocus()
        }
    }

    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (leadingContent != null) leadingContent()
        // 标签固定宽度，严禁用 weight——否则文字多时被挤成竖排
        Text(
            label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.width(labelWidth).padding(top = 4.dp)
        )
        if (editing) {
            BasicTextField(
                value = draft,
                onValueChange = { new -> draft = new; onSave(new) },
                textStyle = valueStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused ->
                        if (focused.isFocused) focusedOnce = true
                        else if (focusedOnce) editing = false
                    },
                decorationBox = { inner ->
                    Column {
                        inner()
                        if (draft.isBlank()) {
                            Text(placeholder, style = valueStyle,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            )
        } else {
            Text(
                if (value.isBlank()) placeholder
                else if (displayText.isNotBlank()) displayText
                else value,
                style = valueStyle,
                fontWeight = if (valueBold) FontWeight.Bold else FontWeight.Normal,
                color = if (value.isBlank()) MaterialTheme.colorScheme.outline
                        else MaterialTheme.colorScheme.onSurface,
                softWrap = true,   // 全部文字换行显示，不截断
                modifier = Modifier
                    .weight(1f)
                    .clickable { editing = true }
                    .padding(top = 4.dp)
            )
        }
    }
}

/**
 * 紧凑行内输入框：固定 38dp 高，避免 Material3 OutlinedTextField 默认 56dp 造成行高过大。
 * 用 BasicTextField 自绘边框，不会被裁剪成只有左右两条蓝线。
 */
@Composable
fun CompactInlineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    prefix: String = "",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester = FocusRequester(),
    onFocusChanged: (Boolean) -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier.focusRequester(focusRequester).onFocusChanged {
            focused = it.isFocused
            onFocusChanged(it.isFocused)
        },
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                    .border(
                        1.dp,
                        if (focused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (prefix.isNotBlank()) {
                    Text(prefix, style = textStyle, color = MaterialTheme.colorScheme.onSurface)
                }
                Box(Modifier.weight(1f), Alignment.CenterStart) { inner() }
            }
        }
    )
}

/** 点击选择行：左标签、右值 + 箭头（日期/分类/状态/账本等） */
@Composable
fun InlineActionRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "点击选择",
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f))
        Text(
            if (value.isBlank()) placeholder else value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (value.isBlank()) MaterialTheme.colorScheme.outline else valueColor,
            maxLines = 1
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Filled.ChevronRight, null, Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.outline)
    }
}

/** 开关行：左标题(可带副标题)、右 Switch */
@Composable
fun InlineSwitchRow(
    label: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
