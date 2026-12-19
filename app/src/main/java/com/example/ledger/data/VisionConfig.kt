package com.example.ledger.data

import android.content.Context

/**
 * 视觉识别（识图记账）配置。走 OpenAI 兼容的 chat/completions 接口。
 * 默认预填智谱 GLM-4V-Flash：长期免费、国内直连、手机号注册即可，无需实名绑卡。
 * 也可切换为阿里云百炼 qwen3-vl-flash、硅基流动等任意 OpenAI 兼容服务。
 *
 * 注意：补充提示词已抽到全局共享的 [SharedPromptStore]，识图与文本识别共用一份。
 */
data class VisionConfig(
    val baseUrl: String = VisionConfigStore.DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = VisionConfigStore.DEFAULT_MODEL
) {
    /** 去掉末尾斜杠，便于拼接 /chat/completions */
    fun endpoint(): String = baseUrl.trim().trimEnd('/') + "/chat/completions"
}

class VisionConfigStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("vision_config", Context.MODE_PRIVATE)

    fun load() = VisionConfig(
        baseUrl = sp.getString("base_url", DEFAULT_BASE_URL)?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL,
        apiKey = sp.getString("api_key", "") ?: "",
        model = sp.getString("model", DEFAULT_MODEL)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    )

    fun save(c: VisionConfig) {
        sp.edit()
            .putString("base_url", c.baseUrl.trim())
            .putString("api_key", c.apiKey.trim())
            .putString("model", c.model.trim())
            .apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4"
        const val DEFAULT_MODEL = "glm-4v-flash"

        /** 常用服务商预设，供 UI 快捷切换（视觉模型） */
        val PRESETS = listOf(
            AiProvider("智谱 GLM（免费·推荐）", "https://open.bigmodel.cn/api/paas/v4", "glm-4v-flash"),
            AiProvider("阿里百炼 qwen3-vl-flash", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen3-vl-flash"),
            AiProvider("硅基流动 PaddleOCR-VL", "https://api.siliconflow.cn/v1", "PaddlePaddle/PaddleOCR-VL-1.5"),
            AiProvider("面壁 MiniCPM-V（限时免费）", "https://api.modelbest.cn/v1", "MiniCPM-V-4.7-1B")
        )
    }
}

/**
 * 文本识别记账配置。与识图配置独立（独立存储、独立服务商/模型/Key）。
 * 默认预填智谱纯文本模型 glm-4-flash，比视觉模型更省。
 * 补充提示词同样使用全局共享的 [SharedPromptStore]。
 */
data class TextVisionConfig(
    val baseUrl: String = TextVisionConfigStore.DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = TextVisionConfigStore.DEFAULT_MODEL
) {
    fun endpoint(): String = baseUrl.trim().trimEnd('/') + "/chat/completions"
}

class TextVisionConfigStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("text_vision_config", Context.MODE_PRIVATE)

    fun load() = TextVisionConfig(
        baseUrl = sp.getString("base_url", DEFAULT_BASE_URL)?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL,
        apiKey = sp.getString("api_key", "") ?: "",
        model = sp.getString("model", DEFAULT_MODEL)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    )

    fun save(c: TextVisionConfig) {
        sp.edit()
            .putString("base_url", c.baseUrl.trim())
            .putString("api_key", c.apiKey.trim())
            .putString("model", c.model.trim())
            .apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4"
        const val DEFAULT_MODEL = "glm-4-flash"   // 纯文本模型，比视觉模型更省

        val PRESETS = listOf(
            AiProvider("智谱 GLM-4-Flash（免费·推荐）", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
            AiProvider("智谱 GLM-4V-Flash（也可）", "https://open.bigmodel.cn/api/paas/v4", "glm-4v-flash"),
            AiProvider("阿里百炼 qwen-flash", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-flash"),
            AiProvider("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat")
        )
    }
}

/**
 * 识图识别出的账单草稿。字段都可为空，UI 会展示并让用户确认/修改后再入账。
 * amount 为空或 <=0 表示没识别到金额。
 */
data class RecognizedBill(
    val type: Int = 0,              // 0=支出 1=收入
    val amount: Double? = null,
    val merchant: String = "",      // 商户名/备注
    val categoryName: String = "",  // 建议分类名，需与本地分类匹配
    val dateMillis: Long? = null    // 识别到的日期时间（本地时区毫秒）
)
