package com.example.ledger.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 双源自更新客户端（零新增依赖：HttpURLConnection + org.json）。
 *
 * - [fetchLatest]：优先读取国内 Gitee 仓库 a286914/Ledger 的最新 Release，失败/无包时回退 GitHub 286914/Ledger。
 *   两个平台的 Release API 返回结构一致（tag_name / body / assets[].browser_download_url）。
 * - 版本比较：解析 tag 中的数字段（如 v0.0.2 / 0.0.2-rc3）与当前 versionName 比较。
 * - 增量更新：Release 里若附带 [patchAssetName] 命名的差分包，则下载差分包并用旧 APK 合成；
 *   否则回退全量下载 APK。差分包格式见 make_patch.py / [applyPatch]。
 * - 安装：下载/合成得到的新 APK 经 FileProvider 授权后交给系统安装器。
 */
object UpdateClient {
    private const val TAG = "UpdateClient"
    const val SOURCE_GITEE = "Gitee"
    const val SOURCE_GITHUB = "GitHub"
    private const val GITEE_OWNER = "a286914"
    private const val GITEE_REPO = "Ledger"
    const val GITEE_API_LATEST = "https://gitee.com/api/v5/repos/$GITEE_OWNER/$GITEE_REPO/releases/latest"
    const val GITEE_API_RELEASES = "https://gitee.com/api/v5/repos/$GITEE_OWNER/$GITEE_REPO/releases"
    private const val OWNER = "286914"
    private const val REPO = "Ledger"
    const val API_LATEST = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    const val API_RELEASES = "https://api.github.com/repos/$OWNER/$REPO/releases"
    private const val CONNECT_TIMEOUT = 20_000
    private const val READ_TIMEOUT = 60_000

    data class ReleaseInfo(
        val tag: String,
        val name: String,
        val body: String,
        val htmlUrl: String,
        val publishedAt: String,
        val assets: List<Asset>,
        val source: String = SOURCE_GITHUB
    ) {
        data class Asset(val name: String, val size: Long, val downloadUrl: String)
    }

    class UpdateException(message: String) : Exception(message)

    /** 差分包命名约定：patch-{当前versionCode}-to-{目标版本}.bin，客户端按当前 code 匹配。 */
    fun patchAssetName(currentVersionCode: Int): String = "patch-$currentVersionCode.bin"

