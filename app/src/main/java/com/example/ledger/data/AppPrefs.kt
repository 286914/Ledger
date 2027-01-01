package com.example.ledger.data

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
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
 * - simpleCategoryLabels：分类精简，二级分类账单不显示所属一级分类。
 * - amountColorMode：金额颜色方案（0=支出红/收入绿 1=支出绿/收入红）。
 * - showCalendarLunar：日历格子与当日汇总是否显示农历信息。
 * - monthlyBudget：每月支出预算金额（0=未设置）。
 * - appPasswordHash / appPasswordLength：应用启动密码（统一 6 位数字，加盐 SHA-256 存储；兼容旧版短密码解锁）。
 * - appBiometricEnabled：是否允许用指纹识别快速解锁（需先设置密码且设备支持）。
 * - autoLockDelayMinutes：切到后台后自动锁定延迟（0=立即，1/5/15 分钟）。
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

    /** 分类精简：有二级分类的账单只显示二级分类名 */
    fun simpleCategoryLabels(): Boolean = sp.getBoolean(KEY_SIMPLE_CATEGORY_LABELS, false)
    fun setSimpleCategoryLabels(v: Boolean) = sp.edit().putBoolean(KEY_SIMPLE_CATEGORY_LABELS, v).apply()

    /** 金额颜色方案：0=支出红/收入绿，1=支出绿/收入红 */
    fun amountColorMode(): Int = sp.getInt(KEY_AMOUNT_COLOR_MODE, 0).coerceIn(0, 1)
    fun setAmountColorMode(v: Int) = sp.edit().putInt(KEY_AMOUNT_COLOR_MODE, v.coerceIn(0, 1)).apply()

    /** 日历是否显示农历信息（含节日、节气） */
    fun showCalendarLunar(): Boolean = sp.getBoolean(KEY_SHOW_CALENDAR_LUNAR, false)
    fun setShowCalendarLunar(v: Boolean) = sp.edit().putBoolean(KEY_SHOW_CALENDAR_LUNAR, v).apply()

    /** 每月支出预算金额，0=未设置 */
    fun monthlyBudget(): Double = sp.getFloat(KEY_MONTHLY_BUDGET, 0f).toDouble().coerceAtLeast(0.0)
    fun setMonthlyBudget(v: Double) = sp.edit().putFloat(KEY_MONTHLY_BUDGET, v.coerceAtLeast(0.0).toFloat()).apply()

    /** 记账默认收支账户 id，0=不预设（未指定账户）；在「我的 → 资产」中修改后立即生效 */
    fun defaultAccountId(): Long = sp.getLong(KEY_DEFAULT_ACCOUNT_ID, 0L)
    fun setDefaultAccountId(v: Long) = sp.edit().putLong(KEY_DEFAULT_ACCOUNT_ID, v.coerceAtLeast(0L)).apply()

    // ---------- 应用密码保护 ----------
    /** 是否已设置应用启动密码 */
    fun hasAppPassword(): Boolean = appPasswordHash().isNotBlank()

    /** 密码位数（用于解锁界面显示对应数量的圆点），未设置时返回 0；旧版 4/5 位密码仍按原长度解锁 */
    fun appPasswordLength(): Int = sp.getInt(KEY_APP_PASSWORD_LENGTH, 0).coerceIn(0, 6)

    /** 是否已开启指纹识别快速解锁（依赖密码保护） */
    fun biometricEnabled(): Boolean = sp.getBoolean(KEY_APP_BIOMETRIC_ENABLED, false)
    fun setBiometricEnabled(v: Boolean) = sp.edit().putBoolean(KEY_APP_BIOMETRIC_ENABLED, v).apply()

    /** 切到后台后自动锁定延迟：0=立即，1/5/15 分钟 */
    fun autoLockDelayMinutes(): Int = sp.getInt(KEY_AUTO_LOCK_DELAY, 0).let {
        if (it in setOf(0, 1, 5, 15)) it else 0
    }
    fun setAutoLockDelayMinutes(v: Int) =
        sp.edit().putInt(KEY_AUTO_LOCK_DELAY, if (v in setOf(0, 1, 5, 15)) v else 0).apply()

    /** 设置/修改密码：固定 6 位纯数字，保存「随机盐:SHA-256(盐+密码)」，不存明文 */
    fun setAppPassword(plain: String) {
        if (plain.length != 6 || !plain.all { it.isDigit() }) return
        val salt = ByteArray(8).also { SecureRandom().nextBytes(it) }.toHex()
        val hash = sha256(salt + plain)
        sp.edit()
            .putString(KEY_APP_PASSWORD_HASH, "$salt:$hash")
            .putInt(KEY_APP_PASSWORD_LENGTH, plain.length)
            .apply()
    }

    /** 关闭密码保护（同时关闭生物识别解锁） */
    fun clearAppPassword() {
        sp.edit()
            .remove(KEY_APP_PASSWORD_HASH)
            .putInt(KEY_APP_PASSWORD_LENGTH, 0)
            .putBoolean(KEY_APP_BIOMETRIC_ENABLED, false)
            .apply()
    }

    /** 校验解锁密码是否正确 */
    fun verifyAppPassword(plain: String): Boolean {
        val stored = appPasswordHash()
        if (stored.isBlank() || plain.isEmpty()) return false
        val parts = stored.split(":", limit = 2)
        if (parts.size != 2) return false
        return sha256(parts[0] + plain).equals(parts[1], ignoreCase = true)
    }

    private fun appPasswordHash(): String = sp.getString(KEY_APP_PASSWORD_HASH, "").orEmpty()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 历史账单标签（供输入时快捷点选） */
    fun tagHistory(): Set<String> = sp.getStringSet(KEY_TAG_HISTORY, emptySet()) ?: emptySet()
    fun rememberTags(tags: Collection<String>) {
        if (tags.isEmpty()) return
        val merged = tagHistory() + tags.map { it.trim() }.filter { it.isNotEmpty() }
        // 限制历史标签数量，避免长期批量导入让偏好文件无限膨胀
        val limited = if (merged.size > 300) merged.sorted().take(300).toSet() else merged
        sp.edit().putStringSet(KEY_TAG_HISTORY, limited).apply()
    }

    /** 覆盖历史标签集合（标签管理页新增/重命名/删除时使用） */
    fun setTagHistory(tags: Collection<String>) {
        val clean = tags.map { it.trim().replace("#", "") }.filter { it.isNotEmpty() }.toSet()
        sp.edit().putStringSet(KEY_TAG_HISTORY, clean).apply()
    }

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

    /** 退出 App 前：应用设置有修改时自动备份到云端 */
    fun autoSyncSettingsOnExit(): Boolean = sp.getBoolean(KEY_AUTO_SYNC_SETTINGS_EXIT, false)
    fun setAutoSyncSettingsOnExit(v: Boolean) = sp.edit().putBoolean(KEY_AUTO_SYNC_SETTINGS_EXIT, v).apply()

    /** 最近一次成功上传到云端的应用设置指纹（用于判断是否有修改） */
    fun lastSettingsSyncHash(): String = sp.getString(KEY_LAST_SETTINGS_SYNC_HASH, "") ?: ""
    fun setLastSettingsSyncHash(hash: String) = sp.edit().putString(KEY_LAST_SETTINGS_SYNC_HASH, hash).apply()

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
        private const val KEY_SIMPLE_CATEGORY_LABELS = "simple_category_labels"
        private const val KEY_AMOUNT_COLOR_MODE = "amount_color_mode"
        private const val KEY_SHOW_CALENDAR_LUNAR = "show_calendar_lunar"
        private const val KEY_MONTHLY_BUDGET = "monthly_budget"
        private const val KEY_DEFAULT_ACCOUNT_ID = "default_account_id"
        private const val KEY_TAG_HISTORY = "tag_history"
        private const val KEY_APP_PASSWORD_HASH = "app_password_hash"
        private const val KEY_APP_PASSWORD_LENGTH = "app_password_length"
        private const val KEY_APP_BIOMETRIC_ENABLED = "app_biometric_enabled"
        private const val KEY_AUTO_LOCK_DELAY = "auto_lock_delay_minutes"
        private const val KEY_AUTO_SYNC_BILLS_CHANGE = "auto_sync_bills_on_change_v2"
        private const val KEY_AUTO_SYNC_BILLS_EXIT = "auto_sync_bills_on_exit"
        private const val KEY_AUTO_SYNC_ITEMS_CHANGE = "auto_sync_items_on_change"
        private const val KEY_AUTO_SYNC_ITEMS_EXIT = "auto_sync_items_on_exit_v2"
        // 旧版键（仅用于读取兼容）
        private const val KEY_AUTO_SYNC_BILLS_LEGACY = "auto_sync_bills_on_change"
        private const val KEY_AUTO_SYNC_ITEMS_LEGACY = "auto_sync_items_on_exit"
        private const val KEY_AUTO_SYNC_SETTINGS_EXIT = "auto_sync_settings_on_exit"
        private const val KEY_LAST_SETTINGS_SYNC_HASH = "last_settings_sync_hash"
        private const val KEY_DAILY_SYNC_LIMIT = "daily_sync_limit"
        private const val KEY_SYNC_DATE = "sync_count_date"
        private const val KEY_SYNC_COUNT = "sync_count_today"
        private const val KEY_EXPIRY_SOON_DAYS = "expiry_soon_days"
        private const val KEY_ITEM_NOTICE_READ = "item_notice_read_keys"
        const val KEY_ITEM_NOTICE_AT_PREFIX = "item_notice_at_"
    }
}
