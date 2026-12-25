package com.example.ledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 应用解锁页：全屏覆盖主界面，输入 6 位数字密码后自动校验（兼容旧版短密码），
 * 已开启指纹解锁时底部提供直接进入指纹识别的入口。
 * 密码校验与状态由 AppViewModel 持有，本组件只负责输入与展示。
 */
@Composable
fun AppLockScreen(
    passwordLength: Int,
    biometricEnabled: Boolean = false,
    biometricLabel: String? = null,
    onVerify: (String) -> Boolean,
    onBiometricRequest: () -> Unit = {},
    onUnlocked: () -> Unit
) {
    // 系统返回键不可绕过锁屏
    BackHandler(enabled = true) {}

    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val length = passwordLength.coerceIn(4, 6)

    fun appendDigit(d: Char) {
        if (input.length >= length) return
        val next = input + d
        input = next
        error = false
        if (next.length == length) {
            if (onVerify(next)) {
                onUnlocked()
            } else {
                error = true
                // 校验失败立即清空，便于重新输入
                input = ""
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 顶部让开状态栏与摄像头挖孔，底部让开系统手势条
            .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))

        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            Alignment.Center
        ) {
            Icon(
                Icons.Filled.Lock, "应用已锁定",
                Modifier.size(30.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("应用已锁定", style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("请输入 $length 位数字密码", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline)

        Spacer(Modifier.height(24.dp))
        // 密码圆点：输入位数与设定长度一致
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(length) { i ->
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(
                            if (i < input.length) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                        )
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (error) "密码错误，请重新输入" else " ",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error
        )

        // 将数字键盘放到中间偏下；开启指纹时把底部留给指纹识别入口
        Spacer(Modifier.weight(1f))

        // 白色圆弧卡片内的数字键盘
        SurfaceCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val keys = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("清空", "0", "退格")
                )
                keys.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { key ->
                            KeyCell(
                                text = key,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    when (key) {
                                        "退格" -> {
                                            if (input.isNotEmpty()) input = input.dropLast(1)
                                            error = false
                                        }
                                        "清空" -> { input = ""; error = false }
                                        else -> appendDigit(key.first())
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        if (biometricEnabled && biometricLabel != null) {
            Spacer(Modifier.weight(0.28f))
            // 底部直接指纹识别入口：点击进入系统指纹验证
            Box(
                Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onBiometricRequest),
                Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Fingerprint, "使用指纹解锁",
                    Modifier.size(38.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(8.dp))
            Text("点击指纹解锁", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))
        } else {
            Spacer(Modifier.weight(0.45f))
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun KeyCell(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        Alignment.Center
    ) {
        if (text == "退格") {
            Icon(Icons.AutoMirrored.Filled.Backspace, "退格", Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(
                text,
                fontSize = if (text == "清空") 15.sp else 24.sp,
                fontWeight = if (text == "清空") FontWeight.Medium else FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
