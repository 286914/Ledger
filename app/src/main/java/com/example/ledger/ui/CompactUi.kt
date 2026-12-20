package com.example.ledger.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ledger.data.Category
import com.example.ledger.data.RecordEntity

/**
 * 明细 / 搜索 / 日历共用的紧凑账单行。
 * 相比 ListItem 去掉大内边距，单行高度约 52dp，适合放进白色圆角卡片分组。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactBillRow(
    rec: RecordEntity,
    cat: Category?,
    selected: Boolean = false,
    selectMode: Boolean = false,
    label: String? = null,
    onSelect: (Boolean) -> Unit = {},
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clickable = Modifier.combinedClickable(
        onClick = {
            if (selectMode) onSelect(!selected) else onClick()
        },
        onLongClick = onLongClick
    )
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(clickable)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = onSelect,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        // 多选/全选后仍保留分类图标，仅在其前面追加勾选框
        CategoryGlyph(
            name = cat?.name ?: "其他",
            icon = cat?.icon,
            size = 30.dp,
            containerColor = parseColor(cat?.colorHex ?: "#9E9E9E"),
            contentColor = Color.White,
            textSizeFactor = 0.44f
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label ?: cat?.name ?: "已删除分类",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (rec.note.isNotBlank()) {
                Text(
                    rec.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            (if (rec.type == 0) "-" else "+") + money(rec.amount),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyMedium,
            color = if (rec.type == 0) MaterialTheme.colorScheme.error else billIncomeGreen
        )
    }
}

val billIncomeGreen = androidx.compose.ui.graphics.Color(0xFF2E7D32)

/** 统一白色圆角卡片容器，避免各页面重复写颜色与圆角。 */
@Composable
fun WhiteCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 0.dp
    ) {
        Column(content = content)
    }
}

/**
 * 统一的支出 / 收入切换：白色圆弧小卡片内嵌药丸选中态，
 * 与「创建账单」页顶部风格保持一致。0=支出 1=收入。
 */
@Composable
fun ExpenseIncomeSwitch(
    type: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    WhiteCard(modifier) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(4.dp)
        ) {
            Row {
                listOf(0 to "支出", 1 to "收入").forEach { (t, label) ->
                    val on = type == t
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (on) LedgerGreen else Color.Transparent)
                            .clickable { onChange(t) }
                            .padding(vertical = 10.dp),
                        Alignment.Center
                    ) {
                        Text(
                            label,
                            maxLines = 1,
                            softWrap = false,
                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}
