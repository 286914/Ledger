package com.example.ledger.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * 通用记账 CSV 适配器 —— 把钱迹 / 随手记 / 鲨鱼记账 / 一木记账 /
 * 微信支付 / 支付宝等主流记账应用（及支付平台）导出的账单导入本 App，
 * 也可把本 App 的账单导出为这些应用普遍支持的通用模板。
 *
 * - 表头别名匹配：各应用列名不一，用别名表归一化到标准字段。
 * - 智能找表头：微信 / 支付宝账单前面有多行说明文字，自动定位真正的表头行。
 * - 值格式容错：日期支持时间戳 / 多种中英文写法；金额支持 ¥ , 空格 / 括号负数；
 *   收支支持文字 / 金额正负号推断；转账、还款等类型自动跳过。
 */
object UniversalCsv {

    /** 一条解析后的标准账单；category/subCategory/account 为原始文本，交给调用方映射 */
    data class UniRecord(
        val amount: Double,
        val type: Int,              // 0=支出 1=收入
        val timestamp: Long,
        val category: String,       // 一级分类名
        val subCategory: String = "", // 二级分类名
        val account: String = "",   // 账户 -> 账本
        val note: String = ""
    )

    /** 一条解析异常：行号（从 1 开始，按源文件行）、失败原因、原始行内容 */
    data class ParseError(val line: Int, val reason: String, val raw: String)

    data class ParseResult(
        val records: List<UniRecord>,
        val platform: String,
        val skipped: Int = 0,       // 跳过的转账/无效行
        val errors: Int = 0,
        val recognized: Boolean = true, // 表头是否被成功识别
        val errorDetails: List<ParseError> = emptyList()
    )

    enum class ExportFormat { QIANJI, SIMPLE, EXCEL }

    /**
     * 账单导出筛选条件；集合为空表示「全部」（不限制）。
     * @param fromDayMillis 起始日期的本地 00:00 毫秒（含当天）
     * @param toDayMillis 结束日期的本地 00:00 毫秒（含当天全天）
     * @param types 0=支出 1=收入
     * @param accountIds 账户 id 集合，0 表示「未指定账户」
     * @param tags 含任一所选标签即命中
     * @param categoryIds 选中一级分类时自动包含其下的二级分类
     */
    data class BillExportFilter(
        val fromDayMillis: Long? = null,
        val toDayMillis: Long? = null,
        val types: Set<Int> = emptySet(),
        val bookIds: Set<Long> = emptySet(),
        val accountIds: Set<Long> = emptySet(),
        val tags: Set<String> = emptySet(),
        val categoryIds: Set<Long> = emptySet()
    ) {
        fun matches(r: RecordEntity, categories: List<Category>): Boolean {
            if (fromDayMillis != null && r.timestamp < fromDayMillis) return false
            if (toDayMillis != null) {
                val zone = java.time.ZoneId.systemDefault()
                val nextDayStart = java.time.Instant.ofEpochMilli(toDayMillis)
                    .atZone(zone).toLocalDate().plusDays(1)
                    .atStartOfDay(zone).toInstant().toEpochMilli()
                if (r.timestamp >= nextDayStart) return false
            }
            if (types.isNotEmpty() && r.type !in types) return false
            if (bookIds.isNotEmpty() && r.bookId !in bookIds) return false
            if (accountIds.isNotEmpty() && r.accountId !in accountIds) return false
            if (tags.isNotEmpty() && r.tagList().none { it in tags }) return false
            if (categoryIds.isNotEmpty()) {
                val accepted = HashSet(categoryIds)
                val catMap = categories.associateBy { it.id }
                categoryIds.forEach { id ->
                    catMap.values.filter { it.parentId == id }.forEach { accepted.add(it.id) }
                }
                if (r.categoryId !in accepted) return false
            }
            return true
        }
    }

