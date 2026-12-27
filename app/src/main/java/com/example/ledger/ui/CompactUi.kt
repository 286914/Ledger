package com.example.ledger.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ledger.data.Category
import com.example.ledger.data.RecordEntity
import com.example.ledger.data.tagList

/**
 * 悬浮毛玻璃导航胶囊的几何尺寸（全局唯一定义）。
 * 底部留白由这几个值推导，不再写死按某一台设备实测出来的 dp，
 * 这样换设备（分辨率、密度、手势条/三键导航高度不同）时相对位置保持一致。
 */
val MainBottomBarHeight = 68.dp
/** 关闭底部导航文字后的紧凑高度：仅图标，胶囊同步变矮 */
val MainBottomBarHeightNoLabels = 52.dp
/** 胶囊底边到系统导航条/手势条顶边的距离 */
val MainBottomBarMargin = 10.dp
/** 滚动到底时最后一块内容与胶囊顶边的距离 */
val MainBottomBarGap = 8.dp
/** 胶囊左右外边距：无文字时收窄胶囊，让各功能间距变小 */
val MainBottomBarSideMargin = 20.dp
val MainBottomBarSideMarginNoLabels = 36.dp
/** 胶囊圆角：紧凑模式同步收小，避免选中药丸被圆角裁切 */
val MainBottomBarCornerRadius = 28.dp
val MainBottomBarCornerRadiusNoLabels = 22.dp

/** 当前是否处于「无文字紧凑导航」模式，由 [MainActivity] 根据「底部导航显示文字」提供。 */
val LocalCompactNavBar = staticCompositionLocalOf { false }

/** 金额配色方案：0=支出红/收入绿（默认），1=支出绿/收入红 */
val LocalAmountColorMode = staticCompositionLocalOf { 0 }

val billIncomeGreen = Color(0xFF2E7D32)

/** 当前配色方案下的支出金额颜色 */
@Composable
fun expenseAmountColor(): Color =
    if (LocalAmountColorMode.current == 1) billIncomeGreen else MaterialTheme.colorScheme.error

/** 当前配色方案下的收入金额颜色 */
@Composable
fun incomeAmountColor(): Color =
    if (LocalAmountColorMode.current == 1) MaterialTheme.colorScheme.error else billIncomeGreen

/** 标签胶囊：淡蓝色椭圆底（深色主题下相应加深），全应用统一使用 */
@Composable
fun tagChipBackground(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
        Color(0xFF1E3A5F) else Color(0xFFE3F2FD)

/** 标签胶囊文字色：与淡蓝底形成清晰对比的蓝色 */
@Composable
fun tagChipContentColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
        Color(0xFFB3D8FF) else Color(0xFF1565C0)

/**
 * 账单分类显示名：二级分类默认显示「一级·二级」；
 * 开启分类精简（[simple]=true）后只显示二级分类名。
 */
fun billCategoryLabel(cat: Category?, catMap: Map<Long, Category>, simple: Boolean): String? {
    if (cat == null) return null
    if (simple || cat.parentId == 0L) return cat.name
    val parent = catMap[cat.parentId] ?: return cat.name
    return "${parent.name}·${cat.name}"
}

@Composable
fun currentBottomBarHeight(): Dp =
    if (LocalCompactNavBar.current) MainBottomBarHeightNoLabels else MainBottomBarHeight

/**
 * 主页面（带悬浮毛玻璃导航栏）滚动内容的底部总留白（含容器自身的底部 padding）。
 *
 * 布局关系：
 * - 外层 Scaffold 已按 systemBars 底部 inset 让出系统导航条/手势条高度，并对子页面消费掉这部分 inset；
 * - 悬浮胶囊也按同一个 systemBars 底部 inset 上移，再加 [MainBottomBarMargin] 的底距。
 * 两者同步随设备 inset 平移，因此内容底边到胶囊顶边的距离恒为：
 * [MainBottomBarMargin] + 当前胶囊高度 + [MainBottomBarGap]，与设备无关，且随无文字模式自动收缩。
 * 明细/日历/记物/统计/设置统一使用该值作为滚动内容的底部 contentPadding / padding。
 */
@Composable
fun mainBottomSpace(): Dp = MainBottomBarMargin + currentBottomBarHeight() + MainBottomBarGap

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
    /** 明细页 / 统计明细页使用稍大尺寸；搜索、日历继续用紧凑尺寸。 */
    larger: Boolean = false,
    /** 是否在第二行显示具体时间（HH:mm），由设置里的「明细显示账单时间」开关控制 */
    showTime: Boolean = false,
    /** 收支账户短标签（如「💵现金」），为空则不显示 */
    accountLabel: String = "",
    modifier: Modifier = Modifier
) {
    val clickable = Modifier.combinedClickable(
        onClick = {
            if (selectMode) onSelect(!selected) else onClick()
        },
        onLongClick = onLongClick
    )
    val rowHeight = if (larger) 60.dp else 52.dp
    val rowVerticalPadding = if (larger) 8.dp else 6.dp
    val glyphSize = if (larger) 34.dp else 30.dp
    val glyphSpacing = if (larger) 12.dp else 10.dp
    val titleStyle = if (larger) MaterialTheme.typography.bodyLarge
                     else MaterialTheme.typography.bodyMedium
    val noteStyle = if (larger) MaterialTheme.typography.bodySmall
                    else MaterialTheme.typography.labelSmall
    val amountStyle = if (larger) MaterialTheme.typography.bodyLarge
                      else MaterialTheme.typography.bodyMedium
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = rowHeight)
            .then(clickable)
            .padding(horizontal = 12.dp, vertical = rowVerticalPadding),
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
            size = glyphSize,
            containerColor = parseColor(cat?.colorHex ?: "#9E9E9E"),
            contentColor = Color.White,
            textSizeFactor = 0.44f
        )
        Spacer(Modifier.width(glyphSpacing))
        Column(Modifier.weight(1f)) {
            // 标签紧跟分类名之后，保留固定间隔，随分类长短自动顺延；空间不足时整组换行，不挤压金额
            val tags = rec.tagList()
            // 同行标签只比备注略大一档，垂直居中于分类行内，不突出
            val inlineTagStyle = noteStyle.copy(
                fontSize = noteStyle.fontSize * 1.15f,
                lineHeight = noteStyle.lineHeight * 1.15f
            )
            val tagTopOffset = with(LocalDensity.current) {
                (titleStyle.lineHeight.toDp() - inlineTagStyle.lineHeight.toDp()) / 2
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    label ?: cat?.name ?: "已删除分类",
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tags.isNotEmpty()) {
                    Row(
                        Modifier.padding(top = tagTopOffset.coerceAtLeast(0.dp)),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tags.forEach { TagPill(it, compact = true, inlineStyle = inlineTagStyle) }
                    }
                }
            }
            val timeText = if (showTime) {
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                    .format(java.util.Date(rec.timestamp))
            } else ""
            val excludeLabel = when {
                rec.excludeFromStats && rec.excludeFromBudget -> "不计收支·预算"
                rec.excludeFromStats -> "不计收支"
                rec.excludeFromBudget -> "不计预算"
                else -> ""
            }
            val subText = listOf(timeText, rec.note.trim(), accountLabel, excludeLabel)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            if (subText.isNotEmpty()) {
                Text(
                    subText,
                    style = noteStyle,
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
            style = amountStyle,
            color = if (rec.type == 0) expenseAmountColor() else incomeAmountColor()
        )
    }
}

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
