package com.example.ledger.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Composable
fun LedgerTheme(
    themeMode: Int = 0,  // 0=跟随系统 1=浅色 2=深色
    fontScale: Float = 1f, // 应用内字体缩放（只缩放 sp，不改 dp 尺寸）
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
        // 二级页面背景：特别淡的非渐变蓝色（主导航页另有渐变背景覆盖）
        background = if (dark) Color(0xFF121722) else Color(0xFFF3F7FE),
        surface = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainerLowest = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainerLow = if (dark) Color(0xFF1B1E24) else Color(0xFFFFFFFF),
        surfaceContainer = if (dark) Color(0xFF23262D) else Color(0xFFF0F2F6),
        // 弹窗（AlertDialog 默认用 surfaceContainerHigh）统一白色圆弧
        surfaceContainerHigh = if (dark) Color(0xFF2A2E36) else Color(0xFFFFFFFF),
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
            // 底部系统导航栏彻底透明，避免导航胶囊下方露出一条白色长条；透出页面渐变背景
            window.navigationBarColor = Color.Transparent.toArgb()
            // 关键：Android 10+ 手势导航会在屏幕底部强制画一条半透明"对比度背景"横条，
            // 即使 navigationBarColor 透明也在。必须关掉，那条遮挡视野的横条才会消失。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !dark
            insetsController.isAppearanceLightNavigationBars = !dark
        }
    }
    // 统一圆弧：弹窗/大卡片用 20dp，普通卡片用 16dp，小组件用 12dp
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp)
    )
    // 用 LocalDensity 的 fontScale 只放大 sp 文本，页面 dp 尺寸与间距保持不变，
    // 与系统「字体大小」行为一致；切换档位立即重组生效，无需重启 App。
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, fontScale)
    ) {
        MaterialTheme(colorScheme = colorScheme, shapes = shapes, content = content)
    }
}

/**
 * 主导航页背景：从上到下淡蓝渐变，顶部带一点淡淡的图案。
 * 该组件铺在页面最底层，各主页面 Scaffold 需设 containerColor = Transparent 才能透出。
 */
@Composable
fun MainNavBackground(dark: Boolean, modifier: Modifier = Modifier) {
    val top = if (dark) Color(0xFF1A2740) else Color(0xFFE4F0FF)
    val mid = if (dark) Color(0xFF151E2E) else Color(0xFFF0F6FF)
    val bottom = if (dark) Color(0xFF121722) else Color(0xFFF7FAFF)
    Box(
        modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(top, mid, bottom))
        )
    ) {
        // 顶部淡淡的装饰图案：几个低透明度的圆与斜向色块
        Canvas(Modifier.fillMaxWidth().height(260.dp)) {
            val c = if (dark) Color(0xFF6FA8FF) else Color(0xFF5B8DEF)
            drawCircle(color = c.copy(alpha = 0.10f), radius = 150f,
                center = Offset(size.width * 0.82f, -40f))
            drawCircle(color = c.copy(alpha = 0.07f), radius = 95f,
                center = Offset(size.width * 0.12f, 30f))
            drawCircle(color = c.copy(alpha = 0.05f), radius = 60f,
                center = Offset(size.width * 0.55f, 120f))
        }
    }
}