    // ---------- 表头别名（顺序：精确优先，长词优先） ----------
    private val TIME_ALIAS = arrayOf(
        "交易时间", "消费时间", "记账时间", "交易日期", "消费日期", "日期时间",
        "交易创建时间", "付款时间", "创建时间", "时间", "日期", "date", "time", "datetime"
    )
    private val AMOUNT_ALIAS = arrayOf("交易金额", "消费金额", "收支金额", "发生额", "金额", "amount", "money")
    // 收支语义列优先于"交易类型"（后者在微信里是"商户消费"等，不能判断收支）
    private val TYPE_ALIAS = arrayOf("收支类型", "收支", "收/支", "类型", "type", "方向", "进出", "交易类型")
    private val CAT_ALIAS = arrayOf(
        "一级分类", "分类名称", "主分类", "大类", "一级类别", "category", "分类", "类别"
    )
    private val SUB_ALIAS = arrayOf(
        "二级分类", "子分类", "子类别", "次级分类", "二级类别", "明细分类", "小类", "小类别",
        "二级", "子类", "分类2", "子分类名称", "二级分类名称", "二级类目", "细分类",
        "subcategory", "sub-category", "subcat"
    )
    private val ACCOUNT_ALIAS = arrayOf("账户1", "账户名称", "收/付款方式", "付款方式", "支付方式", "账户", "钱包", "account")
    private val NOTE_ALIAS = arrayOf("商品说明", "商品名称", "交易对方", "备注", "说明", "摘要", "note", "remark", "memo")

    /** 归一化表头：去全角/半角括号及其内容、去空白、转小写 */
    private fun normalize(s: String): String = s.trim()
        .replace(Regex("[（(].*?[)）]"), "")
        .replace(Regex("[\\s\\t]"), "")
        .lowercase(Locale.CHINA)

    /** 根据表头行建立 字段->列索引 映射 */
    private fun findColumns(header: List<String>): Map<String, Int> {
        val h = header.map { normalize(it) }
        /** 精确匹配优先，再单向包含匹配（表头包含别名）；可排除某列。 */
        fun find(aliases: Array<String>, exclude: Int = -1): Int {
            for (a in aliases) {
                val na = normalize(a)
                val idx = h.indexOfFirst { it == na }
                if (idx >= 0 && idx != exclude) return idx
            }
            for (a in aliases) {
                val na = normalize(a)
                if (na.length < 2) continue
                for (i in h.indices) {
                    if (i != exclude && h[i].isNotEmpty() && h[i].contains(na)) return i
                }
            }
            return -1
        }

        // 一级/二级联合求解，避免双向包含匹配把同一列同时当成一级和二级。
        // 1) 一级先认强特征别名（明确带"一级/主/大"语义的），二级排除掉这一列。
        val strongCat = listOf("一级分类", "分类名称", "主分类", "大类", "category")
        var catIdx = -1
        for (a in strongCat) {
            val na = normalize(a)
            val idx = h.indexOfFirst { it == na }
            if (idx >= 0) { catIdx = idx; break }
        }
        var subIdx = find(SUB_ALIAS, exclude = catIdx)
        // 2) 一级尚未确定时，用完整别名表精确匹配（含「分类」「类别」），排除二级已占用列。
        if (catIdx < 0) catIdx = find(CAT_ALIAS, exclude = subIdx)
        // 3) 二级若仍未确定，把「类别」当作二级（前提是表头另有明确的「分类」列，且类别列不是一级列）。
        if (subIdx < 0 && catIdx >= 0) {
            val catName = h[catIdx]
            if (catName != "类别") {
                for (i in h.indices) {
                    if (i != catIdx && h[i] == "类别") { subIdx = i; break }
                }
            }
        }
        // 同列视为无独立二级列，交给 parseRow 的 splitCompoundCategory 拆分单列复合分类。
        if (subIdx == catIdx) subIdx = -1

        return mapOf(
            "time" to find(TIME_ALIAS),
            "amount" to find(AMOUNT_ALIAS),
            "type" to find(TYPE_ALIAS),
            "cat" to catIdx,
            "sub" to subIdx,
            "account" to find(ACCOUNT_ALIAS),
            "note" to find(NOTE_ALIAS)
        )
    }

    // ---------- 解析 ----------

    /** 解析 CSV 文本 */
    fun parse(text: String): ParseResult {
        val content = text.removePrefix("\uFEFF")
        return parseRows(CsvUtil.parseRows(content))
    }

    /** 解析 Excel（xlsx）字节：走同一套表头识别与行映射逻辑 */
    fun parseExcel(bytes: ByteArray): ParseResult = parseRows(XlsxUtil.parse(bytes))

