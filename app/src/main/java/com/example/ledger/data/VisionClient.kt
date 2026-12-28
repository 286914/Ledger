package com.example.ledger.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 识图记账客户端：把小票/账单截图压缩后发给 OpenAI 兼容的视觉大模型，
 * 让模型返回结构化 JSON，再解析成 [RecognizedBill] 草稿。
 *
 * 零新增依赖：HttpURLConnection + org.json（Android 内置）。
 */
object VisionClient {

    class VisionException(message: String) : Exception(message)

    private const val CONNECT_TIMEOUT = 20_000
    private const val READ_TIMEOUT = 60_000
    private const val MAX_IMAGE_EDGE = 1280     // 压缩后最长边，控制 token 与流量
    private const val JPEG_QUALITY = 75

    /** 压缩图片（最长边限制 + JPEG 质量），返回 base64（不含 data: 前缀） */
    private fun encodeBitmap(bitmap: Bitmap): String {
        val w = bitmap.width
        val h = bitmap.height
        val scale = if (maxOf(w, h) > MAX_IMAGE_EDGE) MAX_IMAGE_EDGE.toFloat() / maxOf(w, h) else 1f
        val targetW = maxOf(1, (w * scale).toInt())
        val targetH = maxOf(1, (h * scale).toInt())
        val resized = if (scale != 1f) Bitmap.createScaledBitmap(bitmap, targetW, targetH, true) else bitmap
        val out = ByteArrayOutputStream()
        resized.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (resized !== bitmap) resized.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** 把本地一/二级分类拼进提示词，让模型优先命中已有的二级分类名 */
    private fun categoryHint(cats: List<Category>): String {
        if (cats.isEmpty()) return "支出：餐饮、交通、购物、居住、娱乐、医疗、其他；收入：工资、兼职、理财、其他收入"
        fun line(type: Int): String = cats.filter { it.type == type && it.parentId == 0L }
            .joinToString("；") { p ->
                val kids = cats.filter { it.parentId == p.id }.map { it.name }
                if (kids.isEmpty()) p.name else "${p.name}（可细分：${kids.joinToString("、")}）"
            }
        return "支出：${line(0)}；收入：${line(1)}"
    }

    /** 识图与文本识别共用的抽取规则，避免两边内置要求不一致 */
    private val commonRules = """
- 金额只取实际支付/到账金额的正数数值（带 ¥ 或负号如 -68.50、¥128.00 也取正数），不要填找零、折扣前价格、余额、订单号或其它小字数字。
- merchant 只填商户/公司/店铺名或交易对象，去掉「外卖」「配送」「到店自取」等前缀业务标签；店名带括号分店时必须完整保留「主体店名（分店名）」，绝不能只取括号内的分店/商场名。例如图片写「外卖 肉满满烤肉拌饭（泗州吾悦店）」，merchant 应填「肉满满烤肉拌饭（泗州吾悦店）」，而不是「泗州吾悦店」。
- 商品名称或服务名称一律填 goodsDesc，照抄原文，不要把商品名写进 merchant，也不要把商户名写进 goodsDesc。没有商品说明行时 goodsDesc 填 null。
- category 只能从本地分类里选一个名称，有贴切的二级分类时优先填二级分类名；拿不准就填「其他」，不要自造分类名。
- 日期与时间一律取【付款时间/支付时间】，不要用【下单时间】【创建时间】【订单时间】【交易创建时间】。
- time 原样照抄付款时刻，带秒就照抄带秒（如 11:12:55），程序会自动取「时:分」；切勿把秒数当成分钟（11:12:55 绝不能写成 11:55）。中文「下午2:30」照抄 14:30 即可。
- 只输出 JSON 对象本身，不要解释文字、不要 markdown 代码块。
""".trimIndent()

    private fun buildPrompt(cats: List<Category> = emptyList()): String = """
你是记账助手。请仔细识别这张小票/支付截图/账单图片，提取关键信息，只输出一个 JSON 对象。

JSON 字段如下：
{
  "type": "expense 或 income（支出=expense，收入=income）",
  "amount": 数字（只填实际支付/到账金额的数值，如 68.5；识别不出填 null）,
  "merchant": "商户名称或交易对象；带括号分店时保留完整「主体店名（分店名）」，去掉「外卖」等前缀标签",
  "goodsDesc": "商品说明/商品名称，照抄【商品说明】那一行的原文（如 30天水晶大礼包、会员月卡）；没有这一行填 null",
  "category": "只能从本地分类里选一个名称，有贴切的二级分类时优先填二级分类名。${categoryHint(cats)}",
  "date": "付款/支付日期，格式 yyyy-MM-dd；识别不出填 null",
  "time": "付款/支付时刻，照抄图片上【付款时间】那一行的原文时刻，例如图片写 11:12:55 就填 11:12:55，写 14:30 就填 14:30；识别不出填 null"
}

注意：
$commonRules
""".trimIndent()

    /** 纯文本账单描述识别提示词 */
    private fun buildTextPrompt(text: String, cats: List<Category> = emptyList()): String = """
你是记账助手。下面是一段用户输入的账单描述文字（可能来自支付通知、聊天记录、小票文字或随手记录）。
请提取关键信息，只输出一个 JSON 对象。

JSON 字段如下：
{
  "type": "expense 或 income（支出=expense，收入=income）",
  "amount": 数字（只填实际支付/到账金额的数值，如 68.5；识别不出填 null）,
  "merchant": "商户名称或交易对象；带括号分店时保留完整「主体店名（分店名）」，去掉「外卖」等前缀标签",
  "goodsDesc": "商品说明/商品名称，照抄文字里【商品说明】或商品名称的原文（如 30天水晶大礼包、会员月卡）；没有填 null",
  "category": "只能从本地分类里选一个名称，有贴切的二级分类时优先填二级分类名。${categoryHint(cats)}",
  "date": "付款/支付日期，格式 yyyy-MM-dd；识别不出填 null",
  "time": "付款/支付时刻，照抄文字里【付款时间】的原始时刻，例如 11:12:55 就填 11:12:55，14:30 就填 14:30；识别不出填 null"
}

注意：
$commonRules
- "昨天""今天"等相对日期请按当前日期换算成具体 yyyy-MM-dd；若文字同时出现多个时间，优先取带「付款/支付/已支付」字样的那个。

账单描述：$text
""".trimIndent()

    /** 识别一段账单描述文字，返回账单草稿。使用独立的文本识别配置。 */
    suspend fun recognizeText(
        cfg: TextVisionConfig,
        text: String,
        cats: List<Category> = emptyList()
    ): RecognizedBill =
        withContext(Dispatchers.IO) {
            try {
                if (cfg.apiKey.isBlank()) throw VisionException("请先到 设置 → AI 识别设置 → 文本识别 填写 API Key")
                if (text.isBlank()) throw VisionException("请输入账单描述文字")
                val prompt = buildTextPrompt(text, cats)
                val messages = JSONArray()
                messages.put(JSONObject().put("role", "user").put("content", prompt))
                val body = JSONObject()
                    .put("model", cfg.model)
                    .put("messages", messages)
                    .put("temperature", 0.0)
                    .put("max_tokens", 512)
                body.put("response_format", JSONObject().put("type", "json_object"))
                val respText = post(cfg.endpoint(), cfg.apiKey, body.toString())
                parseResult(respText)
            } catch (e: VisionException) {
                throw e
            } catch (e: Exception) {
                throw VisionException(mapError(e))
            }
        }

    /** 识别图片，返回账单草稿。使用识图配置。所有异常映射成中文 VisionException。 */
    suspend fun recognize(
        cfg: VisionConfig,
        bitmap: Bitmap,
        cats: List<Category> = emptyList()
    ): RecognizedBill =
        withContext(Dispatchers.IO) {
            try {
                if (cfg.apiKey.isBlank()) throw VisionException("请先到 设置 → AI 识别设置 → 识图 填写 API Key")
                val b64 = encodeBitmap(bitmap)
                val prompt = buildPrompt(cats)

                val messages = JSONArray()
                val userContent = JSONArray()
                userContent.put(JSONObject().put("type", "text").put("text", prompt))
                val imageUrl = JSONObject().put("url", "data:image/jpeg;base64,$b64")
                userContent.put(JSONObject().put("type", "image_url").put("image_url", imageUrl))
                messages.put(JSONObject().put("role", "user").put("content", userContent))

                val body = JSONObject()
                    .put("model", cfg.model)
                    .put("messages", messages)
                    .put("temperature", 0.0)
                    .put("max_tokens", 512)
                // 要求返回 JSON 对象（多数兼容服务支持；不支持的会忽略，不影响解析）
                body.put("response_format", JSONObject().put("type", "json_object"))

                val text = post(cfg.endpoint(), cfg.apiKey, body.toString())
                parseResult(text)
            } catch (e: VisionException) {
                throw e
            } catch (e: Exception) {
                throw VisionException(mapError(e))
            }
        }

    private fun post(endpoint: String, apiKey: String, bodyJson: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")

            val os: OutputStream = conn.outputStream
            os.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                throw VisionException(httpError(code, text))
            }
            return text
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpError(code: Int, body: String): String {
        // 尽量把服务商返回的错误消息带出来
        val msg = runCatching {
            val obj = JSONObject(body)
            when {
                obj.has("error") -> {
                    val e = obj.get("error")
                    if (e is JSONObject) e.optString("message") else e.toString()
                }
                obj.has("message") -> obj.optString("message")
                else -> null
            }
        }.getOrNull()
        val detail = msg?.take(160)
        return when (code) {
            401, 403 -> "认证失败（$code）：请检查 API Key 是否正确、是否已开通该模型。${detail ?: ""}"
            404 -> "接口或模型不存在（404）：检查服务器地址和模型名。${detail ?: ""}"
            429 -> "请求过于频繁或免费额度已用完（429），稍后再试。${detail ?: ""}"
            in 500..599 -> "服务商暂时不可用（$code），稍后再试。${detail ?: ""}"
            else -> "请求失败（$code）。${detail ?: ""}"
        }
    }

    /** 从 chat/completions 响应里取 choices[0].message.content，再解析业务 JSON */
    private fun parseResult(response: String): RecognizedBill {
        val root = JSONObject(response)
        val choices = root.optJSONArray("choices")
            ?: throw VisionException("识别服务返回格式异常（无 choices）")
        if (choices.length() == 0) throw VisionException("识别服务未返回结果")
        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: throw VisionException("识别服务返回格式异常（无 message）")
        var content = message.optString("content", "")
        if (content.isBlank()) {
            // 部分推理模型把内容放在 reasoning_content 之外的字段，这里只取 content
            throw VisionException("识别服务返回内容为空")
        }
        // 去掉可能的代码块围栏
        content = content.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()

        val obj = try {
            JSONObject(content)
        } catch (ex: Exception) {
            // 若模型没按 JSON 返回，抓取其中的花括号片段再试
            val s = content.indexOf('{')
            val end = content.lastIndexOf('}')
            if (s >= 0 && end > s) JSONObject(content.substring(s, end + 1))
            else throw VisionException("无法解析识别结果：$content")
        }

        val type = when (obj.optString("type", "expense").trim().lowercase(Locale.ROOT)) {
            "income", "收入" -> 1
            else -> 0
        }
        val amount = runCatching { parseAmount(obj.get("amount")) }
            .getOrNull()?.takeIf { it > 0 && it < 1_000_000_000 }

        val dateMillis = parseDateTime(obj.optString("date", ""), obj.optString("time", ""))

        return RecognizedBill(
            type = type,
            amount = amount,
            merchant = obj.optString("merchant", "").take(60),
            goodsDesc = obj.optString("goodsDesc", "").take(60),
            categoryName = obj.optString("category", "").take(20),
            dateMillis = dateMillis
        )
    }

    /**
     * 解析模型返回的金额，兼容数字与各种字符串写法：
     * -68.50 / ¥128.00 / ￥1,234.5 / 支出¥68.5 / 68.5元 / 68.5 等。
     * 负号一律取绝对值（支付宝支出金额常带负号）。
     */
    private fun parseAmount(value: Any?): Double? {
        if (value == null) return null
        if (value is Number) return value.toDouble().let { if (it < 0) kotlin.math.abs(it) else it }
        val raw = value.toString().trim()
        if (raw.isEmpty()) return null
        // 全角符号归一、去币种符号/千分位/空格/中文单位
        val cleaned = raw
            .replace('￥', '¥').replace('－', '-').replace('。', '.')
            .replace("¥", "").replace("元", "").replace(",", "").replace("，", "")
            .replace(" ", "").replace("支出", "").replace("收入", "")
            .replace("支付", "").replace("付款", "")
        val match = Regex("-?\\d+(?:\\.\\d+)?").find(cleaned) ?: return null
        val v = match.value.toDoubleOrNull() ?: return null
        return if (v < 0) kotlin.math.abs(v) else v
    }

    /** 解析模型返回的时间为 HH:mm（24 小时制）；兼容 14:30:25 / 9:05 / 下午2:30 / 14点30分 等写法 */
    private fun normalizeTime(raw: String): String? {
        var t = raw.trim()
        if (t.isBlank()) return null
        // 中文时段：下午/晚上 -> +12（12 点除外）
        var pm = false
        if (Regex("下午|晚上|傍晚|PM|pm").containsMatchIn(t)) { pm = true }
        // 提取「时:分」或「时点/时 分」
        val m = Regex("(\\d{1,2})\\s*[:：点时]\\s*(\\d{1,2})").find(t)
            ?: Regex("(\\d{1,2})\\s*[:：]\\s*(\\d{2})").find(t)
            ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        if (pm && hour < 12) hour += 12
        return "%02d:%02d".format(Locale.CHINA, hour, minute)
    }

    private fun parseDateTime(date: String, time: String): Long? {
        if (date.isBlank()) return null
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getDefault()
            isLenient = false
        }
        // 日期里若内嵌了时间（如 2026-12-18 14:30:25），优先从中提取时分。
        // 模型有时会把带秒的时间误读成「时:秒」（如 11:12:55 填成 11:55），
        // 而 date 字段常照抄原文的完整时间，更可靠，所以 date 内嵌时间优先于 time 字段。
        val embedded = if (date.length > 10) normalizeTime(date.substring(10)) else null
        val t = embedded ?: normalizeTime(time) ?: "00:00"
        val dayPart = date.take(10)
        return runCatching { fmt.parse("$dayPart $t")?.time }.getOrNull()
    }

    private fun mapError(e: Throwable): String = when (e) {
        is java.net.SocketTimeoutException -> "连接超时：服务商 60 秒内未响应，检查网络后重试"
        is java.net.UnknownHostException -> "无法解析服务器域名，检查网络"
        is javax.net.ssl.SSLException -> "HTTPS 证书校验失败，检查手机系统时间是否正确"
        is java.net.ConnectException -> "连接被拒绝：服务器地址可能填错"
        is java.io.IOException -> "网络错误：${e.message ?: e.javaClass.simpleName}"
        else -> e.message ?: "识别失败"
    }
}
