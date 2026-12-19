package com.example.ledger.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.ledger.data.ItemEntity
import com.example.ledger.data.LedgerDatabase
import com.example.ledger.data.ValidityType
import com.example.ledger.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

private const val CHANNEL_ID = "item_expiry_reminder"
private const val ACTION_REMIND = "com.example.ledger.ITEM_EXPIRY_REMIND"
private const val EXTRA_ITEM_ID = "item_id"
private const val EXTRA_ITEM_NAME = "item_name"
private const val EXTRA_VALIDITY_TYPE = "validity_type"
private const val REQ_CODE_PREFIX = 900000

/**
 * 物品到期提醒调度器。
 * - remindTimeMillis：到期日(购买日期+保质期天数) 减提前天数，当天 09:00 触发。
 * - schedule：用 item.id 作 requestCode 设闹钟，重排时先取消旧的。
 * - rescheduleAll：应用启动/开机后，把数据库里所有开启提醒的物品重排一遍
 *   （闹钟在关机/清后台后会丢失，必须重排）。
 * - 用 setAndAllowWhileIdle（非精确但待机下可触发），避免 API 31+ 精确闹钟权限导致闪退。
 */
object ItemReminder {

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "物品到期提醒", NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "物品保质期到期前提醒" }
                nm.createNotificationChannel(channel)
            }
        }
    }

    /** 提醒触发时间（毫秒）：提醒日 09:00；无到期日返回 0 */
    fun remindTimeMillis(item: ItemEntity): Long {
        val expiry = item.validityEndDate()
        if (expiry <= 0) return 0L
        val cal = Calendar.getInstance().apply {
            timeInMillis = expiry
            add(Calendar.DAY_OF_YEAR, -item.remindDaysBefore.coerceAtLeast(0))
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /** 为一件物品重排提醒（先取消再设置）。关闭提醒/无到期日/时间已过则只取消。 */
    fun schedule(context: Context, item: ItemEntity) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context, item.id, item.name, item.validityType)
        am.cancel(pi)
        if (!item.remindEnabled) return
        val at = remindTimeMillis(item)
        if (at <= System.currentTimeMillis()) return
        ensureChannel(context)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** 取消一件物品的提醒 */
    fun cancel(context: Context, itemId: Long, itemName: String = "") {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(context, itemId, itemName, ValidityType.NONE))
    }

    /** 用已有物品列表全量重排（ViewModel 持有 allItems 流，应用启动时调用） */
    fun rescheduleAll(context: Context, items: List<ItemEntity>) {
        items.filter { it.remindEnabled && it.validityEndDate() > 0 }.forEach { schedule(context, it) }
    }

    private fun pendingIntent(context: Context, itemId: Long, itemName: String, validityType: Int): PendingIntent {
        val intent = Intent(context, ItemReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_ITEM_ID, itemId)
            putExtra(EXTRA_ITEM_NAME, itemName)
            putExtra(EXTRA_VALIDITY_TYPE, validityType)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        return PendingIntent.getBroadcast(context, (REQ_CODE_PREFIX + itemId).toInt(), intent, flags)
    }
}

/** 接收闹钟广播，弹出到期通知 */
class ItemReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMIND) return
        ItemReminder.ensureChannel(context)
        val itemId = intent.getLongExtra(EXTRA_ITEM_ID, 0L)
        val name = intent.getStringExtra(EXTRA_ITEM_NAME) ?: "物品"
        val validityType = intent.getIntExtra(EXTRA_VALIDITY_TYPE, ValidityType.SHELF_LIFE)
        val subject = ValidityType.subject(validityType)
        val message = "$name 的${subject}即将到期，请查看处理"

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_item_id", itemId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val pi = PendingIntent.getActivity(context, itemId.toInt(), openIntent, flags)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("${subject}到期提醒")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.notify(itemId.toInt(), notification)
        } catch (_: Exception) {
            // 通知权限未授予时静默失败
        }
    }
}

/** 开机完成后重排所有提醒（闹钟开机后丢失） */
class ItemBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // 开机/重装后，若 MCP 开关为开则恢复本地服务，保证超级小爱等客户端能连上。
        runCatching {
            val cfg = com.example.ledger.mcp.McpConfigStore(context.applicationContext).load()
            if (cfg.enabled && !com.example.ledger.mcp.McpRuntime.running.value) {
                com.example.ledger.mcp.McpForegroundService.start(context.applicationContext)
            }
        }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val items = LedgerDatabase.get(context.applicationContext).dao().allItemsOnce()
                ItemReminder.rescheduleAll(context.applicationContext, items)
            }
        }
    }
}
