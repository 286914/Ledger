package com.example.ledger.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * 指纹解锁封装（基于 AndroidX BiometricPrompt，仅启用指纹，不含面部识别）。
 * 不包含 DEVICE_CREDENTIAL，锁屏密码不能替代本应用的 6 位密码。
 */
object BiometricAuth {

    private const val FINGERPRINT_FEATURE = PackageManager.FEATURE_FINGERPRINT

    fun allowedAuthenticators(): Int = BiometricManager.Authenticators.BIOMETRIC_STRONG

    /** 设备当前是否可用指纹识别（已录入且硬件正常）；可用时统一返回「指纹识别」。 */
    fun availability(context: Context): String? {
        if (!context.packageManager.hasSystemFeature(FINGERPRINT_FEATURE)) return null
        val status = BiometricManager.from(context).canAuthenticate(allowedAuthenticators())
        return if (status == BiometricManager.BIOMETRIC_SUCCESS) "指纹识别" else null
    }

    /** 拉起系统指纹验证；认证成功回调 onSuccess，取消不回调错误。 */
    fun authenticate(
        activity: FragmentActivity,
        subtitle: String = "验证指纹解锁记账本",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁记账本")
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(allowedAuthenticators())
            .setNegativeButtonText("使用密码")
            .build()
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) return
                    onError(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    // 单次指纹不匹配由系统弹窗提示，不额外打断
                }
            }
        )
        prompt.authenticate(promptInfo)
    }
}
