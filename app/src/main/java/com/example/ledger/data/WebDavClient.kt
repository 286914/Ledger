package com.example.ledger.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocketFactory

/** WebDAV 统一错误：给 UI 直接展示的中文信息 */
class WebDavException(message: String) : Exception(message)

/**
 * 轻量 WebDAV 客户端（零新增依赖）。
 *
 * 注意：不能用 JDK / Android 的 HttpURLConnection —— 它的 setRequestMethod 有方法白名单，
 * PROPFIND 会直接抛 ProtocolException（请求根本发不出去）。这里用原生 TLS Socket
 * 手写最小 HTTP/1.1 客户端，支持 WebDAV 的 PROPFIND / PUT / GET。
 * 仍然使用系统默认 SSLSocketFactory，保留正规 HTTPS 证书校验。
 */
object WebDavClient {
    private const val CONNECT_TIMEOUT = 15
    // 含附件图片的 CSV 可达数十 MB，读超时放宽到 60 秒
    private const val READ_TIMEOUT = 60

    private data class RawResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray)

    /** 认证失败单独提示，坚果云需用「第三方应用密码」而非账号登录密码 */
    private fun auth(c: WebDavConfig): String {
        val raw = "${c.username}:${c.password}".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    /** 文件名做 URL 编码，空格转 %20（URLEncoder 默认把空格编码成 +，WebDAV 路径不接受） */
    private fun encodeName(name: String): String =
        URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    /**
     * 坚果云的 /dav 是网盘根，实测直接 PUT 文件到根会返回 404（PROPFIND 却正常 207）。
     * 因此根地址自动落到固定子目录 /dav/Ledger；用户若已在地址里填了子目录则尊重用户填写。
     */
    private fun remoteDir(uri: URI): String {
        val p = (uri.path ?: "").trimEnd('/')
        return when {
            p == "/dav" || p.isEmpty() || p == "/" -> "/dav/Ledger"
            else -> p
        }
    }

    /** 已确认存在的目录，避免每次操作都发 MKCOL（坚果云有请求频率限制） */
    private val ensuredDirs = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** 确保备份目录存在：MKCOL 是幂等的，201/204=新建成功，405/409=已存在 */
    suspend fun ensureDir(c: WebDavConfig) = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(c.url.trim()) }
            .getOrElse { throw WebDavException("服务器地址格式不正确：${c.url}") }
        val dir = remoteDir(uri)
        val key = "${c.username}|${c.url.trim()}|$dir"
        if (key in ensuredDirs) return@withContext Result.success(Unit)
        runCatching {
            val r = request(c, "MKCOL", "", dirOnly = true)
            when (r.code) {
                201, 204, 405, 409 -> Unit // 新建成功或目录已存在
                else -> checkCode(r.code)
            }
        }.fold(
            onSuccess = { ensuredDirs.add(key); Result.success(Unit) },
            onFailure = { Result.failure(mapError(it)) }
        )
    }

    /** 从响应流读一行（兼容 CRLF / LF），到 EOF 且无内容时返回 null */
    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
        }
    }

    /** 解析 chunked 响应体 */
    private fun readChunked(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readLine(input) ?: break
            val size = line.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) {
                while (true) {
                    val trailer = readLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            val buf = ByteArray(size)
            var off = 0
            while (off < size) {
                val n = input.read(buf, off, size - off)
                if (n < 0) break
                off += n
            }
            out.write(buf, 0, off)
            readLine(input) // 块后的 CRLF
        }
        return out.toByteArray()
    }

    /**
     * 发一个原始 HTTP/1.1 请求。
     * @param name 为空表示对 WebDAV 根目录操作（坚果云为 /dav/）
     */
    private fun request(
        c: WebDavConfig,
        method: String,
        name: String,
        headers: Map<String, String> = emptyMap(),
        bodyText: String? = null,
        bodyBytes: ByteArray? = null,
        contentType: String = "text/csv; charset=utf-8",
        dirOnly: Boolean = false
    ): RawResponse {
        val uri = runCatching { URI(c.url.trim()) }
            .getOrElse { throw WebDavException("服务器地址格式不正确：${c.url}") }
        val host = uri.host ?: throw WebDavException("服务器地址不合法，请检查地址栏")
        val scheme = (uri.scheme ?: "https").lowercase()
        if (scheme != "https" && scheme != "http") {
            throw WebDavException("服务器地址只支持 http 或 https")
        }
        val defaultPort = if (scheme == "https") 443 else 80
        val port = if (uri.port > 0) uri.port else defaultPort
        val dir = remoteDir(uri)
        val path = when {
            dirOnly -> "$dir/"              // MKCOL / PROPFIND 针对目录本身
            name.isEmpty() -> "$dir/"       // 列目录
            else -> "$dir/${encodeName(name)}"
        }

        val payload = bodyBytes ?: bodyText?.toByteArray(Charsets.UTF_8)
        var plain: Socket? = null
        var active: Socket? = null
        try {
            val p = Socket()
            plain = p
            p.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT * 1000)
            val a: Socket = if (scheme == "https") {
                (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(p, host, port, true)
            } else {
                p
            }
            active = a
            a.soTimeout = READ_TIMEOUT * 1000

            val out = BufferedOutputStream(a.getOutputStream())
            val sb = StringBuilder()
            sb.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(host)
            if (port != defaultPort) sb.append(':').append(port)
            sb.append("\r\n")
            sb.append("Authorization: ").append(auth(c)).append("\r\n")
            sb.append("User-Agent: LedgerAndroid/1.0\r\n")
            sb.append("Connection: close\r\n")
            headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
            if (payload != null) {
                sb.append("Content-Type: ").append(contentType).append("\r\n")
                sb.append("Content-Length: ").append(payload.size).append("\r\n")
            }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.US_ASCII))
            if (payload != null) out.write(payload)
            out.flush()

            val input = BufferedInputStream(a.getInputStream())
            val status = readLine(input) ?: throw IOException("服务器返回空响应")
            val code = status.split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw IOException("无法解析服务器响应：$status")
            val respHeaders = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) {
                    respHeaders[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
            }
            val rawBody = if (respHeaders["transfer-encoding"]?.lowercase() == "chunked") {
                readChunked(input)
            } else {
                val len = respHeaders["content-length"]?.toLongOrNull()
                if (len != null) {
                    val buf = ByteArray(len.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                    var off = 0
                    while (off < buf.size) {
                        val n = input.read(buf, off, buf.size - off)
                        if (n < 0) break
                        off += n
                    }
                    buf.copyOf(off)
                } else {
                    input.readBytes()
                }
            }
            return RawResponse(code, respHeaders, rawBody)
        } finally {
            runCatching { active?.close() }
            if (active !== plain) runCatching { plain?.close() }
        }
    }

    /** 把 HTTP 状态码/异常映射成中文提示，UI 层不用判断错误码 */
    private fun checkCode(code: Int) {
        when (code) {
            200, 201, 204, 207 -> return
            401 -> throw WebDavException("认证失败：坚果云请填写「应用密码」，不是登录密码")
            403 -> throw WebDavException("没有权限，请检查账号或应用密码")
            404 -> throw WebDavException("路径不存在，请检查服务器地址")
            405 -> throw WebDavException("服务器不支持此操作，请确认地址是 WebDAV 目录")
            507 -> throw WebDavException("云端存储空间不足")
            else -> throw WebDavException("服务器返回错误：$code")
        }
    }

    private fun mapError(e: Throwable): WebDavException = when (e) {
        is WebDavException -> e
        is SocketTimeoutException ->
            WebDavException("连接超时：服务器 ${READ_TIMEOUT} 秒内未响应，请稍后重试或检查网络")
        is UnknownHostException ->
            WebDavException("无法解析服务器域名，请检查手机网络或 DNS（坚果云地址应为 dav.jianguoyun.com）")
        is SSLException ->
            WebDavException("HTTPS 证书校验失败：${e.message ?: "请检查系统时间是否正确"}")
        is java.net.ConnectException ->
            WebDavException("连接被拒绝：${e.message ?: "请检查服务器地址与网络"}")
        is IOException ->
            WebDavException("网络错误(${e.javaClass.simpleName})：${e.message ?: "请检查网络"}")
        else -> WebDavException("操作失败(${e.javaClass.simpleName})：${e.message ?: "未知错误"}")
    }

    /** 测试连接：确保备份目录存在后对其发 PROPFIND，能返回即认为配置可用 */
    suspend fun test(c: WebDavConfig) = withContext(Dispatchers.IO) {
        runCatching {
            ensureDir(c).getOrThrow()
            checkCode(request(c, "PROPFIND", "", mapOf("Depth" to "0")).code)
        }.fold(onSuccess = { Result.success(Unit) }, onFailure = { Result.failure(mapError(it)) })
    }

    /** 上传 CSV 文本到指定文件名（PUT，覆盖同名文件） */
    suspend fun upload(c: WebDavConfig, fileName: String, content: String) =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureDir(c).getOrThrow()
                checkCode(request(c, "PUT", fileName, bodyText = content).code)
            }.fold(onSuccess = { Result.success(Unit) }, onFailure = { Result.failure(mapError(it)) })
        }

    /** 上传二进制文件（如全量备份 Zip，PUT，覆盖同名文件） */
    suspend fun uploadBytes(c: WebDavConfig, fileName: String, bytes: ByteArray) =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureDir(c).getOrThrow()
                checkCode(request(
                    c, "PUT", fileName,
                    bodyBytes = bytes,
                    contentType = "application/zip"
                ).code)
            }.fold(onSuccess = { Result.success(Unit) }, onFailure = { Result.failure(mapError(it)) })
        }

    /** 下载 CSV 文本（GET） */
    suspend fun download(c: WebDavConfig, fileName: String) = withContext(Dispatchers.IO) {
        runCatching {
            val r = request(c, "GET", fileName)
            checkCode(r.code)
            String(r.body, Charsets.UTF_8)
        }.fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(mapError(it)) })
    }

    /** 下载二进制文件（如全量备份 Zip，GET） */
    suspend fun downloadBytes(c: WebDavConfig, fileName: String) = withContext(Dispatchers.IO) {
        runCatching {
            val r = request(c, "GET", fileName)
            checkCode(r.code)
            r.body
        }.fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(mapError(it)) })
    }

    /** 列出目录中的备份文件（PROPFIND Depth 1），返回文件名（不含路径） */
    suspend fun listBackups(c: WebDavConfig) = withContext(Dispatchers.IO) {
        runCatching {
            ensureDir(c).getOrThrow()
            val r = request(c, "PROPFIND", "", mapOf("Depth" to "1"))
            checkCode(r.code)
            parseHrefs(String(r.body, Charsets.UTF_8))
        }.fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(mapError(it)) })
    }

    /** 从 PROPFIND 的 XML 中解析 d:href，取最后一段文件名并解码 */
    private fun parseHrefs(xml: String): List<String> {
        val factory = XmlPullParserFactory.newInstance()
        // 坚果云返回的是带命名空间的 <d:href>；不开 namespaceAware 时 getName() 是 "d:href"，
        // 开了之后才是 "href"。开启它才能正确匹配（实测不开会解析出 0 个文件）。
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(xml.reader())
        val names = mutableListOf<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                // 兼容带前缀和不带前缀两种写法：取冒号后的一段再比较
                val tag = parser.name.substringAfterLast(':')
                if (tag.equals("href", ignoreCase = true)) {
                    val href = parser.nextText().orEmpty()
                    val trimmed = href.trim()
                    // 目录项的 href 以 / 结尾，substringAfterLast('/') 为空，天然被排除
                    val last = trimmed.substringAfterLast('/')
                    val isBackupFile = listOf(".csv", ".zip", ".json")
                        .any { last.endsWith(it, ignoreCase = true) }
                    if (isBackupFile) {
                        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
                        names.add(decoded)
                    }
                }
            }
            event = parser.next()
        }
        return names.distinct().sortedDescending()
    }
}
