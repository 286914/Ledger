package com.example.ledger.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 命中规则后，账单备注的写法 */
object NoteMode {
    const val KEEP_MERCHANT = 0       // 备注写商家名（默认，兼容老规则）
    const val GOODS_ONLY = 1          // 只写商品说明，不写商家
    const val MERCHANT_AND_GOODS = 2  // 商家 + 商品说明
    const val CUSTOM = 3              // 自定义文本，支持 {merchant} / {goods} 占位符

    val LABELS = listOf("保持商家名", "仅商品说明", "商家+商品说明", "自定义备注")
}

/**
 * 商家备注 → 固定分类规则。
 *
 * 识别到商户名（及可选的商品说明）时，优先按规则指定分类，并可按规则改写最终写入账单的备注，
 * 避免每次都要手动改分类和备注。规则保存在 SharedPreferences，不占用 Room 数据库、
 * 不需要迁移版本，也不随备份/云同步传播（仅本机规则）。
 *
 * 每条规则支持两个匹配条件：
 * - keyword：商家名/关键词（必填）
 * - goodsKeyword：商品说明关键词（可空；为空表示只按商家匹配，兼容老规则）
 * 例如「上海米哈游影铁科技有限公司」+「30天水晶大礼包」→ 游戏·崩坏三，备注只写「30天水晶大礼包」。
 */
data class MerchantRule(
    val id: Long,
    val keyword: String,           // 商家名或关键词
    val catId: Long,               // 目标分类 id
    val type: Int,                 // 0=支出 1=收入
    val exact: Boolean = true,     // true=商户名完全等于关键词；false=商户名包含关键词
    val goodsKeyword: String = "", // 商品说明关键词；空=不限制商品说明
    val noteMode: Int = NoteMode.KEEP_MERCHANT, // 命中后备注写法
    val noteText: String = ""      // noteMode=CUSTOM 时的自定义备注文本
)

class MerchantRuleStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("ledger_merchant_rules", Context.MODE_PRIVATE)

    /** 内存缓存，避免每次识别都解析 JSON；写操作后同步刷新 */
    private var cached: List<MerchantRule>? = null

    fun all(): List<MerchantRule> {
        cached?.let { return it }
        val arr = runCatching { JSONArray(sp.getString(KEY_RULES, "[]") ?: "[]") }
            .getOrElse { JSONArray() }
        val list = (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                MerchantRule(
                    id = o.optLong("id"),
                    keyword = o.optString("keyword"),
                    catId = o.optLong("catId"),
                    type = o.optInt("type", 0),
                    exact = o.optBoolean("exact", true),
                    goodsKeyword = o.optString("goodsKeyword", ""),
                    noteMode = o.optInt("noteMode", NoteMode.KEEP_MERCHANT),
                    noteText = o.optString("noteText", "")
                )
            }.getOrNull()
        }.filter { it.keyword.isNotBlank() && it.catId != 0L }
        cached = list
        return list
    }

    private fun saveAll(list: List<MerchantRule>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("keyword", r.keyword)
                put("catId", r.catId)
                put("type", r.type)
                put("exact", r.exact)
                put("goodsKeyword", r.goodsKeyword)
                put("noteMode", r.noteMode)
                put("noteText", r.noteText)
            })
        }
        sp.edit().putString(KEY_RULES, arr.toString()).apply()
        cached = list
    }

    /** 清空内存缓存（从应用设置备份恢复规则后调用，避免仍命中旧规则） */
    fun invalidate() { cached = null }

    /** 新增或更新（同商家+同商品说明+同类型视为同一条，覆盖其分类、备注写法与匹配方式） */
    fun upsert(
        keyword: String,
        catId: Long,
        type: Int,
        exact: Boolean,
        goodsKeyword: String = "",
        noteMode: Int = NoteMode.KEEP_MERCHANT,
        noteText: String = ""
    ): MerchantRule {
        val kw = keyword.trim()
        val goods = goodsKeyword.trim()
        val current = all()
        val old = current.firstOrNull {
            it.keyword.equals(kw, ignoreCase = true) && it.type == type &&
                it.goodsKeyword.equals(goods, ignoreCase = true)
        }
        val rule = if (old != null) {
            old.copy(
                keyword = kw, catId = catId, exact = exact, goodsKeyword = goods,
                noteMode = noteMode, noteText = noteText.trim()
            )
        } else {
            MerchantRule(
                id = (current.maxOfOrNull { it.id } ?: 0L) + 1L,
                keyword = kw, catId = catId, type = type, exact = exact,
                goodsKeyword = goods, noteMode = noteMode, noteText = noteText.trim()
            )
        }
        saveAll(if (old != null) current.map { if (it.id == old.id) rule else it } else current + rule)
        return rule
    }

    fun update(rule: MerchantRule) {
        saveAll(all().map { if (it.id == rule.id) rule else it })
    }

    fun delete(id: Long) {
        saveAll(all().filter { it.id != id })
    }

    /**
     * 按商户名 + 商品说明匹配规则，返回命中的完整规则；没有匹配返回 null。
     * - 只考虑与账单同类型、且目标分类仍存在的规则；
     * - 规则指定了商品说明时，商家和商品说明必须同时命中；
     * - 商家精确匹配优先于包含匹配；
     * - 具体度高的优先：双条件 > 单条件，精确 > 包含，关键词长的优先。
     */
    fun matchRule(merchant: String, goodsDesc: String, type: Int, cats: List<Category>): MerchantRule? {
        if (merchant.isBlank()) return null
        val name = merchant.trim()
        val goods = goodsDesc.trim()
        val validIds = cats.filter { it.type == type }.map { it.id }.toSet()
        val candidates = all().filter { it.type == type && it.catId in validIds }

        fun hit(rule: MerchantRule): Boolean {
            val merchantHit = if (rule.exact) {
                rule.keyword.equals(name, ignoreCase = true)
            } else {
                name.contains(rule.keyword, ignoreCase = true)
            }
            if (!merchantHit) return false
            if (rule.goodsKeyword.isBlank()) return true   // 无商品要求：只按商家匹配
            return goods.contains(rule.goodsKeyword, ignoreCase = true)
        }

        val hits = candidates.filter { hit(it) }
        if (hits.isEmpty()) return null
        return hits.maxWith(
            compareBy<MerchantRule> { it.goodsKeyword.isNotBlank() }
                .thenBy { it.exact }
                .thenBy { it.keyword.length }
                .thenBy { it.goodsKeyword.length }
        )
    }

    /** 按商户名 + 商品说明匹配规则，返回应使用的分类 id；没有匹配返回 null。 */
    fun match(merchant: String, goodsDesc: String, type: Int, cats: List<Category>): Long? =
        matchRule(merchant, goodsDesc, type, cats)?.catId

    /** 兼容只有商家名的调用（商品说明为空） */
    fun match(merchant: String, type: Int, cats: List<Category>): Long? =
        match(merchant, "", type, cats)

    companion object {
        private const val KEY_RULES = "merchant_rules_v1"

        /** 按规则的备注写法生成最终写入账单的备注文本 */
        fun formatNote(rule: MerchantRule, merchant: String, goodsDesc: String): String {
            val m = merchant.trim()
            val g = goodsDesc.trim()
            return when (rule.noteMode) {
                NoteMode.GOODS_ONLY -> g.ifBlank { m }
                NoteMode.MERCHANT_AND_GOODS -> if (g.isBlank()) m else "$m · $g"
                NoteMode.CUSTOM -> rule.noteText
                    .replace("{merchant}", m)
                    .replace("{goods}", g.ifBlank { m })
                    .trim()
                    .ifBlank { m }
                else -> m
            }
        }
    }
}