    /** 从二维表格解析：找表头行 -> 逐行映射。CSV / Excel 共用 */
    private fun parseRows(rows: List<List<String>>): ParseResult {
        if (rows.isEmpty()) return ParseResult(emptyList(), "未知", recognized = false)

        // 1. 找到表头行：同时含"时间/日期"与"金额"关键词的行（跳过微信/支付宝前置说明）
        var headerIdx = -1
        var cols: Map<String, Int>? = null
        for (i in rows.indices.take(30)) {
            val c = findColumns(rows[i])
            if (c.getValue("time") >= 0 && c.getValue("amount") >= 0) {
                headerIdx = i; cols = c; break
            }
        }
        if (headerIdx < 0 || cols == null) return parseHeaderless(rows)

        val platform = detectPlatform(rows[headerIdx])
        val records = mutableListOf<UniRecord>()
        val errorDetails = mutableListOf<ParseError>()
        var skipped = 0
        for (i in headerIdx + 1 until rows.size) {
            val row = rows[i]
            // 跳过完全空白行，不计入异常
            if (row.all { it.isBlank() }) continue
            when (val r = parseRow(row, cols)) {
                is RowResult.Skip -> skipped++
                is RowResult.Error -> errorDetails.add(
                    ParseError(i + 1, r.reason, row.joinToString(", ").take(120))
                )
                is RowResult.Ok -> records.add(r.record)
            }
        }
        return ParseResult(records, platform, skipped, errorDetails.size, errorDetails = errorDetails)
    }

    private sealed class RowResult {
        data class Ok(val record: UniRecord) : RowResult()
        object Skip : RowResult()
        data class Error(val reason: String) : RowResult()
    }

    private fun parseRow(row: List<String>, cols: Map<String, Int>): RowResult {
        fun cell(key: String): String {
            val i = cols.getValue(key)
            return if (i >= 0 && i < row.size) row[i].trim() else ""
        }
        val typeRaw = cell("type")
        val amountRaw = cell("amount")
        val info = parseType(typeRaw, amountRaw)
        if (info.skip) return RowResult.Skip

        val amount = parseAmount(amountRaw)?.let { abs(it) }
            ?: return RowResult.Error("金额无法识别：「${amountRaw.take(24)}」")
        // 0 元账单视为无效（与源账本有效性判定一致）
        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
            return RowResult.Error("金额无效：「${amountRaw.take(24)}」")
        }
        val timeRaw = cell("time")
        val timestamp = parseDate(timeRaw) ?: return RowResult.Error("日期无法识别：「${timeRaw.take(24)}」")

