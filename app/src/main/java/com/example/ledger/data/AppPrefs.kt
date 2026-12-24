package com.example.ledger.data

import android.content.Context
import java.time.LocalDate

/**
 * 全局开关偏好（SharedPreferences，零依赖）。
 *
 * - autoSaveScanAttachment：识图记账保存账单时，是否自动把原图存入附件。
 * - includeAttachmentsInBackup：导出 CSV / 上传云端时，是否把附件图片一起打包。
 * - statRollUpToParent：统计是否按一级分类汇总（否则按二级明细分类展示）。
 * - showBillTime：明细列表是否显示每笔账单的具体时间（HH:mm）。
 * - showNavLabels：底部导航栏是否显示文字标签。
 * - fontScaleLevel：应用内字体大小档位（0=小 1=标准 2=大 3=超大 4=特大）。
 */
class AppPrefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("ledger_app_prefs", Context.MODE_PRIVATE)

    fun autoSaveScanAttachment(): Boolean = sp.getBoolean(KEY_AUTO_SAVE_SCAN, true)
    fun setAutoSaveScanAttachment(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SAVE_SCAN, v).apply()

    fun includeAttachmentsInBackup(): Boolean = sp.getBoolean(KEY_BACKUP_ATTACHMENTS, false)
    fun setIncludeAttachmentsInBackup(v: Boolean) = sp.edit().putBoolean(KEY_BACKUP_ATTACHMENTS, v).apply()

    fun statRollUpToParent(): Boolean = sp.getBoolean(KEY_STAT_ROLLUP, true)
    fun setStatRollUpToParent(v: Boolean) = sp.edit().putBoolean(KEY_STAT_ROLLUP, v).apply()

    fun showBillTime(): Boolean = sp.getBoolean(KEY_SHOW_BILL_TIME, false)
    fun setShowBillTime(v: Boolean) = sp.edit().putBoolean(KEY_SHOW_BILL_TIME, v).apply()

    fun showNavLabels(): Boolean = sp.getBoolean(KEY_SHOW_NAV_LABELS, true)
    fun setShowNavLabels(v: Boolean) = sp.edit().putBoolean(KEY_SHOW_NAV_LABELS, v).apply()

    /** 应用内字体大小档位：0=小 1=标准 2=大 3=超大 4=特大 */
    fun fontScaleLevel(): Int = sp.getInt(KEY_FONT_SCALE_LEVEL, 1).coerceIn(0, 4)
    fun setFontScaleLevel(v: Int) = sp.edit().putInt(KEY_FONT_SCALE_LEVEL, v.coerceIn(0, 4)).apply()

    // ---------- 自动同步（账单/记物各有：改动自动同步 + 退出前自动同步） ----------
    /** 账单数据变动后自动上传（改动自动同步）— 兼容旧版本地键 */
    fun autoSyncBillsOnChange(): Boolean =
        if (sp.contains(KEY_AUTO_SYNC_BILLS_CHANGE)) sp.getBoolean(KEY_AUTO_SYNC_BILLS_CHANGE, false)
        else sp.getBoolean(KEY_AUTO_SYNC_BILLS_LEGACY, false)
    fun setAutoSyncBillsOnChange(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SYNC_BILLS_CHANGE, v).apply()

    /** 退出 App 前自动上传账单（退出前自动同步） */
    fun autoSyncBillsOnExit(): Boolean = sp.getBoolean(KEY_AUTO_SYNC_BILLS_EXIT, false)
    fun setAutoSyncBillsOnExit(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SYNC_BILLS_EXIT, v).apply()

    /** 记物数据变动后自动上传（改动自动同步） */
    fun autoSyncItemsOnChange(): Boolean = sp.getBoolean(KEY_AUTO_SYNC_ITEMS_CHANGE, false)
    fun setAutoSyncItemsOnChange(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SYNC_ITEMS_CHANGE, v).apply()

    /** 退出 App 前自动上传记物（退出前自动同步）— 兼容旧版本地键 */
    fun autoSyncItemsOnExit(): Boolean =
        if (sp.contains(KEY_AUTO_SYNC_ITEMS_EXIT)) sp.getBoolean(KEY_AUTO_SYNC_ITEMS_EXIT, false)
        else sp.getBoolean(KEY_AUTO_SYNC_ITEMS_LEGACY, false)
    fun setAutoSyncItemsOnExit(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SYNC_ITEMS_EXIT, v).apply()

    /** 每日同步次数上限（仅计自动同步），0 = 无限制 */
    fun dailySyncLimit(): Int = sp.getInt(KEY_DAILY_SYNC_LIMIT, 0)
    fun setDailySyncLimit(v: Int) = sp.edit().putInt(KEY_DAILY_SYNC_LIMIT, v).apply()

    /** 物品临期阈值（天）：到期日剩余 ≤ 该值视为「临期」，默认 30 天 */
    fun expirySoonDays(): Int = sp.getInt(KEY_EXPIRY_SOON_DAYS, 30)
    fun setExpirySoonDays(v: Int) = sp.edit().putInt(KEY_EXPIRY_SOON_DAYS, v).apply()

    // ---------- 物品消息提醒（铃铛角标 / 消息中心已读状态） ----------
    /** 已读消息 key 集合 */
    fun itemNoticeReadKeys(): Set<String> =
        sp.getStringSet(KEY_ITEM_NOTICE_READ, emptySet()) ?: emptySet()

    /** 标记消息已读（与已有已读集合取并集，避免清掉旧记录） */
    fun markItemNoticesRead(keys: Collection<String>) {
        if (keys.isEmpty()) return
        sp.edit().putStringSet(KEY_ITEM_NOTICE_READ, itemNoticeReadKeys() + keys).apply()
    }

    /** 消息首次出现时间：同一条消息保持首次时间，不随每次进入页面变化 */
    fun rememberItemNoticeFirstAt(key: String): Long {
        val k = KEY_ITEM_NOTICE_AT_PREFIX + key
        val existing = if (sp.contains(k)) sp.getLong(k, 0L) else 0L
        if (existing > 0) return existing
        val now = System.currentTimeMillis()
        sp.edit().putLong(k, now).apply()
        return now
    }

    /** 今日已自动同步次数（跨天自动归零） */
    fun todaySyncCount(): Int {
        val today = LocalDate.now().toString()
        if (sp.getString(KEY_SYNC_DATE, "") != today) return 0
        return sp.getInt(KEY_SYNC_COUNT, 0)
    }

    /** 自动同步成功一次后记账（跨天归零重计） */
    fun recordAutoSync() {
        val today = LocalDate.now().toString()
        val count = if (sp.getString(KEY_SYNC_DATE, "") == today) sp.getInt(KEY_SYNC_COUNT, 0) else 0
        sp.edit().putString(KEY_SYNC_DATE, today).putInt(KEY_SYNC_COUNT, count + 1).apply()
    }

    companion object {
        private const val KEY_AUTO_SAVE_SCAN = "auto_save_scan_attachment"
        private const val KEY_BACKUP_ATTACHMENTS = "backup_include_attachments"
        private const val KEY_STAT_ROLLUP = "stat_rollup_to_parent"
        private const val KEY_SHOW_BILL_TIME = "show_bill_time"
        private const val KEY_SHOW_NAV_LABELS = "show_nav_labels"
        private const val KEY_FONT_SCALE_LEVEL = "font_scale_level"
        private const val KEY_AUTO_SYNC_BILLS_CHANGE = "auto_sync_bills_on_change_v2"
        private const val KEY_AUTO_SYNC_BILLS_EXIT = "auto_sync_bills_on_exit"
        private const val KEY_AUTO_SYNC_ITEMS_CHANGE = "auto_sync_items_on_change"
        private const val KEY_AUTO_SYNC_ITEMS_EXIT = "auto_sync_items_on_exit_v2"
        // 旧版键（仅用于读取兼容）
        private const val KEY_AUTO_SYNC_BILLS_LEGACY = "auto_sync_bills_on_change"
        private const val KEY_AUTO_SYNC_ITEMS_LEGACY = "auto_sync_items_on_exit"
        private const val KEY_DAILY_SYNC_LIMIT = "daily_sync_limit"
        private const val KEY_SYNC_DATE = "sync_count_date"
        private const val KEY_SYNC_COUNT = "sync_count_today"
        private const val KEY_EXPIRY_SOON_DAYS = "expiry_soon_days"
        private const val KEY_ITEM_NOTICE_READ = "item_notice_read_keys"
        const val KEY_ITEM_NOTICE_AT_PREFIX = "item_notice_at_"
    }
}
