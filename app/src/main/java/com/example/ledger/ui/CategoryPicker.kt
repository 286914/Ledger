package com.example.ledger.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ledger.data.Category

/**
 * 分类格子名称省略：超过 5 个字时，从第 5 个字起用一个省略号表示（保留前 4 字 + "…"）。
 * 按 Unicode 码点计数，避免 emoji 被从代理对中间截断。
 */
internal fun shortCategoryName(name: String): String {
    val cps = name.codePoints().toArray()
    return if (cps.size > 5) String(cps, 0, 4) + "…" else name
}

/**
 * 二级分类选择器：上方圆形图标为一级分类，下方横排 Chip 为该一级分类的二级分类。
 * 一级分类本身仍可直接选中（不强制选子分类），保证旧账单与手动记账兼容。
 * 记账页与 AI 识别草稿页共用。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPicker(
    cats: List<Category>,
    type: Int,
    selected: Long,
    onSelect: (Long) -> Unit
) {
    val parents = cats.filter { it.type == type && it.parentId == 0L }
    val selectedCat = cats.find { it.id == selected }
    val activeParentId = when {
        selectedCat == null -> parents.firstOrNull()?.id ?: 0L
        selectedCat.parentId != 0L -> selectedCat.parentId
        else -> selectedCat.id
    }
    val children = cats.filter { it.type == type && it.parentId == activeParentId }

    if (parents.isEmpty()) {
        Text("暂无分类，请到 设置 → 分类管理 添加",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline)
        return
    }

    // 一级分类：自动换行网格，一屏尽量显示更多分类，避免左右滑动找分类
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        parents.forEach { c ->
            Column(
                Modifier.width(64.dp).clickable { onSelect(c.id) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(44.dp)
                        .clip(CircleShape)
                ) {
                    CategoryGlyph(
                        name = c.name,
                        icon = c.icon,
                        size = 44.dp,
                        containerColor = if (selected == c.id || activeParentId == c.id)
                            parseColor(c.colorHex) else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected == c.id || activeParentId == c.id)
                            Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(shortCategoryName(c.name), style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    color = if (selected == c.id) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    if (children.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text("二级分类（可选）", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(4.dp))
        // 二级分类同样自动换行，一屏展示全部
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            children.forEach { c ->
                FilterChip(
                    selected = selected == c.id,
                    onClick = { onSelect(c.id) },
                    label = { Text("${c.icon} ${shortCategoryName(c.name)}") }
                )
            }
        }
    }
}

/**
 * 识别记账弹窗专用分类选择器：交互复用「手动记账」CategorySelectScreen 的逻辑——
 * 点有二级的一级分类只展开二级（不关闭），点二级或无二级的一级分类才选中并关闭。
 *
 * 显示：一级、二级分类各自放进白色圆弧卡片，每行 4 个；卡片最多显示 3 行高度，
 * 超出部分在卡片内部上下滚动，卡片以外不显示分类。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPickerCard(
    cats: List<Category>,
    type: Int,
    selected: Long,
    onPick: (Long) -> Unit,
    onAddCategory: (parentId: Long) -> Unit,
    modifier: Modifier = Modifier,
    // 点击"有二级的一级分类"时：展开其二级并把选中项同步到该一级（不关闭弹窗）。
    // 让勾选、高亮、二级列表始终指向同一个分类，避免"勾在餐饮却显示交通二级"。
    onExpandSelect: (Long) -> Unit = {}
) {
    val parents = cats.filter { it.type == type && it.parentId == 0L }
    val selectedCat = cats.find { it.id == selected }
    val initialParentId = when {
        selectedCat == null -> parents.firstOrNull()?.id ?: 0L
        selectedCat.parentId != 0L -> selectedCat.parentId
        else -> selectedCat.id
    }
    var expandedParent by remember(type, selected) { mutableLongStateOf(initialParentId) }
    val children = cats.filter { it.type == type && it.parentId == expandedParent }

    val green = Color(0xFF2E9E7B)
    val glyphBg = Color(0xFFF0F1F3)
    val glyphFg = Color(0xFF263238)
    val dot = Color(0xFF4CAF50)
    val perRow = 4
    // 单个分类格子高度（图标 + 名称 + 间距），三行即为卡片可视最大高度
    val tileHeight = 76.dp
    val maxCardHeight = tileHeight * 3

    if (parents.isEmpty()) {
        Text("暂无分类，请到 设置 → 分类管理 添加",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = modifier.padding(16.dp))
        return
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ===== 一级分类：白色圆弧卡片，每行 4 个，最多 3 行，超出在卡片内滚动 =====
        WhiteCard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxCardHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp)
            ) {
                // 一级分类 + 末尾「新增一级」格子一起分行，新增紧跟最后一个分类
                val parentCells: List<Category?> = parents + listOf<Category?>(null)
                parentCells.chunked(perRow).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { c ->
                            if (c == null) {
                                AddPickerTile(
                                    label = "新增一级", size = 42.dp,
                                    modifier = Modifier.weight(1f).height(tileHeight)
                                ) { onAddCategory(0L) }
                            } else {
                                val hasChildren = cats.any { it.parentId == c.id }
                                // 淡绿高亮 = 当前展开的组（expandedParent，唯一一个）；
                                // 勾选角标 = 真正选中的项（selected）。点一级时会把 selected 同步到展开项，
                                // 因此勾、高亮、二级列表始终指向同一个分类，不会出现两个淡绿或勾错行。
                                val isFocus = expandedParent == c.id
                                PickerTile(
                                    name = c.name, icon = c.icon,
                                    selected = isFocus, showCheck = selected == c.id,
                                    hasChildren = hasChildren,
                                    selectedColor = green, bg = glyphBg, fg = glyphFg, dot = dot,
                                    size = 42.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(tileHeight)
                                ) {
                                    if (hasChildren && expandedParent != c.id) {
                                        // 有二级且未展开：展开它，并把选中项同步到该一级（不关闭弹窗），
                                        // 让勾、高亮、二级列表三者一致。
                                        expandedParent = c.id
                                        onExpandSelect(c.id)
                                    } else {
                                        onPick(c.id)
                                    }
                                }
                            }
                        }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // ===== 二级分类：同样白色圆弧卡片，每行 4 个，最多 3 行，超出滚动 =====
        // 只要展开了一级分类就显示卡片（即使暂无二级），以便在该一级下新增二级分类
        if (expandedParent != 0L) {
            val parentName = cats.firstOrNull { it.id == expandedParent }?.name ?: ""
            Text("二级分类${if (parentName.isNotBlank()) " · $parentName" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(start = 4.dp))
            WhiteCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxCardHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp)
                ) {
                    // 二级分类 + 末尾「新增二级」格子一起分行，新增紧跟最后一个分类
                    val childCells: List<Category?> = children + listOf<Category?>(null)
                    childCells.chunked(perRow).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { c ->
                                if (c == null) {
                                    AddPickerTile(
                                        label = "新增二级", size = 38.dp,
                                        modifier = Modifier.weight(1f).height(tileHeight)
                                    ) { onAddCategory(expandedParent) }
                                } else {
                                    PickerTile(
                                        name = c.name, icon = c.icon,
                                        selected = selected == c.id, hasChildren = false,
                                        selectedColor = green, bg = glyphBg, fg = glyphFg, dot = dot,
                                        size = 38.dp,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(tileHeight)
                                    ) { onPick(c.id) }
                                }
                            }
                            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** 新增分类弹窗（识别页就地新增）：parentId=0 建一级，否则建该一级下的二级。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryQuickAddDialog(
    parentId: Long,
    parentName: String?,
    type: Int,
    defaultColor: String,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit
) {
    val colors = listOf(
        "#42A5F5", "#EF5350", "#66BB6A", "#FFA726", "#AB47BC", "#26A69A", "#8D6E63", "#EC407A"
    )
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(defaultColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parentId == 0L) "新增一级分类" else "新增二级分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (parentId != 0L && parentName != null) {
                    Text("上级：$parentName", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline)
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("分类名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = icon, onValueChange = { icon = it },
                    label = { Text("图标 emoji（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("颜色", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { hex ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(parseColor(hex))
                                .border(2.dp, if (color == hex) MaterialTheme.colorScheme.onSurface
                                    else Color.Transparent, CircleShape)
                                .clickable { color = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(Category(0, name.trim(), type, color, icon.trim(), parentId = parentId))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 新增格子：圆形加号 + 文案，与分类格子等宽等高。 */
