package com.example.ledger.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
fun LedgerTheme(
    themeMode: Int = 0,  // 0=跟随系统 1=浅色 2=深色
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    // 不使用系统动态取色：动态取色会把 primary/secondary/tertiary 各种容器色
    // 按壁纸染成紫色系，导致选中态、导航阴影、悬浮按钮出现紫色。
    // 这里统一采用一套固定的蓝色系配色，保证所有选中/容器/阴影观感一致为蓝色。
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // 统一「浅灰底 + 白色圆角卡片」风格：卡片与页面底色明确分层，
    // 不随动态取色漂移，保证各页面观感一致（参考资产管理/明细/设置页样式）。
    val colorScheme = base.copy(
        background = if (dark) Color(0xFF111318) else Color(0xFFF5F6F8),
        surface = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainerLowest = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainerLow = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainer = if (dark) Color(0xFF23262D) else Color(0xFFF0F2F6),
        surfaceContainerHigh = if (dark) Color(0xFF2A2E36) else Color(0xFFECEFF4),
        surfaceVariant = if (dark) Color(0xFF2A2E36) else Color(0xFFF0F2F6),
        // ===== 主色（蓝）=====
        primary = if (dark) Color(0xFF8AB4FF) else Color(0xFF3F6FE8),
        onPrimary = if (dark) Color(0xFF062E63) else Color(0xFFFFFFFF),
        primaryContainer = if (dark) Color(0xFF21457F) else Color(0xFFD9E4FF),
        onPrimaryContainer = if (dark) Color(0xFFD6E3FF) else Color(0xFF0A3169),
        // ===== 辅色（蓝，FilterChip 选中 / 底部导航 indicator 用 secondaryContainer）=====
        secondary = if (dark) Color(0xFFA9C2F0) else Color(0xFF4A6FB5),
        onSecondary = if (dark) Color(0xFF102F5E) else Color(0xFFFFFFFF),
        secondaryContainer = if (dark) Color(0xFF2A4680) else Color(0xFFDCE6FB),
        onSecondaryContainer = if (dark) Color(0xFFDBE6FF) else Color(0xFF123A75),
        // ===== 第三色（蓝）=====
        tertiary = if (dark) Color(0xFFA8C4E8) else Color(0xFF42658F),
        onTertiary = if (dark) Color(0xFF102C52) else Color(0xFFFFFFFF),
        tertiaryContainer = if (dark) Color(0xFF274470) else Color(0xFFDCE5F2),
        onTertiaryContainer = if (dark) Color(0xFFD9E6FA) else Color(0xFF173252),
        // ===== 表面色板 tint 跟随主色 =====
        surfaceTint = if (dark) Color(0xFF8AB4FF) else Color(0xFF3F6FE8)
    )
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
        }
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
