package com.example.ledger.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ledger.data.Category

/**
 * 二级分类选择器：上方圆形图标为一级分类，下方横排 Chip 为该一级分类的二级分类。
 * 一级分类本身仍可直接选中（不强制选子分类），保证旧账单与手动记账兼容。
 * 记账页与 AI 识别草稿页共用。
 */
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

    // 一级分类：横向滚动的圆形图标
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        parents.forEach { c ->
            Column(
                Modifier.clickable { onSelect(c.id) }.padding(8.dp),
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
                Text(c.name, style = MaterialTheme.typography.labelMedium,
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
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            children.forEach { c ->
                FilterChip(
                    selected = selected == c.id,
                    onClick = { onSelect(c.id) },
                    label = { Text("${c.icon} ${c.name}") },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}
