package com.example.ledger.mcp

import android.util.Log
import com.example.ledger.data.AccountEntity
import com.example.ledger.data.AccountType
import com.example.ledger.data.Category
import com.example.ledger.data.CsvUtil
import com.example.ledger.data.DEFAULT_BOOK_ID
import com.example.ledger.data.ItemCategory
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.ItemStatus
import com.example.ledger.data.LedgerDao
import com.example.ledger.data.RecordEntity
import com.example.ledger.data.RecordSource
import com.example.ledger.data.ValidityType
import com.example.ledger.data.ValidityUnit
import com.example.ledger.data.dailyCost
import com.example.ledger.data.expiryInfo
import com.example.ledger.ui.buildStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 轻量 MCP（Model Context Protocol）服务端，零第三方依赖。
 *
 * 传输：Streamable HTTP（单端点 POST /mcp，JSON-RPC 2.0，直接返回 application/json）。
 * 鉴权：配置 token 时要求 Authorization: Bearer <token> 或 X-MCP-Token。
 * 能力：把记账 App 的账单/分类/统计/CSV 备份暴露成 MCP tools，供 WorkBuddy、Claude 等调用。
 */
class McpServer(
    private val dao: LedgerDao,
    private val configProvider: () -> McpConfig,
    private val defaultAccountIdProvider: () -> Long = { 0L }
) {
    companion object {
        private const val TAG = "McpServer"
        private const val PROTOCOL_VERSION = "2025-03-26"
        private const val SERVER_NAME = "ledger-mcp"
        private const val SERVER_VERSION = "1.0.0"
    }

    @Volatile
    private var running = false
    // Streamable HTTP 会话 ID 必须在整个会话中保持稳定；
    // 之前每次响应都生成新 ID，部分客户端（如超级小爱）会反复初始化，表现为“乱扯”。
    @Volatile
    private var sessionId: String? = null
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val zone = ZoneId.systemDefault()

    fun start() {
        if (running) return
        val port = configProvider().port
        try {
            // 绑定所有网卡，允许局域网内的 AI 客户端访问
            serverSocket = ServerSocket(port, 16, InetAddress.getByName("0.0.0.0"))
            serverSocket?.soTimeout = 1000
            running = true
            McpRuntime.running.value = true
            McpRuntime.boundPort = port
            McpRuntime.lastError = ""
            Log.i(TAG, "MCP server started on 0.0.0.0:$port")
            // 关键：accept 循环必须跑在后台线程，不能阻塞调用方（Service 主线程）
            acceptThread = Thread({ acceptLoop() }, "mcp-accept").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            running = false
            McpRuntime.running.value = false
            McpRuntime.lastError = "端口 $port 启动失败：${e.message}"
            Log.e(TAG, "start failed", e)
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        try { acceptThread?.interrupt() } catch (_: Exception) {}
        acceptThread = null
        sessionId = null
        McpRuntime.running.value = false
        Log.i(TAG, "MCP server stopped")
    }

    fun isRunning() = running

    private fun acceptLoop() {
        while (running) {
            try {
                val client = serverSocket?.accept() ?: break
                Thread({ handleClient(client) }, "mcp-client-${client.port}").apply { isDaemon = true }.start()
            } catch (_: SocketTimeoutException) {
                // accept 超时，继续循环检查 running
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    // ---------------- HTTP 层 ----------------

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].split("?")[0]

            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase(Locale.ROOT)] =
                    line.substring(idx + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = ByteArray(length.coerceAtMost(10 * 1024 * 1024))
            var read = 0
            while (read < bodyBytes.size) {
                val n = input.read(bodyBytes, read, bodyBytes.size - read)
                if (n < 0) break
                read += n
            }
            val body = String(bodyBytes, 0, read, Charsets.UTF_8)

            when {
                method.equals("OPTIONS", true) -> writeResponse(output, 204, "", "application/json")

                method.equals("GET", true) && path == "/health" ->
                    writeResponse(
                        output, 200,
                        JSONObject().put("status", "ok").put("service", SERVER_NAME).toString(),
                        "application/json"
                    )

                method.equals("GET", true) && path == "/mcp" ->
                    // Streamable HTTP 的 GET 用于服务端推送流；本实现不主动推送，返回 405
                    writeResponse(output, 405, "", "application/json")

                method.equals("POST", true) && path == "/mcp" -> handlePost(output, body, headers)

                else -> writeResponse(
                    output, 404,
                    JSONObject().put("error", "not found").toString(),
                    "application/json"
                )
            }
            output.flush()
        } catch (e: Exception) {
            Log.w(TAG, "handleClient: ${e.message}")
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun handlePost(output: OutputStream, body: String, headers: Map<String, String>) {
        // token 鉴权
        val expectedToken = configProvider().token
        if (expectedToken.isNotBlank()) {
            val auth = headers["authorization"] ?: ""
            val supplied = auth.removePrefix("Bearer ").removePrefix("bearer ").trim()
                .ifBlank { headers["x-mcp-token"] ?: "" }
            if (supplied != expectedToken.trim()) {
                val resp = jsonRpcError(null, -32001, "Unauthorized: token 不匹配")
                writeResponse(output, 401, resp, "application/json")
                return
            }
        }

        val request = try {
            JSONObject(body)
        } catch (e: Exception) {
            writeResponse(output, 400, jsonRpcError(null, -32700, "Parse error: ${e.message}"), "application/json")
            return
        }

        val requestMethod = request.optString("method", "")
        if (requestMethod == "initialize") {
            // 只有初始化时创建一次会话，后续所有响应复用同一个 ID。
            if (sessionId == null) sessionId = "ledger-${System.currentTimeMillis()}"
        }
        val extraHeaders = mutableMapOf<String, String>()
        sessionId?.let { extraHeaders["Mcp-Session-Id"] = it }
        val response = try {
            handleJsonRpc(request)
        } catch (e: Exception) {
            jsonRpcError(request.opt("id"), -32603, "Internal error: ${e.message}")
        }

        if (response == null) {
            // 纯通知，无响应体（Streamable HTTP 规范：202 Accepted）
            writeResponse(output, 202, "", "application/json", extraHeaders)
        } else {
            writeResponse(output, 200, response, "application/json", extraHeaders)
        }
    }

    private fun writeResponse(
        output: OutputStream,
        code: Int,
        body: String,
        contentType: String,
        extra: Map<String, String> = emptyMap()
    ) {
        val reason = when (code) {
            200 -> "OK"; 202 -> "Accepted"; 204 -> "No Content"
            400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"
            405 -> "Method Not Allowed"; else -> "OK"
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: $contentType; charset=utf-8\r\n")
        sb.append("Content-Length: ${bytes.size}\r\n")
        sb.append("Connection: close\r\n")
        // CORS，便于基于 Web 的 MCP 客户端调试
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
        sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, X-MCP-Token, Mcp-Session-Id, Accept\r\n")
        extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) output.write(bytes)
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    // ---------------- JSON-RPC 层 ----------------

    private fun handleJsonRpc(req: JSONObject): String? {
        val jsonrpc = req.optString("jsonrpc", "")
        if (jsonrpc != "2.0") return jsonRpcError(req.opt("id"), -32600, "Invalid Request: jsonrpc must be 2.0")
        val id = req.opt("id")
        val method = req.optString("method", "")
        val params = req.optJSONObject("params") ?: JSONObject()

        // 通知（无 id）不返回响应
        if (id == null) {
            when (method) {
                "notifications/initialized", "notifications/cancelled" -> return null
                else -> return null // 未知通知也忽略
            }
        }

        val result = when (method) {
            "initialize" -> handleInitialize(params)
            "ping" -> JSONObject()
            "tools/list" -> JSONObject().put("tools", listTools())
            "tools/call" -> handleToolCall(params)
            "resources/list" -> JSONObject().put("resources", JSONArray())
            "prompts/list" -> JSONObject().put("prompts", JSONArray())
            "logging/setLevel" -> JSONObject()
            else -> return jsonRpcError(id, -32601, "Method not found: $method")
        }
        return JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)
            .toString()
    }

    private fun handleInitialize(params: JSONObject): JSONObject {
        val clientVersion = params.optString("protocolVersion", PROTOCOL_VERSION)
        Log.i(TAG, "initialize protocolVersion=$clientVersion")
        // 始终声明服务端实际支持的版本，不要原样回显客户端版本：
        // 回显旧版本会让客户端按 HTTP+SSE 等旧语义访问，导致工具调用失败或模型开始凭空回答。
        return JSONObject()
            .put("protocolVersion", PROTOCOL_VERSION)
            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
            .put("serverInfo", JSONObject().put("name", SERVER_NAME).put("version", SERVER_VERSION))
            .put(
                "instructions",
                "这是本机记账本的数据服务。回答账单、消费、支出、收入、统计、物品、记物等问题时，必须先调用对应工具，" +
                    "并以工具返回的文字内容为唯一事实依据，禁止编造、猜测或使用示例数据。" +
                    "用户问“账单/消费记录/花了多少钱/最近支出”时用 list_records 或 query_bills；" +
                    "问“物品/东西/记物/买了什么”时用 list_items 或 query_items；" +
                    "问“本月统计/总收入/总支出”时用 get_stats；" +
                    "问“账户/资产/净资产/负债/余额”时用 list_accounts 或 get_assets。" +
                    "时间范围未说明时查询全部（不要默认只查最近几天）；需要限制时用 days 参数。" +
                    "金额单位均为人民币元。"
            )
    }

    private fun jsonRpcError(id: Any?, code: Int, message: String): String = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id ?: JSONObject.NULL)
        .put("error", JSONObject().put("code", code).put("message", message))
        .toString()

    // ---------------- Tools ----------------

    private fun prop(type: String, desc: String, enum: JSONArray? = null): JSONObject {
        val o = JSONObject().put("type", type).put("description", desc)
        if (enum != null) o.put("enum", enum)
        return o
    }

    private fun tool(name: String, desc: String, properties: JSONObject, required: JSONArray): JSONObject =
        JSONObject()
            .put("name", name)
            .put("description", desc)
            .put(
                "inputSchema",
                JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", required)
            )

    private fun listTools(): JSONArray {
        val typeEnum = JSONArray().put("expense").put("income")
        val periodEnum = JSONArray().put("month").put("year").put("all")
        return JSONArray()
            .put(
                tool(
                    "add_record", "添加一笔账单（收入或支出）",
                    JSONObject()
                        .put("amount", prop("number", "金额，正数，如 68.5"))
                        .put("type", prop("string", "类型：expense=支出，income=收入", typeEnum))
                        .put("category", prop("string", "分类名称，如 餐饮/交通/工资；不存在时会自动创建"))
                        .put("account", prop("string", "收支账户名称，如 支付宝/银行卡/信用卡；不填则用默认账户，不存在时会自动创建"))
                        .put("note", prop("string", "备注，可选"))
                        .put("excludeFromStats", prop("boolean", "不计入收支统计，可选，默认 false；仍计入账户余额"))
                        .put("excludeFromBudget", prop("boolean", "不计入月度预算，可选，默认 false"))
                        .put("date", prop("string", "日期时间，格式 yyyy-MM-dd 或 yyyy-MM-dd HH:mm；不填则用当前时间")),
                    JSONArray().put("amount").put("type").put("category")
                )
            )
            .put(
                tool(
                    "list_records", "查询账单/消费记录列表。用户问“查账单、最近花了多少钱、某笔消费、支出/收入记录”时必须调用本工具；不填 days 表示全部时间。返回真实账单文本，禁止自行编造。",
                    JSONObject()
                        .put("days", prop("integer", "最近 N 天，可选；不填表示全部"))
                        .put("type", prop("string", "类型过滤：expense/income，可选", typeEnum))
                        .put("limit", prop("integer", "最多返回条数，默认 30，最大 200")),
                    JSONArray()
                )
            )
            .put(
                tool(
                    "query_bills", "查询账单/消费记录的别名工具，效果同 list_records。语音助手不确定该用哪个查询工具时优先调用本工具。",
                    JSONObject()
                        .put("days", prop("integer", "最近 N 天，可选；不填表示全部"))
                        .put("type", prop("string", "类型过滤：expense=支出，income=收入，可选", typeEnum))
                        .put("limit", prop("integer", "最多返回条数，默认 30，最大 200")),
                    JSONArray()
                )
            )
            .put(
                tool(
                    "delete_record", "按 ID 删除一笔账单",
                    JSONObject().put("id", prop("integer", "账单 ID，可从 list_records 获取")),
                    JSONArray().put("id")
                )
            )
            .put(
                tool(
                    "get_stats", "查看收支统计（总收入、总支出、按分类汇总）",
                    JSONObject().put("period", prop("string", "统计周期：month=本月，year=今年，all=全部", periodEnum)),
                    JSONArray()
                )
            )
            .put(
                tool(
                    "list_accounts", "列出所有收支账户及当前余额（含资产与负债账户）",
                    JSONObject(), JSONArray()
                )
            )
            .put(
                tool(
                    "get_assets", "查看资产总览：总资产、总负债、净资产以及各账户余额",
                    JSONObject(), JSONArray()
                )
            )
            .put(
                tool(
                    "list_categories", "列出所有分类（含 ID、名称、类型）",
                    JSONObject(), JSONArray()
                )
            )
            .put(
                tool(
                    "add_category", "新增一个分类",
                    JSONObject()
                        .put("name", prop("string", "分类名称"))
                        .put("type", prop("string", "类型：expense/income", typeEnum)),
                    JSONArray().put("name").put("type")
                )
            )
            .put(
                tool(
                    "export_csv", "导出全部账单与分类为 CSV 文本",
                    JSONObject(), JSONArray()
                )
            )
            .put(
                tool(
                    "add_item", "添加一件物品到记物（可填价格、日期、分类、位置、数量、有效期等）",
                    JSONObject()
                        .put("name", prop("string", "物品名称，必填"))
                        .put("category", prop("string", "物品分类名称，如 数码电子/家具；不存在时会自动创建。可选"))
                        .put("price", prop("number", "购买价格，可选"))
                        .put("date", prop("string", "购买日期，格式 yyyy-MM-dd 或 yyyy-MM-dd HH:mm；可选"))
                        .put("location", prop("string", "存放位置，可选"))
                        .put("quantity", prop("integer", "数量，默认 1"))
                        .put("note", prop("string", "备注，可选"))
                        .put("validityType", prop("integer", "有效期类型：0无 1保质期(食品/药品) 2保修期(数码/家电) 3有效期至(会员/虚拟商品)，默认0"))
                        .put("validityAmount", prop("integer", "有效期数值：保质期/保修期的天数或数值N，配合 validityUnit；类型3不用"))
                        .put("validityUnit", prop("integer", "保修期单位：0天 1月 2年，默认0"))
                        .put("fixedDate", prop("string", "有效期至类型(3)的到期日期，格式 yyyy-MM-dd"))
                        .put("shelfLifeDays", prop("integer", "保质期天数（旧参数兼容，等价于类型1+天数），可选"))
                        .put("extraCost", prop("number", "额外费用（运费/保养费等），可选")),
                    JSONArray().put("name")
                )
            )
            .put(
                tool(
                    "list_items", "查询物品/记物列表。用户问“我有哪些物品、记录了什么、某个东西在哪、某分类下的物品”时必须调用本工具；返回真实物品文本，禁止自行编造。",
                    JSONObject()
                        .put("category", prop("string", "物品分类名称过滤，可选"))
                        .put("keyword", prop("string", "名称/备注关键字过滤，可选"))
                        .put("limit", prop("integer", "最多返回条数，默认 30，最大 200")),
                    JSONArray()
                )
            )
            .put(
                tool(
                    "query_items", "查询物品/记物列表的别名工具，效果同 list_items。语音助手不确定该用哪个查询工具时优先调用本工具。",
                    JSONObject()
                        .put("category", prop("string", "物品分类名称过滤，可选"))
                        .put("keyword", prop("string", "名称/备注关键字过滤，可选"))
                        .put("limit", prop("integer", "最多返回条数，默认 30，最大 200")),
                    JSONArray()
                )
            )
            .put(
                tool(
                    "delete_item", "按 ID 删除一件物品",
                    JSONObject().put("id", prop("integer", "物品 ID，可从 list_items 获取")),
                    JSONArray().put("id")
                )
            )
            .put(
                tool(
                    "list_item_categories", "列出所有物品分类（含 ID、名称、图标、上级分类）",
                    JSONObject(), JSONArray()
                )
            )
            .put(
                tool(
                    "add_item_category", "新增一个物品分类",
                    JSONObject()
                        .put("name", prop("string", "分类名称"))
                        .put("icon", prop("string", "分类图标 emoji，可选，默认 📦"))
                        .put("parentId", prop("integer", "上级分类 ID，0 表示一级分类，默认 0")),
                    JSONArray().put("name")
                )
            )
            .put(
                tool(
                    "delete_item_category", "按 ID 删除一个物品分类（分类下还有物品时不可删除）",
                    JSONObject().put("id", prop("integer", "物品分类 ID，可从 list_item_categories 获取")),
                    JSONArray().put("id")
                )
            )
    }

    private fun handleToolCall(params: JSONObject): JSONObject = runBlocking(Dispatchers.IO) {
        val name = params.optString("name", "")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        Log.i(TAG, "tools/call name=$name args=${args}")
        try {
            val text = when (name) {
                "add_record" -> toolAddRecord(args)
                "list_records", "query_bills" -> toolListRecords(args)
                "delete_record" -> toolDeleteRecord(args)
                "get_stats" -> toolGetStats(args)
                "list_accounts" -> toolListAccounts()
                "get_assets" -> toolGetAssets()
                "list_categories" -> toolListCategories()
                "add_category" -> toolAddCategory(args)
                "export_csv" -> toolExportCsv()
                "add_item" -> toolAddItem(args)
                "list_items", "query_items" -> toolListItems(args)
                "delete_item" -> toolDeleteItem(args)
                "list_item_categories" -> toolListItemCategories()
                "add_item_category" -> toolAddItemCategory(args)
                "delete_item_category" -> toolDeleteItemCategory(args)
                else -> return@runBlocking toolResult("未知工具：$name", isError = true)
            }
            toolResult(text, isError = false)
        } catch (e: Exception) {
            Log.w(TAG, "tool $name failed: ${e.message}")
            toolResult("工具执行失败：${e.message}", isError = true)
        }
    }

    private fun toolResult(text: String, isError: Boolean): JSONObject = JSONObject()
        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
        .put("isError", isError)

    // ---------------- 工具实现 ----------------

    private suspend fun toolAddRecord(args: JSONObject): String {
        val amount = args.optDouble("amount", Double.NaN)
        if (amount.isNaN() || amount <= 0 || amount > 1_000_000_000) throw IllegalArgumentException("金额无效")
        val type = when (args.optString("type", "expense").lowercase(Locale.ROOT)) {
            "income", "收入" -> 1
            else -> 0
        }
        val catName = args.optString("category", "").trim()
        if (catName.isBlank()) throw IllegalArgumentException("分类名称不能为空")
        val cats = dao.allCategoriesOnce()
        var cat = cats.firstOrNull { it.name == catName && it.type == type }
        if (cat == null) {
            val newId = dao.addCategory(
                Category(0, catName, type, "#9E9E9E", if (type == 0) "📦" else "🎁", false, cats.size)
            )
            cat = Category(newId, catName, type, "#9E9E9E", "", false, cats.size)
        }
        val timestamp = parseDate(args.optString("date", "")) ?: System.currentTimeMillis()
        val note = args.optString("note", "").take(120)
        val accountName = args.optString("account", "").trim()
        val accountId = resolveAccountId(accountName)
        val id = dao.addRecord(
            RecordEntity(
                id = 0, amount = amount, type = type, categoryId = cat.id, note = note,
                timestamp = timestamp, bookId = DEFAULT_BOOK_ID, source = RecordSource.MCP,
                accountId = accountId,
                excludeFromStats = args.optBoolean("excludeFromStats", false),
                excludeFromBudget = args.optBoolean("excludeFromBudget", false)
            )
        )
        val accText = dao.accountById(accountId)?.let { "，账户「${it.name}」" } ?: ""
        val excludeText = listOfNotNull(
            if (args.optBoolean("excludeFromStats", false)) "不计入收支" else null,
            if (args.optBoolean("excludeFromBudget", false)) "不计入预算" else null
        ).takeIf { it.isNotEmpty() }?.let { "，${it.joinToString("、")}" } ?: ""
        return "已添加账单 #$id：${if (type == 0) "支出" else "收入"} ¥${"%,.2f".format(Locale.CHINA, amount)}，分类「$catName」$accText$excludeText${if (note.isNotBlank()) "，备注：$note" else ""}，时间 ${fmt.format(Date(timestamp))}"
    }

    /** 按账户名查找或自动创建；未指定时使用默认账户（不存在则 0=未指定） */
    private suspend fun resolveAccountId(name: String): Long {
        val accounts = dao.allAccountsOnce()
        if (name.isBlank()) {
            val def = defaultAccountIdProvider()
            return accounts.firstOrNull { it.id == def }?.id ?: 0L
        }
        accounts.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        val t = AccountType.guess(name)
        return dao.addAccount(
            AccountEntity(
                name = name.take(40),
                type = t,
                kind = AccountType.guessKind(name),
                sortOrder = accounts.size
            )
        )
    }

    private suspend fun toolListRecords(args: JSONObject): String {
        val limit = args.optInt("limit", 30).coerceIn(1, 200)
        val typeFilter = when (args.optString("type", "").lowercase(Locale.ROOT)) {
            "expense" -> 0
            "income" -> 1
            else -> -1
        }
        val days = args.optInt("days", 0)
        val cutoff = if (days > 0) System.currentTimeMillis() - days * 86_400_000L else Long.MIN_VALUE
        val cats = dao.allCategoriesOnce()
        val accounts = dao.allAccountsOnce()
        val recs = dao.allRecordsOnce()
            .filter { it.timestamp >= cutoff }
            .filter { typeFilter == -1 || it.type == typeFilter }
            .sortedByDescending { it.timestamp }
            .take(limit)
        if (recs.isEmpty()) return "没有符合条件的账单。"
        val sb = StringBuilder("共找到 ${recs.size} 笔账单：\n")
        recs.forEach { r ->
            val catName = cats.find { it.id == r.categoryId }?.name ?: "已删除分类"
            val accName = accounts.firstOrNull { it.id == r.accountId }?.name?.let { " {$it}" } ?: ""
            val tagText = if (r.tags.isNotBlank()) " #${r.tags}" else ""
            val excludeText = buildString {
                if (r.excludeFromStats) append(" [不计入收支]")
                if (r.excludeFromBudget) append(" [不计入预算]")
            }
            sb.append("#${r.id} ${fmt.format(Date(r.timestamp))} ${if (r.type == 0) "支出" else "收入"} ¥${"%,.2f".format(Locale.CHINA, r.amount)} [$catName]$accName$tagText$excludeText ${r.note}\n")
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolDeleteRecord(args: JSONObject): String {
        val id = args.optLong("id", -1)
        if (id < 0) throw IllegalArgumentException("缺少有效的账单 id")
        val rec = dao.allRecordsOnce().firstOrNull { it.id == id }
            ?: return "未找到 ID 为 $id 的账单。"
        dao.deleteRecord(rec)
        return "已删除账单 #$id（¥${"%,.2f".format(Locale.CHINA, rec.amount)}）。"
    }

    private suspend fun toolGetStats(args: JSONObject): String {
        val period = args.optString("period", "month").lowercase(Locale.ROOT)
        val (from, to, label) = when (period) {
            "year" -> {
                val y = LocalDate.now(zone).year
                Triple(
                    LocalDate.of(y, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    LocalDate.of(y + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    "${y}年"
                )
            }
            "all" -> Triple(Long.MIN_VALUE, Long.MAX_VALUE, "全部时间")
            else -> {
                val ym = YearMonth.now(zone)
                Triple(
                    ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    "${ym.year}年${ym.monthValue}月"
                )
            }
        }
        val cats = dao.allCategoriesOnce()
        val recs = dao.allRecordsOnce().filter { it.timestamp >= from && it.timestamp < to }
        val stats = buildStats(recs, cats)
        val sb = StringBuilder("$label 收支统计：\n")
        sb.append("收入合计：¥${"%,.2f".format(Locale.CHINA, stats.income)}\n")
        sb.append("支出合计：¥${"%,.2f".format(Locale.CHINA, stats.expense)}\n")
        sb.append("结余：¥${"%,.2f".format(Locale.CHINA, stats.income - stats.expense)}\n")
        if (stats.expenseStats.isNotEmpty()) {
            sb.append("支出分类：\n")
            stats.expenseStats.forEach { s ->
                sb.append("  ${s.category.name} ¥${"%,.2f".format(Locale.CHINA, s.amount)}（${(s.ratio * 100).toInt()}%）\n")
            }
        }
        if (stats.incomeStats.isNotEmpty()) {
            sb.append("收入分类：\n")
            stats.incomeStats.forEach { s ->
                sb.append("  ${s.category.name} ¥${"%,.2f".format(Locale.CHINA, s.amount)}\n")
            }
        }
        return sb.toString().trimEnd()
    }

    /** 账户展示余额：初始余额 + 收入 - 支出 - 转出 + 转入 + 余额调整 */
    private suspend fun accountDisplayBalances(): Map<Long, Double> {
        val accounts = dao.allAccountsOnce()
        val recs = dao.allRecordsOnce()
        val transfers = dao.allTransfersOnce()
        val adjustments = dao.allBalanceAdjustmentsOnce()
        return accounts.associate { a ->
            val recDelta = recs.filter { it.accountId == a.id }.sumOf { r ->
                if (r.type == 1) r.amount else -r.amount
            }
            val transferDelta = transfers.sumOf { t ->
                when (t.toAccountId) {
                    a.id -> t.amount
                    else -> if (t.fromAccountId == a.id) -t.amount else 0.0
                }
            }
            val adjustDelta = adjustments.filter { it.accountId == a.id }.sumOf { it.delta }
            val signed = a.signedInitial + recDelta + transferDelta + adjustDelta
            a.id to if (a.kind == 1) -signed else signed
        }
    }

    private suspend fun toolListAccounts(): String {
        val accounts = dao.allAccountsOnce()
        if (accounts.isEmpty()) return "暂无账户。"
        val balances = accountDisplayBalances()
        val sb = StringBuilder("账户列表（ID / 名称 / 类型 / 余额）：\n")
        accounts.forEach { a ->
            val bal = (balances[a.id] ?: 0.0).let { if (kotlin.math.abs(it) < 0.005) 0.0 else it }
            val label = if (a.kind == 1) "欠款 ¥${"%,.2f".format(Locale.CHINA, bal)}"
                        else "余额 ¥${"%,.2f".format(Locale.CHINA, bal)}"
            val hidden = if (a.hidden) "（已隐藏）" else ""
            sb.append("${a.id} / ${a.name} / ${AccountType.label(a.type)}$hidden / $label\n")
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolGetAssets(): String {
        val accounts = dao.allAccountsOnce().filter { !it.hidden }
        val balances = accountDisplayBalances()
        var totalAssets = 0.0
        var totalLiabilities = 0.0
        accounts.forEach { a ->
            val bal = (balances[a.id] ?: 0.0).let { if (kotlin.math.abs(it) < 0.005) 0.0 else it }
            if (a.kind == 1) totalLiabilities += kotlin.math.abs(bal)
            else if (bal > 0) totalAssets += bal
        }
        val sb = StringBuilder("资产总览：\n")
        sb.append("总资产：¥${"%,.2f".format(Locale.CHINA, totalAssets)}\n")
        sb.append("总负债：¥${"%,.2f".format(Locale.CHINA, totalLiabilities)}\n")
        sb.append("净资产：¥${"%,.2f".format(Locale.CHINA, totalAssets - totalLiabilities)}\n")
        if (accounts.isNotEmpty()) {
            sb.append("账户明细：\n")
            accounts.forEach { a ->
                val bal = (balances[a.id] ?: 0.0).let { if (kotlin.math.abs(it) < 0.005) 0.0 else it }
                val label = if (a.kind == 1) "欠款 ¥${"%,.2f".format(Locale.CHINA, bal)}"
                            else "余额 ¥${"%,.2f".format(Locale.CHINA, bal)}"
                sb.append("  ${a.displayIcon} ${a.name}：$label\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolListCategories(): String {
        val cats = dao.allCategoriesOnce().sortedWith(compareBy({ it.type }, { it.sortOrder }))
        if (cats.isEmpty()) return "暂无分类。"
        val sb = StringBuilder("分类列表（ID / 名称 / 类型 / 上级）：\n")
        cats.forEach { c ->
            val parent = if (c.parentId == 0L) "一级" else
                cats.find { it.id == c.parentId }?.name ?: "一级"
            sb.append("${c.id} / ${c.name} / ${if (c.type == 0) "支出" else "收入"} / $parent\n")
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolAddCategory(args: JSONObject): String {
        val name = args.optString("name", "").trim()
        if (name.isBlank()) throw IllegalArgumentException("分类名称不能为空")
        val type = when (args.optString("type", "expense").lowercase(Locale.ROOT)) {
            "income", "收入" -> 1
            else -> 0
        }
        val cats = dao.allCategoriesOnce()
        if (cats.any { it.name == name && it.type == type }) return "分类「$name」已存在。"
        val id = dao.addCategory(Category(0, name, type, "#9E9E9E", "", false, cats.size))
        return "已添加分类 #$id：$name（${if (type == 0) "支出" else "收入"}）。"
    }

    private suspend fun toolExportCsv(): String {
        val csv = CsvUtil.serialize(
            dao.allCategoriesOnce(),
            dao.allRecordsOnce(),
            accounts = dao.allAccountsOnce(),
            transfers = dao.allTransfersOnce(),
            adjustments = dao.allBalanceAdjustmentsOnce()
        )
        return "CSV 备份（共 ${dao.allRecordsOnce().size} 笔账单）：\n$csv"
    }

    // ---------------- 记物工具 ----------------

    /** 按名称查找/创建物品分类，返回分类 id */
    private suspend fun resolveItemCategory(name: String): Long {
        if (name.isBlank()) return dao.allItemCategoriesOnce().firstOrNull()?.id ?: 0L
        val cats = dao.allItemCategoriesOnce()
        cats.firstOrNull { it.name == name }?.let { return it.id }
        return dao.addItemCategory(
            ItemCategory(name = name, icon = "📦", sortOrder = cats.size)
        )
    }

    private suspend fun toolAddItem(args: JSONObject): String {
        val name = args.optString("name", "").trim()
        if (name.isBlank()) throw IllegalArgumentException("物品名称不能为空")
        val catId = resolveItemCategory(args.optString("category", "").trim())
        val price = args.optDouble("price", 0.0).takeIf { !it.isNaN() && it > 0 } ?: 0.0
        val extraCost = args.optDouble("extraCost", 0.0).takeIf { !it.isNaN() && it > 0 } ?: 0.0
        val timestamp = parseDate(args.optString("date", "")) ?: 0L
        val quantity = args.optInt("quantity", 1).coerceAtLeast(1)
        val shelfLife = args.optInt("shelfLifeDays", 0).coerceAtLeast(0)
        val location = args.optString("location", "").take(120)
        val note = args.optString("note", "").take(500)
        // 有效期：新参数优先；旧 shelfLifeDays>0 且未指定类型时兜底为保质期
        var validityType = args.optInt("validityType", -1)
        if (validityType !in 0..3) validityType = if (shelfLife > 0) ValidityType.SHELF_LIFE else ValidityType.NONE
        val validityAmount = when {
            args.has("validityAmount") -> args.optInt("validityAmount", 0).coerceAtLeast(0)
            validityType == ValidityType.SHELF_LIFE && shelfLife > 0 -> shelfLife
            else -> 0
        }
        val validityUnit = args.optInt("validityUnit", 0).coerceIn(0, 2)
        val fixedDate = if (validityType == ValidityType.FIXED_DATE)
            (parseDate(args.optString("fixedDate", "")) ?: 0L) else 0L
        val id = dao.addItem(
            ItemEntity(
                name = name, categoryId = catId, price = price, extraCost = extraCost,
                purchaseDate = timestamp, location = location, quantity = quantity,
                status = ItemStatus.IN_USE, note = note, bookId = DEFAULT_BOOK_ID,
                shelfLifeDays = if (validityType == ValidityType.SHELF_LIFE) validityAmount else 0,
                validityType = validityType, validityAmount = validityAmount,
                validityUnit = validityUnit, fixedExpiryDate = fixedDate
            )
        )
        val catName = dao.allItemCategoriesOnce().firstOrNull { it.id == catId }?.name ?: "未分类"
        val priceText = if (price > 0) "，价格 ¥${"%,.2f".format(Locale.CHINA, price)}" else ""
        val dateText = if (timestamp > 0) "，购买日期 ${fmt.format(Date(timestamp))}" else ""
        val validityText = if (validityType != ValidityType.NONE)
            "，${ValidityType.label(validityType)}${if (validityType == ValidityType.FIXED_DATE)
                (if (fixedDate > 0) " ${fmt.format(Date(fixedDate))}" else "") else " $validityAmount ${ValidityUnit.label(validityUnit)}"}"
        else ""
        return "已添加物品 #$id「$name」，分类「$catName」$priceText$dateText，数量 $quantity$validityText。"
    }

    private suspend fun toolListItems(args: JSONObject): String {
        val limit = args.optInt("limit", 30).coerceIn(1, 200)
        val category = args.optString("category", "").trim()
        val keyword = args.optString("keyword", "").trim()
        val cats = dao.allItemCategoriesOnce()
        val feesByItem = dao.allItemExtraFeesOnce().groupBy { it.itemId }
        val catIdsByName = cats.filter { it.name == category }.map { it.id }
        val items = dao.allItemsOnce()
            .filter { category.isBlank() || it.categoryId in catIdsByName }
            .filter {
                keyword.isBlank() || it.name.contains(keyword, true) || it.note.contains(keyword, true)
            }
            .sortedByDescending { it.createdAt }
            .take(limit)
        if (items.isEmpty()) return "没有符合条件的物品。"
        val sb = StringBuilder("共找到 ${items.size} 件物品：\n")
        items.forEach { i ->
            val catName = cats.find { it.id == i.categoryId }?.name ?: "未分类"
            val priceText = if (i.price > 0) "¥${"%,.2f".format(Locale.CHINA, i.price)}" else "未填价格"
            val dateText = if (i.purchaseDate > 0) fmt.format(Date(i.purchaseDate)) else "无日期"
            val daily = i.dailyCost(feesByItem[i.id].orEmpty())
                ?.let { " 日均 ¥${"%,.2f".format(Locale.CHINA, it)}/天" } ?: ""
            val expiryText = if (i.validityType != ValidityType.NONE) {
                val info = i.expiryInfo()
                if (info.endDate > 0) "，${ValidityType.label(i.validityType)}至 ${fmt.format(Date(info.endDate))}（${info.label}）" else ""
            } else ""
            sb.append("#${i.id} ${i.name} [$catName] $priceText ×${i.quantity}（$dateText，${ItemStatus.label(i.status)}）$daily$expiryText${if (i.location.isNotBlank()) " 位置:${i.location}" else ""}\n")
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolDeleteItem(args: JSONObject): String {
        val id = args.optLong("id", -1)
        if (id < 0) throw IllegalArgumentException("缺少有效的物品 id")
        val item = dao.itemById(id) ?: return "未找到 ID 为 $id 的物品。"
        // 解除可能关联的账单引用，避免悬空 id
        if (item.recordId != 0L) dao.recordById(item.recordId)?.let { rec ->
            dao.updateRecord(rec.copy(itemId = 0L))
        }
        dao.deleteItem(item)
        return "已删除物品 #$id「${item.name}」。"
    }

    private suspend fun toolListItemCategories(): String {
        val cats = dao.allItemCategoriesOnce().sortedWith(compareBy({ it.parentId }, { it.sortOrder }))
        if (cats.isEmpty()) return "暂无物品分类。"
        val items = dao.allItemsOnce()
        val sb = StringBuilder("物品分类列表（ID / 名称 / 图标 / 上级 / 物品数）：\n")
        cats.forEach { c ->
            val parent = if (c.parentId == 0L) "一级" else
                cats.find { it.id == c.parentId }?.name ?: "一级"
            val count = items.count { it.categoryId == c.id }
            sb.append("${c.id} / ${c.name} / ${c.icon} / $parent / $count 件\n")
        }
        return sb.toString().trimEnd()
    }

    private suspend fun toolAddItemCategory(args: JSONObject): String {
        val name = args.optString("name", "").trim()
        if (name.isBlank()) throw IllegalArgumentException("分类名称不能为空")
        val icon = args.optString("icon", "📦").ifBlank { "📦" }.take(8)
        val parentId = args.optLong("parentId", 0L).coerceAtLeast(0L)
        val cats = dao.allItemCategoriesOnce()
        if (cats.any { it.name == name && it.parentId == parentId }) return "物品分类「$name」已存在。"
        val id = dao.addItemCategory(
            ItemCategory(name = name, icon = icon, parentId = parentId, sortOrder = cats.size)
        )
        return "已添加物品分类 #$id：$name $icon（${if (parentId == 0L) "一级分类" else "二级分类"}）。"
    }

    private suspend fun toolDeleteItemCategory(args: JSONObject): String {
        val id = args.optLong("id", -1)
        if (id < 0) throw IllegalArgumentException("缺少有效的分类 id")
        val cats = dao.allItemCategoriesOnce()
        val cat = cats.firstOrNull { it.id == id } ?: return "未找到 ID 为 $id 的物品分类。"
        if (dao.allItemsOnce().any { it.categoryId == id }) {
            throw IllegalArgumentException("分类「${cat.name}」下仍有物品，请先移走或删除这些物品")
        }
        if (cats.any { it.parentId == id }) {
            throw IllegalArgumentException("分类「${cat.name}」下仍有二级分类，请先删除子分类")
        }
        dao.deleteItemCategory(cat)
        return "已删除物品分类 #$id「${cat.name}」。"
    }

    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).apply {
        timeZone = TimeZone.getDefault()
    }

    private fun parseDate(text: String): Long? {
        if (text.isBlank()) return null
        val format = if (text.length <= 10) SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                     else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        format.timeZone = TimeZone.getDefault()
        format.isLenient = false
        return runCatching { format.parse(text)?.time }.getOrNull()
    }
}
