package com.example.ledger.mcp

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** 本地 MCP 服务配置 */
data class McpConfig(
    val enabled: Boolean = false,
    val port: Int = 8765,
    val token: String = ""
)

class McpConfigStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("mcp_config", Context.MODE_PRIVATE)

    fun load() = McpConfig(
        enabled = sp.getBoolean("enabled", false),
        port = sp.getInt("port", 8765),
        token = sp.getString("token", "") ?: ""
    )

    fun save(c: McpConfig) {
        sp.edit()
            .putBoolean("enabled", c.enabled)
            .putInt("port", c.port)
            .putString("token", c.token.trim())
            .apply()
    }
}

/** 服务运行状态（进程内共享，UI 收集以刷新） */
object McpRuntime {
    val running = MutableStateFlow(false)
    var lastError: String = ""
    var boundPort: Int = 0
}

/** 取本机局域网 IPv4（用于展示连接地址） */
fun localIpAddress(): String = runCatching {
    val enums = java.net.NetworkInterface.getNetworkInterfaces()
    while (enums.hasMoreElements()) {
        val ni = enums.nextElement()
        if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
        val addrs = ni.inetAddresses
        while (addrs.hasMoreElements()) {
            val a = addrs.nextElement()
            if (!a.isLoopbackAddress && a is java.net.Inet4Address) {
                return a.hostAddress ?: "127.0.0.1"
            }
        }
    }
    "127.0.0.1"
}.getOrDefault("127.0.0.1")
