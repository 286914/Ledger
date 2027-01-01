package com.example.ledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
 * 全屏分类选择页：
 * - 顶部：返回 / 支出·收入切换 / 编辑入口
 * - 一级分类网格（每行 5 个圆形图标）
 * - 点击有二级分类的一级分类：二级分类直接插入该行下方，后续一级分类顺延下移
 * - 点选任一分类即回传结果并关闭
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorySelectScreen(
    cats: List<Category>,
    type: Int,
    selectedId: Long,
    onPick: (Int, Long) -> Unit,
    onDismiss: () -> Unit,
    onEdit: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    var currentType by remember { mutableIntStateOf(type) }
    val parents = cats.filter { it.type == currentType && it.parentId == 0L }
    val initialParentId = remember(selectedId, cats) {
        val sel = cats.firstOrNull { it.id == selectedId }
        when {
            sel == null -> parents.firstOrNull()?.id ?: 0L
            sel.parentId != 0L -> sel.parentId
            else -> sel.id
        }
    }
    var expandedParent by remember { mutableLongStateOf(initialParentId) }
    val children = cats.filter { it.type == currentType && it.parentId == expandedParent }

    val glyphBg = Color(0xFFF0F1F3)
    val glyphFg = Color(0xFF263238)
    val dot = Color(0xFF4CAF50)
    val selectedGreen = Color(0xFF2E9E7B)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                title = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(Modifier.padding(3.dp)) {
                                listOf(0 to "支出", 1 to "收入").forEach { (t, label) ->
                                    val on = currentType == t
                                    Box(
                                        Modifier.clip(RoundedCornerShape(50))
                                            .background(if (on) selectedGreen else Color.Transparent)
                                            .clickable {
                                                currentType = t
                                                expandedParent = cats.firstOrNull { it.type == t && it.parentId == 0L }?.id ?: 0L
                                            }
                                            .padding(horizontal = 26.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(label,
                                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                },
                actions = {
                    TextButton(onClick = onEdit) { Text("编辑", color = MaterialTheme.colorScheme.primary) }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (parents.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) {
                    Text("暂无分类，点右上角「编辑」添加", color = MaterialTheme.colorScheme.outline)
                }
            }

            // 一级分类每行 5 个；展开的二级分类紧跟在其所属一级分类那一行下方
            for (row in parents.chunked(5)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    row.forEach { c ->
                        val hasChildren = cats.any { it.parentId == c.id }
                        val isSelected = selectedId == c.id || expandedParent == c.id
                        CategoryTile(
                            name = c.name,
                            icon = c.icon,
                            selected = isSelected,
                            hasChildren = hasChildren,
                            selectedColor = selectedGreen,
                            bg = glyphBg,
                            fg = glyphFg,
                            dot = dot,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (hasChildren && expandedParent != c.id) {
                                expandedParent = c.id
                            } else {
                                onPick(currentType, c.id)
                            }
                        }
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }

                if (children.isNotEmpty() && row.any { it.id == expandedParent }) {
                    Spacer(Modifier.height(2.dp))
                    for (childRow in children.chunked(5)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                            childRow.forEach { c ->
                                CategoryTile(
                                    name = c.name,
                                    icon = c.icon,
                                    selected = selectedId == c.id,
                                    hasChildren = false,
                                    selectedColor = selectedGreen,
                                    bg = glyphBg,
                                    fg = glyphFg,
                                    dot = dot,
                                    size = 36.dp,
                                    modifier = Modifier.weight(1f)
                                ) { onPick(currentType, c.id) }
                            }
                            repeat(5 - childRow.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            TextButton(onClick = onEdit, modifier = Modifier.align(Alignment.CenterHorizontally).padding(16.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新增分类")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 单个分类格子：圆形图标 + 名称，有二级的带小绿点，选中高亮 + 勾选角标。 */
@Composable
private fun CategoryTile(
    name: String,
    icon: String?,
    selected: Boolean,
    hasChildren: Boolean,
    selectedColor: Color,
    bg: Color,
    fg: Color,
    dot: Color,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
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
            if (selected) {
                Box(
                    Modifier.size(16.dp).clip(CircleShape).background(selectedColor)
                        .align(Alignment.TopEnd),
                    Alignment.Center
                ) {
                    Icon(Icons.Filled.Check, null, Modifier.size(10.dp), tint = Color.White)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            shortCategoryName(name),
            style = MaterialTheme.typography.labelMedium,
            fontSize = 11.sp,
            maxLines = 1,
            color = if (selected) selectedColor else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}