@Composable
private fun AddPickerTile(
    label: String,
    size: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).background(Color(0xFFF0F1F3)),
            Alignment.Center
        ) {
            Icon(Icons.Filled.Add, null, Modifier.size((size.value * 0.5f).dp), tint = Color(0xFF8A9099))
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontSize = 11.sp,
            maxLines = 1,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

/** 分类格子：圆形图标 + 名称；有二级带小绿点，选中高亮并显示勾选角标。 */
@Composable
private fun PickerTile(
    name: String,
    icon: String?,
    selected: Boolean,
    hasChildren: Boolean,
    showCheck: Boolean = selected,
    selectedColor: Color,
    bg: Color,
    fg: Color,
    dot: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            CategoryGlyph(
                name = name,
                icon = icon,
                size = size,
                containerColor = if (selected) selectedColor.copy(alpha = 0.16f) else bg,
                contentColor = if (selected) selectedColor else fg
            )
            if (hasChildren) {
                Box(
                    Modifier.size(9.dp).clip(CircleShape).background(dot)
                        .align(Alignment.BottomEnd)
                )
            }
            if (showCheck) {
                Box(
                    Modifier.size(16.dp).clip(CircleShape).background(selectedColor)
                        .align(Alignment.TopEnd),
                    Alignment.Center
                ) {
                    Icon(Icons.Filled.Check, null, Modifier.size(10.dp), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            shortCategoryName(name),
            style = MaterialTheme.typography.labelMedium,
            fontSize = 11.sp,
            maxLines = 1,
            color = if (showCheck) selectedColor else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (showCheck) FontWeight.Bold else FontWeight.Normal
        )
    }
}
