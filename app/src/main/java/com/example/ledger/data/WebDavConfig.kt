package com.example.ledger.data

import android.content.Context

/** WebDAV 连接配置。坚果云：url 填 https://dav.jianguoyun.com/dav/，密码用「应用密码」而非登录密码。 */
data class WebDavConfig(
    val url: String = WebDavConfigStore.DEFAULT_URL,
    val username: String = "",
    val password: String = ""
)

class WebDavConfigStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("webdav_config", Context.MODE_PRIVATE)

    fun load() = WebDavConfig(
        url = sp.getString("url", DEFAULT_URL) ?: DEFAULT_URL,
        username = sp.getString("user", "") ?: "",
        password = sp.getString("pass", "") ?: ""
    )

    fun save(c: WebDavConfig) {
        sp.edit()
            .putString("url", c.url)
            .putString("user", c.username)
            .putString("pass", c.password)
            .apply()
    }

    companion object {
        const val DEFAULT_URL = "https://dav.jianguoyun.com/dav/"
    }
}
