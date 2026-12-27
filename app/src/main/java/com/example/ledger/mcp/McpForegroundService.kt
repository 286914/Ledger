package com.example.ledger.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.ledger.data.AppPrefs
import com.example.ledger.data.LedgerDatabase
import com.example.ledger.ui.MainActivity

/** 承载 [McpServer] 的常驻前台服务，避免后台被系统回收。 */
class McpForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "mcp_service"
        private const val NOTIF_ID = 2026
        const val ACTION_START = "com.example.ledger.mcp.START"
        const val ACTION_STOP = "com.example.ledger.mcp.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, McpForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, McpForegroundService::class.java).setAction(ACTION_STOP)
            ctx.startService(i)
        }
    }

    private var server: McpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                server?.stop()
                server = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // Android 14+（targetSdk 34+）声明了 foregroundServiceType 时，
                // 必须用带 type 的三参数重载，否则抛 MissingForegroundServiceTypeException 闪退
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIF_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIF_ID, buildNotification())
                }
                if (server == null || !(server?.isRunning() ?: false)) {
                    val dao = LedgerDatabase.get(this).dao()
                    val cfgStore = McpConfigStore(this)
                    val prefs = AppPrefs(this)
                    server = McpServer(dao, { cfgStore.load() }, { prefs.defaultAccountId() })
                        .also { it.start() }
                    updateNotification()
                } else {
                    updateNotification()
                }
            }
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "记账 MCP 服务", NotificationManager.IMPORTANCE_LOW
                ).apply { description = "本地 MCP 服务运行状态" }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("记账 MCP 服务运行中")
            .setContentText("正在监听本地端口，供 AI 客户端调用")
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotification() {
        val cfg = McpConfigStore(this).load()
        val port = if (McpRuntime.running.value) McpRuntime.boundPort else cfg.port
        val text = if (McpRuntime.running.value)
            "http://${localIpAddress()}:$port/mcp"
        else
            "启动失败：${McpRuntime.lastError}"
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(if (McpRuntime.running.value) "记账 MCP 服务运行中" else "记账 MCP 服务启动失败")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, notification)
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        McpRuntime.running.value = false
        super.onDestroy()
    }
}
