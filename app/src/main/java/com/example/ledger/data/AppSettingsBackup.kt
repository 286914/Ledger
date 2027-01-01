package com.example.ledger.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 应用设置备份：把散落在多个 SharedPreferences 里的 AI 密钥、自动分类匹配规则、
 * 服务商配置、WebDAV/MCP 连接与各项显示偏好统一导出/恢复为独立 JSON 文件。
 *
 * 与账单 / 记物的 CSV 备份完全独立，互不影响；恢复时只覆盖快照中包含的键，
 * 不动其他键，避免新版本新增设置被旧备份清掉。
 */
object AppSettingsBackup {
    const val FORMAT = "ledger-app-settings"
    const val VERSION = 1

    /** 纳入备份的 SharedPreferences 文件及用途说明（用于页面展示） */
    val SP_FILES: List<Pair<String, String>> = listOf(
        "vision_config" to "识图 AI 密钥、服务地址与模型",
        "text_vision_config" to "文本识别 AI 密钥、服务地址与模型",
        "ai_custom_providers" to "自定义 AI 服务商列表",
        "ledger_merchant_rules" to "自动分类匹配规则",
        "webdav_config" to "WebDAV 云同步服务器、账号与应用密码",
        "mcp_config" to "本地 MCP 服务端口与访问令牌",
        "ledger_app_prefs" to "应用偏好（显示选项、金额颜色、字体、预算、密码保护、自动同步、历史标签等）",
        "ledger_prefs" to "主题模式等全局设置",
        "ledger_books_prefs" to "当前账本选择"
    )

    private val BACKUP_KEYS: Set<String> = SP_FILES.map { it.first }.toSet()

    /** 自动同步自身写入的运行态键，不参与「设置是否有修改」的判断 */
    private val RUNTIME_KEYS = setOf("sync_count_date", "sync_count_today", "last_settings_sync_hash")

    /** 导出为带类型标记的 JSON，保证 Boolean/Int/Long/Float/String/Set<String> 无损还原 */
    fun exportJson(context: Context, includeTimestamp: Boolean = true): String {
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
        if (includeTimestamp) root.put("exportedAt", System.currentTimeMillis())
        val prefsObj = JSONObject()
        BACKUP_KEYS.forEach { name ->
            val sp = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
            val entries = JSONObject()
            sp.all.toSortedMap().forEach { (k, v) ->
                val wrapped = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray().apply {
                        v.filterIsInstance<String>().forEach { put(it) }
                    })
                    else -> null
                }
                if (wrapped != null) entries.put(k, wrapped)
            }
            if (entries.length() > 0) prefsObj.put(name, entries)
        }
        root.put("prefs", prefsObj)
        return root.toString(2)
    }

    /**
     * 当前应用设置的稳定指纹，用于判断「有修改后退出应用前自动备份」。
     * 排除导出时间与自动同步自身写入的运行态键，只有真正的设置变化才会改变指纹。
     */
    fun fingerprint(context: Context): String {
        val root = JSONObject(exportJson(context, includeTimestamp = false))
        root.optJSONObject("prefs")?.optJSONObject("ledger_app_prefs")?.let { app ->
            RUNTIME_KEYS.forEach { app.remove(it) }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(root.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    data class ImportResult(val files: Int, val keys: Int)

    /** 从备份 JSON 恢复应用设置；仅覆盖快照中包含的键 */
    fun importJson(context: Context, text: String): ImportResult {
        val root = runCatching { JSONObject(text) }
            .getOrElse { error("不是有效的 JSON 文件") }
        if (root.optString("format") != FORMAT) error("不是记账本「应用设置备份」文件")
        if (root.optInt("version", 0) > VERSION) error("备份文件版本较新，请先升级应用")
        val prefsObj = root.optJSONObject("prefs") ?: error("备份中没有设置内容")
        var files = 0
        var keys = 0
        filesLoop@ for (name in prefsObj.keys()) {
            if (name !in BACKUP_KEYS) continue@filesLoop
            val entries = prefsObj.optJSONObject(name) ?: continue@filesLoop
            val sp = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
            val editor = sp.edit()
            keysLoop@ for (k in entries.keys()) {
                val w = entries.optJSONObject(k) ?: continue@keysLoop
                when (w.optString("t")) {
                    "b" -> editor.putBoolean(k, w.optBoolean("v"))
                    "i" -> editor.putInt(k, w.optInt("v"))
                    "l" -> editor.putLong(k, w.optLong("v"))
                    "f" -> editor.putFloat(k, w.optDouble("v").toFloat())
                    "s" -> editor.putString(k, w.optString("v"))
                    "ss" -> {
                        val arr = w.optJSONArray("v") ?: continue@keysLoop
                        editor.putStringSet(k, (0 until arr.length()).map { arr.optString(it) }.toSet())
                    }
                }
                keys++
            }
            editor.apply()
            files++
        }
        if (files == 0) error("备份中没有可恢复的应用设置")
        return ImportResult(files, keys)
    }
}
