package com.example.ledger.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 通用设置：共享补充提示词 + 自定义服务商。
 *
 * - 提示词全局共用一份：识图与文本识别都把它追加到各自内置指令末尾。
 * - 自定义服务商全局共用一份列表：两个识别页都能从快捷选择里选到。
 *
 * 零新增依赖，SharedPreferences + org.json。
 */

/** 一个服务商预设（内置预设、自定义预设共用此结构） */
data class AiProvider(val name: String, val baseUrl: String, val model: String)

/** 共享补充提示词存储 */
class SharedPromptStore(context: Context) {
    private val appContext = context.applicationContext
    private val sp = appContext
        .getSharedPreferences("ai_shared_config", Context.MODE_PRIVATE)

    /**
     * 读取共享提示词。首次使用（共享 key 不存在）时，从旧版识图/文本配置里的
     * custom_prompt 迁移一次，避免升级后用户已填的提示词丢失。
     */
    fun load(): String {
        if (sp.contains(KEY_PROMPT)) return sp.getString(KEY_PROMPT, "") ?: ""
        val legacy = runCatching {
            val scan = appContext
                .getSharedPreferences("vision_config", Context.MODE_PRIVATE)
                .getString("custom_prompt", "") ?: ""
            val text = appContext
                .getSharedPreferences("text_vision_config", Context.MODE_PRIVATE)
                .getString("custom_prompt", "") ?: ""
            listOf(scan, text).firstOrNull { it.isNotBlank() } ?: ""
        }.getOrDefault("")
        return legacy
    }

    fun save(text: String) {
        sp.edit().putString(KEY_PROMPT, text.trim()).apply()
    }

    companion object {
        private const val KEY_PROMPT = "shared_custom_prompt"
    }
}

/** 自定义服务商存储（JSON 数组持久化） */
class CustomProviderStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("ai_custom_providers", Context.MODE_PRIVATE)

    fun load(): List<AiProvider> {
        val raw = sp.getString(KEY_LIST, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AiProvider(
                    name = o.optString("name"),
                    baseUrl = o.optString("baseUrl"),
                    model = o.optString("model")
                )
            }.filter { it.name.isNotBlank() && it.baseUrl.isNotBlank() && it.model.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun save(list: List<AiProvider>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("name", p.name.trim())
                    .put("baseUrl", p.baseUrl.trim())
                    .put("model", p.model.trim())
            )
        }
        sp.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    companion object {
        private const val KEY_LIST = "providers"
    }
}