    /** 读取最新 Release（公开仓库，无需 Token）：Gitee 优先，失败或无安装包时回退 GitHub。 */
    suspend fun fetchLatest(): ReleaseInfo = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val endpoints = listOf(
            Triple(SOURCE_GITEE, GITEE_API_LATEST, "application/json"),
            Triple(SOURCE_GITHUB, API_LATEST, "application/vnd.github+json")
        )
        for ((source, endpoint, accept) in endpoints) {
            try {
                val text = get(endpoint, accept)
                val info = parseRelease(JSONObject(text), source)
                if (info.tag.isNotBlank() && info.assets.isNotEmpty()) {
                    Log.i(TAG, "latest release from $source: ${info.tag}")
                    return@withContext info
                }
                errors += "$source 暂无发行版附件"
            } catch (e: Exception) {
                errors += mapError(e)
            }
        }
        throw UpdateException(errors.distinct().joinToString("；"))
    }

    /** 读取全部 Release（用于更新页展示历史功能）：Gitee 优先，为空时回退 GitHub。 */
    suspend fun fetchReleases(limit: Int = 10): List<ReleaseInfo> = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val endpoints = listOf(
            Triple(SOURCE_GITEE, "$GITEE_API_RELEASES?per_page=$limit", "application/json"),
            Triple(SOURCE_GITHUB, "$API_RELEASES?per_page=$limit", "application/vnd.github+json")
        )
        for ((source, endpoint, accept) in endpoints) {
            try {
                val arr = JSONArray(get(endpoint, accept))
                if (arr.length() > 0) {
                    return@withContext (0 until arr.length()).map { parseRelease(arr.getJSONObject(it), source) }
                }
                errors += "$source 暂无发行版"
            } catch (e: Exception) {
                errors += mapError(e)
            }
        }
        throw UpdateException(errors.distinct().joinToString("；"))
    }

    private fun parseRelease(obj: JSONObject, source: String): ReleaseInfo {
        val assetsArr = obj.optJSONArray("assets")
        val list = mutableListOf<ReleaseInfo.Asset>()
        if (assetsArr != null) {
            for (i in 0 until assetsArr.length()) {
                val a = assetsArr.getJSONObject(i)
                list.add(
                    ReleaseInfo.Asset(
                        name = a.optString("name"),
                        size = a.optLong("size"),
                        downloadUrl = a.optString("browser_download_url")
                    )
                )
            }
        }
        val tag = obj.optString("tag_name")
        // Gitee Release 接口不返回 html_url / published_at，这里做兜底，避免更新页链接为空、日期空白
        val htmlUrl = obj.optString("html_url").ifBlank {
            if (source == SOURCE_GITEE && tag.isNotBlank())
                "https://gitee.com/$GITEE_OWNER/$GITEE_REPO/releases/tag/$tag" else ""
        }
        val publishedAt = obj.optString("published_at").ifBlank { obj.optString("created_at") }
        return ReleaseInfo(
            tag = tag,
            name = obj.optString("name"),
            body = obj.optString("body", ""),
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            assets = list,
            source = source
        )
    }

    /**
     * 比较两个版本号，remote 比 local 新返回正数，相等 0，更旧返回负数。
     * 解析 tag 中所有数字段补齐比较，如 v0.0.2 -> [0,0,2]，0.0.1-rc2 -> [0,0,1,2]。
     */
    fun compareVersion(remote: String, local: String): Int {
        val a = versionNumbers(remote)
        val b = versionNumbers(local)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }

    private fun versionNumbers(tag: String): List<Int> {
        // 只取形如 0.0.2 / 1.2 / v2 的版本数字段，忽略 rc/beta 等文字里的孤立数字
        val head = tag.trim().removePrefix("v").removePrefix("V")
        val nums = Regex("(\\d+)").findAll(head).map { it.groupValues[1].toIntOrNull() ?: 0 }.toList()
        return if (nums.isEmpty()) listOf(0) else nums.take(4)
    }

    /** 当前应用版本名（如 0.0.1-rc2）。 */
    fun currentVersionName(context: Context): String = try {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        pi.versionName ?: "0.0.0"
    } catch (e: Exception) {
        "0.0.0"
    }

    /** 当前应用 versionCode。 */
    fun currentVersionCode(context: Context): Int = try {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode.toInt() else pi.versionCode
    } catch (e: Exception) {
        0
    }

    /** 找到全量 APK 资产。 */
    fun findApkAsset(release: ReleaseInfo): ReleaseInfo.Asset? =
        release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank() }

    /** 找到与当前版本匹配的差分包资产（增量更新）。 */
    fun findPatchAsset(release: ReleaseInfo, currentVersionCode: Int): ReleaseInfo.Asset? {
        val wanted = patchAssetName(currentVersionCode)
        return release.assets.firstOrNull { it.name.equals(wanted, ignoreCase = true) && it.downloadUrl.isNotBlank() }
    }

    /** 下载文件到 cacheDir/updates，返回本地文件。onProgress 为 0..100 的百分比。 */
    suspend fun download(
        context: Context,
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // 清掉历史更新包/差分包，避免每次检查更新都累积几 MB 缓存
        runCatching {
            dir.listFiles()?.filter { it.name != fileName }?.forEach { runCatching { it.delete() } }
        }
        val outFile = File(dir, fileName)
        var conn: HttpURLConnection? = null
        try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("User-Agent", "Ledger-Updater")
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code !in 200..299) throw UpdateException("下载失败（HTTP $code）")
            val total = conn.contentLength.toLong()
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    var lastPct = -1
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) { onProgress(pct); lastPct = pct }
                        }
                    }
                }
            }
            if (!outFile.exists() || outFile.length() == 0L) throw UpdateException("下载内容为空")
            outFile
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            outFile.delete()
            throw UpdateException("下载失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * 用差分包 + 当前已安装 APK 合成新 APK。
     *
     * 差分包格式（make_patch.py 生成）：
     *   magic(8)="LDGRPAT1" | oldCode(4 LE) | newCode(4 LE) | newSize(8 LE) | newSha256 hex(64)
     *   随后为指令流，每条首字节：
     *     0=COPY: oldOffset(8 LE) + length(4 LE)
     *     1=DATA: length(4 LE) + length 字节
     * 合成后校验 SHA-256，不一致则抛异常（调用方回退全量）。
     */
    suspend fun applyPatch(
        context: Context,
        patchFile: File,
        currentVersionCode: Int,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val newApk = File(dir, "update-new.apk")
        if (newApk.exists()) newApk.delete()
        var raf: RandomAccessFile? = null
        try {
            raf = RandomAccessFile(patchFile, "r")
            val magic = ByteArray(8)
            raf.readFully(magic)
            if (String(magic, Charsets.US_ASCII) != "LDGRPAT1") throw UpdateException("差分包格式不正确")
            val oldCode = readLeInt(raf)
            val newCode = readLeInt(raf)
            val newSize = readLeLong(raf)
            val shaHex = ByteArray(64)
            raf.readFully(shaHex)
            val expectedSha = String(shaHex, Charsets.US_ASCII).trim()
            if (oldCode != currentVersionCode) {
                throw UpdateException("差分包与当前版本不匹配（需要 $oldCode，当前 $currentVersionCode）")
            }
            val oldApkPath = context.applicationInfo.sourceDir
            val oldRaf = RandomAccessFile(oldApkPath, "r")
            FileOutputStream(newApk).use { out ->
                oldRaf.use { old ->
                    val patchLen = raf.length()
                    var lastPct = -1
                    while (raf.filePointer < patchLen) {
                        when (raf.read()) {
                            0 -> {
                                val off = readLeLong(raf)
                                val len = readLeInt(raf)
                                old.seek(off)
                                val buf = ByteArray(len)
                                old.readFully(buf)
                                out.write(buf)
                            }
                            1 -> {
                                val len = readLeInt(raf)
                                val buf = ByteArray(len)
                                raf.readFully(buf)
                                out.write(buf)
                            }
                            else -> throw UpdateException("差分包指令损坏")
                        }
                        val pct = (raf.filePointer * 100 / patchLen).toInt().coerceIn(0, 100)
                        if (pct != lastPct) { onProgress(pct); lastPct = pct }
                    }
                }
            }
            if (newSize > 0 && newApk.length() != newSize) {
                throw UpdateException("合成大小不符（${newApk.length()} / $newSize）")
            }
            val actualSha = sha256(newApk)
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                throw UpdateException("差分包校验失败")
            }
            Log.i(TAG, "patch applied: $oldCode -> $newCode, size=${newApk.length()}")
            newApk
        } catch (e: UpdateException) {
            newApk.delete(); throw e
        } catch (e: Exception) {
            newApk.delete()
            throw UpdateException("增量合成失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            raf?.close()
        }
    }

    private fun readLeInt(raf: RandomAccessFile): Int {
        val b = ByteArray(4); raf.readFully(b)
        return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or
            ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
    }

    private fun readLeLong(raf: RandomAccessFile): Long {
        val b = ByteArray(8); raf.readFully(b)
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[i].toLong() and 0xFF)
        return v
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) md.update(buf, 0, read)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 通过 FileProvider 授权后交给系统安装器。 */
    fun installApk(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** 判断是否需要请求「安装未知应用」权限（Android 8+）。 */
    fun needInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()

    private fun get(endpoint: String, accept: String = "application/vnd.github+json"): String {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("User-Agent", "Ledger-Updater")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code == 404) throw UpdateException("暂无发布版本（仓库还没有 Release）")
            if (code !in 200..299) throw UpdateException("查询更新失败（HTTP $code）")
            return text
        } finally {
            conn?.disconnect()
        }
    }

    private fun mapError(e: Throwable): String = when (e) {
        is java.net.SocketTimeoutException -> "连接超时，检查网络后重试"
        is java.net.UnknownHostException -> "无法连接更新服务器，检查网络"
        is javax.net.ssl.SSLException -> "HTTPS 证书校验失败，检查手机时间"
        is java.io.IOException -> "网络错误：${e.message ?: e.javaClass.simpleName}"
        else -> e.message ?: "检查更新失败"
    }

    /** 格式化发布时间用于展示（兼容 GitHub 的 UTC Z 与 Gitee 的 +08:00 偏移）。 */
    fun formatPublished(raw: String): String {
        if (raw.length < 10) return raw
        return try {
            val clean = raw.replace("Z", "+0000").replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            val d = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.CHINA).parse(clean)
            if (d != null) SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(d) else raw.take(10)
        } catch (e: Exception) {
            raw.take(10)
        }
    }
}
