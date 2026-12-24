package com.example.ledger.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 通用设置：自定义服务商列表。
 * 识图与文本识别共用一份列表，两个识别页都能从快捷选择里选到。
 * 零新增依赖，SharedPreferences + org.json。
 */

/** 一个服务商预设（内置预设、自定义预设共用此结构） */
data class AiProvider(val name: String, val baseUrl: String, val model: String)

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
