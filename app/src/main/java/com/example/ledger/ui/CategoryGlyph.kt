package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 分类图标规则：
 * - 带"语义图标"（餐饮/交通/购物等）→ 显示同风格极简线性图标；
 * - 没有图标，或只是通用占位 emoji（新建默认 💵 / 导入默认 📦）→ 显示分类名首字。
 */
private val ICON_BY_EMOJI = mapOf(
    "🍚" to Icons.Outlined.Restaurant, "🥣" to Icons.Outlined.Restaurant,
    "🍲" to Icons.Outlined.Restaurant, "🍜" to Icons.Outlined.Restaurant,
    "🍽️" to Icons.Outlined.Restaurant, "🥡" to Icons.Outlined.Fastfood,
    "🛵" to Icons.Outlined.DeliveryDining, "🧋" to Icons.Outlined.LocalDrink,
    "🍺" to Icons.Outlined.LocalBar, "☕" to Icons.Outlined.LocalCafe,
    "🚌" to Icons.Outlined.DirectionsTransit, "🚇" to Icons.Outlined.DirectionsTransit,
    "🚕" to Icons.Outlined.LocalTaxi, "🚗" to Icons.Outlined.DirectionsCar,
    "⛽" to Icons.Outlined.LocalGasStation,
    "🛍️" to Icons.Outlined.ShoppingBag, "🛒" to Icons.Outlined.ShoppingCart,
    "🧻" to Icons.Outlined.ShoppingCart, "👕" to Icons.Outlined.Checkroom,
    "📱" to Icons.Outlined.Devices, "💻" to Icons.Outlined.Laptop,
    "🏠" to Icons.Outlined.Home, "💡" to Icons.Outlined.Lightbulb,
    "🧹" to Icons.Outlined.CleaningServices, "🛋️" to Icons.Outlined.Weekend,
    "🎮" to Icons.Outlined.SportsEsports, "🎬" to Icons.Outlined.Movie,
    "✈️" to Icons.Outlined.Flight, "🏀" to Icons.Outlined.SportsBasketball,
    "💊" to Icons.Outlined.Medication, "🏥" to Icons.Outlined.LocalHospital,
    "💄" to Icons.Outlined.Face,
    "📦" to Icons.Outlined.Inventory2, "💰" to Icons.Outlined.Payments,
    "🧾" to Icons.Outlined.ReceiptLong, "📈" to Icons.Outlined.TrendingUp,
    "🏆" to Icons.Outlined.EmojiEvents, "🏦" to Icons.Outlined.AccountBalance,
    "🎁" to Icons.Outlined.CardGiftcard, "🧧" to Icons.Outlined.Savings,
    "📚" to Icons.Outlined.MenuBook, "🍳" to Icons.Outlined.Restaurant,
    "💵" to Icons.Outlined.Payments, "📒" to Icons.Outlined.MenuBook
)

/** 通用占位 emoji：视为「没有图标」，统一显示首字。 */
private val PLACEHOLDER_EMOJI = setOf("💵", "📦")

/** 取分类名首字：跳过符号/emoji，取第一个中文/字母/数字。 */
private fun firstGlyphChar(name: String): String {
    val s = name.trim()
    if (s.isEmpty()) return "?"
    for (c in s) {
        if (c.isLetterOrDigit()) return c.uppercaseChar().toString()
    }
    return s.first().toString()
}

/** 分类名首字（供标题等纯文本场景使用）。 */
fun categoryInitial(name: String): String = firstGlyphChar(name)

/**
 * 圆形分类图标。
 * @param icon 分类自带的图标；为语义图标时显示线性图标，否则显示首字。
 */
@Composable
fun CategoryGlyph(
    name: String,
    icon: String? = null,
    size: Dp = 40.dp,
    containerColor: Color,
    contentColor: Color = Color(0xFF374151),
    textSizeFactor: Float = 0.42f
) {
    val emoji = icon?.trim().orEmpty()
    val vector: ImageVector? =
        if (emoji.isEmpty() || emoji in PLACEHOLDER_EMOJI) null else ICON_BY_EMOJI[emoji]
    Box(
        Modifier.size(size).clip(CircleShape).background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        when {
            vector != null -> Icon(
                vector, contentDescription = name,
                modifier = Modifier.size(size * 0.56f), tint = contentColor
            )
            else -> Text(
                firstGlyphChar(name), color = contentColor,
                fontSize = (size.value * textSizeFactor).sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