        val catRaw = cell("cat")
        var category = catRaw.ifBlank { defaultCategory(info.type) }
        var sub = cell("sub")
        // 独立二级列若与一级列文本相同（表头误判同列导致），视为无效，避免重复建同名二级分类。
        if (sub.equals(category, ignoreCase = true)) sub = ""
        // 无独立二级列时，尝试从一级分类文本中拆分复合分类（如「餐饮/早餐」「交通-地铁」）
        if (sub.isBlank()) {
            splitCompoundCategory(category)?.let { (parent, child) ->
                category = parent
                sub = child
            }
        }
        return RowResult.Ok(
            UniRecord(
                amount = amount,
                type = info.type,
                timestamp = timestamp,
                category = category,
                subCategory = sub,
                account = cell("account"),
                note = cell("note")
            )
        )
    }

    /**
     * 把「餐饮/早餐」「交通-地铁」「购物 > 服饰」这类单列复合分类拆成一级/二级。
     * 只在两侧都非空时拆分，避免误伤含分隔符的普通分类名。
     */
    private fun splitCompoundCategory(raw: String): Pair<String, String>? {
        val s = raw.trim()
        // 常见层级分隔符：/ ／ > 》 › · ｜ \ — 、全角冒号，以及两侧带空白的半角 - 。
        // 不带空白的半角连字符单独处理，避免误伤「信用卡-还款」这类正常词；这里统一按层级拆。
        val parts = s.split(Regex("\\s*(?:/|／|>|》|›|·|•|｜|\\\\|—|－|-|：|:|、|,)\\s*"))
            .map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size >= 2) parts[0] to parts.drop(1).joinToString("·") else null
    }

    private data class TypeInfo(val type: Int, val skip: Boolean = false)

    /** 收支类型：文字优先，其次金额正负号推断；默认支出。 */
    private fun parseType(raw: String, amountRaw: String): TypeInfo {
        val s = normalize(raw)
        if (s.isNotBlank()) {
            if (listOf("转账", "还款", "借入", "借出", "债务", "投资", "理财通", "不计收支")
                    .any { s.contains(it) }) return TypeInfo(0, skip = true)
            if (listOf("收入", "收款", "入账", "转入", "income", "退款", "报销")
                    .any { s.contains(it) }) return TypeInfo(1)
            if (listOf("支出", "付款", "消费", "出账", "expense")
                    .any { s.contains(it) }) return TypeInfo(0)
            when (s) {
                "收", "进", "in", "+" -> return TypeInfo(1)
                "支", "出", "out", "-" -> return TypeInfo(0)
            }
        }
        // 金额符号：负=支出，正=收入（喵喵记账等金额带符号的应用）
        val a = amountRaw.replace(Regex("[¥￥$,\\s]"), "")
        if (a.startsWith("-") || (a.startsWith("(") && a.endsWith(")"))) return TypeInfo(0)
        if (a.startsWith("+")) return TypeInfo(1)
        return TypeInfo(0) // 默认支出
    }

    private fun defaultCategory(type: Int) = if (type == 1) "其他收入" else "其他"

    /** 无表头时兼容极简格式：日期,类型,金额,分类,备注 */
    private fun parseHeaderless(rows: List<List<String>>): ParseResult {
        val records = mutableListOf<UniRecord>()
        val errors = mutableListOf<ParseError>()
        rows.forEachIndexed { idx, r ->
            if (r.size < 3) {
                errors.add(ParseError(idx + 1, "列数不足（至少需要 日期,类型,金额 三列）", r.joinToString(", ").take(120)))
                return@forEachIndexed
            }
            val amount = parseAmount(r[2])?.let { abs(it) }
            val ts = parseDate(r[0])
            if (amount == null || amount <= 0 || ts == null) {
                errors.add(ParseError(idx + 1,
                    if (ts == null) "日期无法识别：「${r[0].take(24)}」" else "金额无效：「${r[2].take(24)}」",
                    r.joinToString(", ").take(120)))
                return@forEachIndexed
            }
            val info = parseType(r.getOrNull(1) ?: "", r[2])
            if (info.skip) return@forEachIndexed
            var category = r.getOrNull(3)?.ifBlank { defaultCategory(info.type) } ?: defaultCategory(info.type)
            var sub = ""
            splitCompoundCategory(category)?.let { (parent, child) -> category = parent; sub = child }
            records.add(
                UniRecord(
                    amount, info.type, ts, category, sub, "", r.getOrNull(4) ?: ""
                )
            )
        }
        return ParseResult(records, "通用格式", errors = errors.size,
            recognized = records.isNotEmpty(), errorDetails = errors)
    }

    private fun detectPlatform(header: List<String>): String {
        val joined = header.joinToString(",") { normalize(it) }
        return when {
            joined.contains("交易单号") || joined.contains("微信支付账单") -> "微信支付"
            joined.contains("商家订单号") || joined.contains("交易创建时间") -> "支付宝"
            joined.contains("记账者") || joined.contains("账单标记") -> "钱迹"
            joined.contains("交易记录号") -> "随手记"
            joined.contains("一级分类") && joined.contains("账户1") -> "钱迹模板"
            else -> "通用格式"
        }
    }

    /** 金额解析：去 ¥ ￥ $ , 空格 元；括号负数；允许正负号；兼容全角数字/符号与人民币后缀 */
    fun parseAmount(raw: String): Double? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        s = buildString(s.length) {
            for (ch in s) append(when (ch) {
                in '０'..'９' -> '0' + (ch - '０')
                '．' -> '.'; '，' -> ','; '－', '−', '—' -> '-'; '＋' -> '+'; '（' -> '('; '）' -> ')'
                '　' -> ' '
                else -> ch
            })
        }
        var negative = false
        if (s.startsWith("(") && s.endsWith(")")) { negative = true; s = s.substring(1, s.length - 1) }
        s = s.replace(Regex("(?i)\\s*(元整|元|块|圆|人民币|RMB|CNY)\\s*$"), "")
        s = s.replace(Regex("[¥￥$,\\s]"), "")
        val v = s.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return if (negative) -abs(v) else v
    }

    // ---------- 日期解析 ----------

    private val DATE_FORMATS = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd",
        "yyyy-M-d H:mm:ss", "yyyy-M-d H:mm", "yyyy-M-d",
        "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd",
        "yyyy/M/d H:mm:ss", "yyyy/M/d H:mm", "yyyy/M/d",
        "yyyy.M.d H:mm:ss", "yyyy.M.d H:mm", "yyyy.M.d",
        "yyyy.MM.dd HH:mm:ss", "yyyy.MM.dd HH:mm", "yyyy.MM.dd",
        "yyyy年M月d日 HH:mm:ss", "yyyy年M月d日 HH:mm", "yyyy年M月d日",
        "M/d/yyyy HH:mm:ss", "M/d/yyyy HH:mm", "M/d/yyyy",
        "M/d/yyyy H:mm:ss", "M/d/yyyy H:mm",
        "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy",
        "yyyyMMdd HH:mm:ss", "yyyyMMddHHmmss", "yyyyMMdd"
    ).map { f -> SimpleDateFormat(f, Locale.CHINA).apply { isLenient = false; timeZone = TimeZone.getDefault() } }

    /** 日期文本归一化：全角转半角、ISO 'T' 与时区、中文年月日、上午/下午换算 24 小时制 */
    private fun normalizeDateText(raw: String): String {
        var s = raw.trim()
        s = buildString(s.length) {
            for (ch in s) append(when (ch) {
                in '０'..'９' -> '0' + (ch - '０')
                '：' -> ':'; '／' -> '/'; '－' -> '-'; '　' -> ' '
                else -> ch
            })
        }
        s = s.replace('T', ' ')
        s = s.replace(Regex("(?i)\\s*(UTC|Z|[+-]\\d{2}:?\\d{2})$"), "")
        s = s.replace(Regex("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*[日号]?"), "$1-$2-$3")
        val pm = s.contains("下午") || s.contains("晚上") || s.contains("傍晚")
        val am = s.contains("上午") || s.contains("凌晨") || s.contains("早上")
        if (pm || am) {
            s = s.replace(Regex("下午|晚上|傍晚|上午|凌晨|早上"), "").trim()
            val m = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})").find(s)
            if (m != null) {
                val h = m.groupValues[1].toIntOrNull() ?: 0
                val nh = when {
                    pm && h < 12 -> h + 12
                    am && h == 12 -> 0
                    else -> h
                }
                s = s.replaceRange(m.range, "$nh:${m.groupValues[2]}")
            }
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    fun parseDate(raw: String): Long? {
        val s0 = raw.trim().ifEmpty { return null }
        // 纯数字：先尝试紧凑日期（yyyyMMdd / yyyyMMddHHmmss，避免被当成时间戳），
        // 再按毫秒(13位) / 秒(10位) / Excel 序列号(<=5位) 处理
        if (s0.matches(Regex("\\d+"))) {
            val n = s0.toLongOrNull() ?: return null
            if (s0.length == 8 || s0.length == 14) {
                val compact = s0.substring(0, 8)
                if (compact.matches(Regex("(19|20)\\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])"))) {
                    val fmt = SimpleDateFormat(
                        if (s0.length == 14) "yyyyMMddHHmmss" else "yyyyMMdd",
                        Locale.CHINA
                    ).apply { isLenient = false; timeZone = TimeZone.getDefault() }
                    runCatching { fmt.parse(s0)?.time }.getOrNull()?.let { return it }
                }
            }
            return when {
                n >= 1_000_000_000_000L -> n
                n >= 1_000_000_000L -> n * 1000
                n in 1..80000 -> excelSerialToMillis(n.toDouble())
                else -> null
            }
        }
        if (s0.matches(Regex("\\d+\\.\\d+"))) {
            val d = s0.toDouble()
            if (d in 1.0..80000.0) return excelSerialToMillis(d)
        }
        val cleaned = normalizeDateText(s0)
        for (fmt in DATE_FORMATS) {
            synchronized(fmt) {
                runCatching { fmt.parse(cleaned)?.time }.getOrNull()?.let { return it }
            }
        }
        // 兜底：正则提取「年-月-日 [时:分[:秒]]」直接构造时间（如 2024-1-5 15:30:12.000 / 多余后缀）
        val m = Regex("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?:[ ,]+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?")
            .find(cleaned)
        if (m != null) {
            runCatching {
                val y = m.groupValues[1].toInt()
                val mo = m.groupValues[2].toInt()
                val d = m.groupValues[3].toInt()
                val h = m.groupValues[4].toIntOrNull() ?: 0
                val mi = m.groupValues[5].toIntOrNull() ?: 0
                val sec = m.groupValues[6].toIntOrNull() ?: 0
                val ldt = java.time.LocalDateTime.of(y, mo, d, h, mi, sec)
                ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun excelSerialToMillis(serial: Double): Long {
        val base = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).apply { timeZone = TimeZone.getDefault() }
            .parse("1899-12-30")!!.time
        return base + (serial * 86_400_000).toLong()
    }

    // ---------- 导出 ----------

    private val EXPORT_TIME_FMT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)

    /**
     * 构造导出的二维表格（首行为表头）。EXCEL 与 CSV 共用，保证字段一致。
     */
    private fun buildTable(
        records: List<RecordEntity>,
        categories: List<Category>,
        format: ExportFormat,
        accounts: List<AccountEntity> = emptyList()
    ): List<List<String>> {
        val catMap = categories.associateBy { it.id }
        val accMap = accounts.associateBy { it.id }
        fun accName(r: RecordEntity): String = accMap[r.accountId]?.name.orEmpty()
        fun names(r: RecordEntity): Pair<String, String> {
            val c = catMap[r.categoryId] ?: return "其他" to ""
            return if (c.parentId != 0L) {
                (categories.find { it.id == c.parentId }?.name ?: "其他") to c.name
            } else c.name to ""
        }
        val table = mutableListOf<List<String>>()
        when (format) {
            ExportFormat.QIANJI -> {
                table.add(listOf("时间", "分类", "二级分类", "类型", "金额", "账户1", "账户2", "备注", "账单图片", "账单标记", "手续费", "优惠券", "标签"))
                records.forEach { r ->
                    val time = synchronized(EXPORT_TIME_FMT) { EXPORT_TIME_FMT.format(java.util.Date(r.timestamp)) }
                    val (c1, c2) = names(r)
                    table.add(listOf(
                        time, c1, c2, if (r.type == 0) "支出" else "收入",
                        "%.2f".format(Locale.ROOT, r.amount), accName(r), "", r.note,
                        "", "", "", "", r.tags
                    ))
                }
            }
            ExportFormat.SIMPLE, ExportFormat.EXCEL -> {
                table.add(listOf("日期", "类型", "金额", "分类", "二级分类", "收支账户", "标签", "备注"))
                records.forEach { r ->
                    val time = synchronized(EXPORT_TIME_FMT) { EXPORT_TIME_FMT.format(java.util.Date(r.timestamp)) }
                    val (c1, c2) = names(r)
                    table.add(listOf(
                        time, if (r.type == 0) "支出" else "收入",
                        "%.2f".format(Locale.ROOT, r.amount), c1, c2,
                        accName(r), r.tags, r.note
                    ))
                }
            }
        }
        return table
    }

    /** 导出为 CSV 文本（UTF-8 BOM，Excel 双击中文不乱码）。 */
    fun serialize(
        records: List<RecordEntity>, categories: List<Category>, format: ExportFormat,
        accounts: List<AccountEntity> = emptyList()
    ): String {
        val table = buildTable(records, categories, format, accounts)
        val sb = StringBuilder()
        table.forEach { cells ->
            sb.append(cells.joinToString(",") { CsvUtil.escape(it) }).append('\n')
        }
        return "\uFEFF" + sb.toString()
    }

    /** 导出为 Excel（xlsx）字节：可被 Excel/WPS 及各记账应用打开导入。 */
    fun serializeExcel(
        records: List<RecordEntity>, categories: List<Category>,
        accounts: List<AccountEntity> = emptyList()
    ): ByteArray {
        return XlsxUtil.build(buildTable(records, categories, ExportFormat.SIMPLE, accounts))
    }
}
