package com.example.ledger.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ledger.data.*
import com.example.ledger.reminder.ItemReminder
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class CategoryStat(val category: Category, val amount: Double, val ratio: Float)
data class MonthStats(
    val income: Double, val expense: Double,
    val expenseStats: List<CategoryStat>, val incomeStats: List<CategoryStat>
)

data class ImportResult(
    val categories: Int,
    val records: Int,
    val catErrors: Int,
    val recErrors: Int,
    val skippedRecords: Int = 0,
    val attachments: Int = 0,
    val itemCategories: Int = 0,
    val items: Int = 0
)

/** 导入范围：账单 / 记物 / 全部（兼容旧的全量备份） */
enum class ImportScope { BILLS, ITEMS, ALL }

/** 附件管理：一张图片文件及其引用状态 */
data class AttachmentFileInfo(
    val path: String,
    val name: String,
    val size: Long,
    val referenced: Boolean,        // 是否被数据库记录引用
    val ownerLabel: String = "",    // 引用方描述（物品名 / 账单金额）
    val ownerId: Long = 0L,         // 引用方记录 id（账单 id / 物品 id），用于跳转
    val ownerKind: Int = 0          // 0=账单 1=物品
)

/** 导入批次展示模型：账单数量与金额实时从 records 计算，删除单笔后不会显示过期数字。 */
data class ImportBatchInfo(
    val batch: ImportBatch,
    val count: Int,
    val expense: Double,
    val income: Double
)

enum class StatPeriod { MONTH, YEAR, CUSTOM }

/** [from, to) 左闭右开的时间区间，to 本身不包含 */
data class TimeRange(val from: Long, val to: Long)

/** 某一天的收支汇总，用于日历格子标记 */
data class DaySummary(val expense: Double, val income: Double, val count: Int)

/** 账户实时余额：signedBalance 为带符号余额（资产正、负债负），displayBalance 为展示余额（负债显示为正欠款） */
data class AccountBalance(
    val account: AccountEntity,
    val signedBalance: Double,
    val displayBalance: Double
)

/** 资产总览：总资产 / 总负债 / 净资产，以及按账户类型的占比汇总 */
data class AssetSummary(
    val totalAssets: Double = 0.0,
    val totalLiabilities: Double = 0.0,
    val netWorth: Double = 0.0,
    val assetByType: List<Pair<Int, Double>> = emptyList(),
    val liabilityByType: List<Pair<Int, Double>> = emptyList()
)

/**
 * 把一组账单按分类聚合成收支统计。明细页与统计页共用。
 * @param rollUpToParent true=二级分类归并到一级分类统计；false=按实际账单分类（含二级）统计
 */
fun buildStats(recs: List<RecordEntity>, cats: List<Category>, rollUpToParent: Boolean = false): MonthStats {
    // 「不计入收支」的账单不参与任何收支统计与分类占比
    val statRecs = recs.filter { !it.excludeFromStats }
    // 一次构建 id->分类 索引，替代对每个账单/分组做 O(n) 的 cats.find
    val catMap = cats.associateBy { it.id }
    val expense = statRecs.filter { it.type == 0 }.sumOf { it.amount }
    val income = statRecs.filter { it.type == 1 }.sumOf { it.amount }
    fun keyOf(id: Long): Long {
        if (!rollUpToParent) return id
        val c = catMap[id]
        return if (c != null && c.parentId != 0L) c.parentId else id
    }
    fun build(type: Int, total: Double) = statRecs.filter { it.type == type }
        .groupBy { keyOf(it.categoryId) }
        .mapNotNull { (id, items) ->
            catMap[id]?.let { c ->
                val sum = items.sumOf { it.amount }
                CategoryStat(c, sum, if (total > 0) (sum / total).toFloat() else 0f)
            }
        }.sortedByDescending { it.amount }
    return MonthStats(income, expense, build(0, expense), build(1, income))
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = LedgerDatabase.get(app).dao()
    // 核心共享流（账单/分类/统计/日历）用 Eagerly 常驻：本 App 是单 ViewModel（Activity 级），
    // 导航切换不会销毁它。若用 WhileSubscribed，切页时订阅者短暂清零会取消 Room 查询，
    // 返回时重新查库 + 重算所有 combine/groupBy，正是"切换卡顿、明细加载慢"的根因。
    private val eager = SharingStarted.Eagerly
    // 页面级、按 id 查询的流（附件）仍按需订阅即可，避免每条账单都常驻一个查询
    private val sub = SharingStarted.WhileSubscribed(1000)
    private val zone = ZoneId.systemDefault()
    private val webDavStore = WebDavConfigStore(app)
    private val visionStore = VisionConfigStore(app)
    private val textVisionStore = TextVisionConfigStore(app)
    private val customProviderStore = CustomProviderStore(app)
    private val appPrefs = AppPrefs(app)

    init {
        // 启动后台清理临时缓存、孤儿图片与 WAL，避免「用户数据和缓存」无限制膨胀
        viewModelScope.launch(Dispatchers.IO) {
            migrateLegacyExclusionFlags()
            cleanupStorage()
        }
    }

    /** 一次性把旧版 SharedPreferences 的 {id}_noExpense / {id}_noBudget 标记迁移到 Room，避免老用户设置丢失 */
    private suspend fun migrateLegacyExclusionFlags() {
        val extras = getApplication<Application>()
            .getSharedPreferences("record_detail_extras", Application.MODE_PRIVATE)
        val statsIds = mutableSetOf<Long>()
        val budgetIds = mutableSetOf<Long>()
        extras.all.forEach { (k, v) ->
            if (v != true) return@forEach
            if (k.endsWith("_noExpense")) k.removeSuffix("_noExpense").toLongOrNull()?.let { statsIds += it }
            if (k.endsWith("_noBudget")) k.removeSuffix("_noBudget").toLongOrNull()?.let { budgetIds += it }
        }
        if (statsIds.isEmpty() && budgetIds.isEmpty()) return
        if (statsIds.isNotEmpty()) dao.setRecordsExcludeFromStats(statsIds.toList(), true)
        if (budgetIds.isNotEmpty()) dao.setRecordsExcludeFromBudget(budgetIds.toList(), true)
        extras.edit().apply {
            statsIds.forEach { remove("${it}_noExpense") }
            budgetIds.forEach { remove("${it}_noBudget") }
        }.apply()
    }

    /** 临时缓存每次启动都清；孤儿图片与 WAL 每 24 小时深度清理一次 */
    private suspend fun cleanupStorage() {
        val ctx = getApplication<Application>()
        val now = System.currentTimeMillis()
        listOf(File(ctx.cacheDir, "images"), File(ctx.cacheDir, "updates")).forEach { dir ->
            runCatching { dir.listFiles()?.forEach { runCatching { it.delete() } } }
        }
        val pref = ctx.getSharedPreferences("ledger_maintenance", android.content.Context.MODE_PRIVATE)
        if (now - pref.getLong("last_cleanup", 0L) < 24L * 60 * 60 * 1000) return
        runCatching {
            val cutoff = now - 24L * 60 * 60 * 1000
            val attachmentPaths = dao.allAttachmentsOnce().map { it.filePath }.toSet()
            File(ctx.filesDir, "attachments").listFiles()
                ?.filter { it.isFile && it.lastModified() < cutoff && it.absolutePath !in attachmentPaths }
                ?.forEach { runCatching { it.delete() } }
            val itemPaths = dao.allItemsOnce().mapNotNull { it.imagePath.ifBlank { null } }.toSet()
            File(ctx.filesDir, "items").listFiles()
                ?.filter { it.isFile && it.lastModified() < cutoff && it.absolutePath !in itemPaths }
                ?.forEach { runCatching { it.delete() } }
            // 截断 WAL，避免 -wal 文件长期积压占用空间
            LedgerDatabase.get(ctx).openHelper.writableDatabase.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            pref.edit().putLong("last_cleanup", now).apply()
        }
    }

    /** 商家备注 → 固定分类规则（本机存储，识别时自动套用） */
    val merchantRules = MerchantRuleStore(app)

    // ---------- 全屏分类选择页回传（type + 分类id）----------
    // 用 StateFlow 而非 SharedFlow：跳转全屏分类页时调用方订阅会销毁，
    // SharedFlow 无 replay 导致 emit 时无人订阅、结果丢失（分类改不了）。
    // StateFlow 会保留最近一次选择，返回后 collect 立即拿到并消费。
    data class CatPick(val type: Int, val catId: Long)
    private val _catPick = MutableStateFlow<CatPick?>(null)
    val catPick: StateFlow<CatPick?> = _catPick.asStateFlow()
    fun submitCatPick(type: Int, catId: Long) { _catPick.value = CatPick(type, catId) }
    fun consumeCatPick() { _catPick.value = null }

    // ---------- 全局开关 ----------
    private val _autoSaveScanAttachment = MutableStateFlow(appPrefs.autoSaveScanAttachment())
    val autoSaveScanAttachment: StateFlow<Boolean> = _autoSaveScanAttachment.asStateFlow()

    fun setAutoSaveScanAttachment(v: Boolean) {
        appPrefs.setAutoSaveScanAttachment(v)
        _autoSaveScanAttachment.value = v
    }

    private val _includeAttachmentsInBackup = MutableStateFlow(appPrefs.includeAttachmentsInBackup())
    val includeAttachmentsInBackup: StateFlow<Boolean> = _includeAttachmentsInBackup.asStateFlow()

    fun setIncludeAttachmentsInBackup(v: Boolean) {
        appPrefs.setIncludeAttachmentsInBackup(v)
        _includeAttachmentsInBackup.value = v
    }

    private val _statRollUpToParent = MutableStateFlow(appPrefs.statRollUpToParent())
    val statRollUpToParent: StateFlow<Boolean> = _statRollUpToParent.asStateFlow()

    fun setStatRollUpToParent(v: Boolean) {
        appPrefs.setStatRollUpToParent(v)
        _statRollUpToParent.value = v
    }

    /** 明细列表是否显示账单时间（HH:mm） */
    private val _showBillTime = MutableStateFlow(appPrefs.showBillTime())
    val showBillTime: StateFlow<Boolean> = _showBillTime.asStateFlow()
    fun setShowBillTime(v: Boolean) {
        appPrefs.setShowBillTime(v)
        _showBillTime.value = v
    }

    /** 底部导航栏是否显示文字标签 */
    private val _showNavLabels = MutableStateFlow(appPrefs.showNavLabels())
    val showNavLabels: StateFlow<Boolean> = _showNavLabels.asStateFlow()
    fun setShowNavLabels(v: Boolean) {
        appPrefs.setShowNavLabels(v)
        _showNavLabels.value = v
    }

    /** 应用内字体大小档位：0=小 1=标准 2=大 3=超大 4=特大 */
    private val _fontScaleLevel = MutableStateFlow(appPrefs.fontScaleLevel())
    val fontScaleLevel: StateFlow<Int> = _fontScaleLevel.asStateFlow()
    fun setFontScaleLevel(v: Int) {
        appPrefs.setFontScaleLevel(v)
        _fontScaleLevel.value = v
    }

    /** 分类精简：二级分类账单不显示所属一级分类 */
    private val _simpleCategoryLabels = MutableStateFlow(appPrefs.simpleCategoryLabels())
    val simpleCategoryLabels: StateFlow<Boolean> = _simpleCategoryLabels.asStateFlow()
    fun setSimpleCategoryLabels(v: Boolean) {
        appPrefs.setSimpleCategoryLabels(v)
        _simpleCategoryLabels.value = v
    }

    /** 金额颜色方案：0=支出红/收入绿，1=支出绿/收入红 */
    private val _amountColorMode = MutableStateFlow(appPrefs.amountColorMode())
    val amountColorMode: StateFlow<Int> = _amountColorMode.asStateFlow()
    fun setAmountColorMode(v: Int) {
        appPrefs.setAmountColorMode(v)
        _amountColorMode.value = v
    }

    /** 日历是否显示农历信息 */
    private val _showCalendarLunar = MutableStateFlow(appPrefs.showCalendarLunar())
    val showCalendarLunar: StateFlow<Boolean> = _showCalendarLunar.asStateFlow()
    fun setShowCalendarLunar(v: Boolean) {
        appPrefs.setShowCalendarLunar(v)
        _showCalendarLunar.value = v
    }

    // ---------- 应用密码保护 ----------
    private val _appPasswordEnabled = MutableStateFlow(appPrefs.hasAppPassword())
    val appPasswordEnabled: StateFlow<Boolean> = _appPasswordEnabled.asStateFlow()
    private val _appPasswordLength = MutableStateFlow(appPrefs.appPasswordLength())
    val appPasswordLength: StateFlow<Int> = _appPasswordLength.asStateFlow()
    private val _biometricEnabled = MutableStateFlow(appPrefs.biometricEnabled() && appPrefs.hasAppPassword())
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()
    private val _autoLockDelayMinutes = MutableStateFlow(appPrefs.autoLockDelayMinutes())
    val autoLockDelayMinutes: StateFlow<Int> = _autoLockDelayMinutes.asStateFlow()
    /** 当前是否处于锁定状态：设置密码后冷启动即为 true，解锁后置 false */
    private val _isAppLocked = MutableStateFlow(appPrefs.hasAppPassword())
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()
    private var lastBackgroundAt = 0L

    fun setAppPassword(plain: String): Boolean {
        if (plain.length != 6 || !plain.all { it.isDigit() }) return false
        appPrefs.setAppPassword(plain)
        _appPasswordEnabled.value = true
        _appPasswordLength.value = plain.length
        _isAppLocked.value = false
        return true
    }

    fun clearAppPassword() {
        appPrefs.clearAppPassword()
        _appPasswordEnabled.value = false
        _appPasswordLength.value = 0
        _biometricEnabled.value = false
        _isAppLocked.value = false
    }

    fun verifyAppPassword(plain: String): Boolean = appPrefs.verifyAppPassword(plain)

    /** 开启/关闭指纹识别快速解锁（必须在密码保护开启状态下） */
    fun setBiometricEnabled(v: Boolean) {
        val enable = v && appPrefs.hasAppPassword()
        appPrefs.setBiometricEnabled(enable)
        _biometricEnabled.value = enable
    }

    fun setAutoLockDelayMinutes(v: Int) {
        appPrefs.setAutoLockDelayMinutes(v)
        _autoLockDelayMinutes.value = appPrefs.autoLockDelayMinutes()
    }

    fun unlockApp() { _isAppLocked.value = false }

    /** Activity 切到后台：立即锁定模式下马上上锁，并记录时间供延迟模式判断 */
    fun onAppBackgrounded() {
        if (!appPrefs.hasAppPassword()) return
        lastBackgroundAt = System.currentTimeMillis()
        if (appPrefs.autoLockDelayMinutes() == 0) _isAppLocked.value = true
    }

    /** Activity 回到前台：超过设定的后台时长后重新上锁 */
    fun onAppForegrounded() {
        if (!appPrefs.hasAppPassword()) {
            _isAppLocked.value = false
            return
        }
        val delay = appPrefs.autoLockDelayMinutes()
        if (delay > 0 && System.currentTimeMillis() - lastBackgroundAt >= delay * 60_000L) {
            _isAppLocked.value = true
        }
    }

    /** 每月支出预算金额（0=未设置） */
    private val _monthlyBudget = MutableStateFlow(appPrefs.monthlyBudget())
    val monthlyBudget: StateFlow<Double> = _monthlyBudget.asStateFlow()
    fun setMonthlyBudget(v: Double) {
        appPrefs.setMonthlyBudget(v)
        _monthlyBudget.value = v.coerceAtLeast(0.0)
    }

    /** 历史标签集合（供记账时快捷点选） */
    private val _tagHistory = MutableStateFlow(appPrefs.tagHistory())
    val tagHistory: StateFlow<Set<String>> = _tagHistory.asStateFlow()

    /** 记住用户用过的标签，供下次快捷点选 */
    fun rememberTags(tags: Collection<String>) {
        appPrefs.rememberTags(tags)
        _tagHistory.value = appPrefs.tagHistory()
    }

    /** 覆盖历史标签集合（标签管理页使用） */
    fun setTagHistory(tags: Collection<String>) {
        appPrefs.setTagHistory(tags)
        _tagHistory.value = appPrefs.tagHistory()
    }

    /** 重命名标签：同步更新历史标签、所有账单与周期规则，回调返回受影响的账单数 */
    fun renameTag(oldName: String, newName: String, onDone: ((Int) -> Unit)? = null) =
        viewModelScope.launch {
            val old = oldName.trim().replace("#", "")
            val new = newName.trim().replace("#", "").replace(Regex("[,\\s，]+"), "")
            if (old.isBlank() || new.isBlank() || old == new) return@launch
            var affected = 0
            val recordUpdates = mutableListOf<RecordEntity>()
            for (r in dao.allRecordsOnce()) {
                val list = r.tagList()
                if (old !in list) continue
                affected++
                recordUpdates += r.copy(tags = joinTags(list.map { if (it == old) new else it }))
            }
            val ruleUpdates = mutableListOf<RecurringRule>()
            for (rule in dao.recurringRules().first()) {
                val list = rule.tagList()
                if (old !in list) continue
                ruleUpdates += rule.copy(tags = joinTags(list.map { if (it == old) new else it }))
            }
            dao.updateRecords(recordUpdates)
            dao.updateRecurringRules(ruleUpdates)
            setTagHistory(_tagHistory.value.map { if (it == old) new else it } + new)
            withContext(Dispatchers.Main) { onDone?.invoke(affected) }
        }

    /** 删除标签：同步从历史标签、所有账单与周期规则中移除，回调返回受影响的账单数 */
    fun deleteTag(name: String, onDone: ((Int) -> Unit)? = null) = viewModelScope.launch {
        val clean = name.trim().replace("#", "")
        if (clean.isBlank()) return@launch
        var affected = 0
        val recordUpdates = mutableListOf<RecordEntity>()
        for (r in dao.allRecordsOnce()) {
            val list = r.tagList()
            if (clean !in list) continue
            affected++
            recordUpdates += r.copy(tags = joinTags(list.filterNot { it == clean }))
        }
        val ruleUpdates = mutableListOf<RecurringRule>()
        for (rule in dao.recurringRules().first()) {
            val list = rule.tagList()
            if (clean !in list) continue
            ruleUpdates += rule.copy(tags = joinTags(list.filterNot { it == clean }))
        }
        dao.updateRecords(recordUpdates)
        dao.updateRecurringRules(ruleUpdates)
        setTagHistory(_tagHistory.value.filterNot { it == clean })
        withContext(Dispatchers.Main) { onDone?.invoke(affected) }
    }

    // ---------- 自动同步开关（账单/记物各有：改动自动同步 + 退出前自动同步） ----------
    private val _autoSyncBillsOnChange = MutableStateFlow(appPrefs.autoSyncBillsOnChange())
    val autoSyncBillsOnChange: StateFlow<Boolean> = _autoSyncBillsOnChange.asStateFlow()
    fun setAutoSyncBillsOnChange(v: Boolean) {
        appPrefs.setAutoSyncBillsOnChange(v); _autoSyncBillsOnChange.value = v
    }

    private val _autoSyncBillsOnExit = MutableStateFlow(appPrefs.autoSyncBillsOnExit())
    val autoSyncBillsOnExit: StateFlow<Boolean> = _autoSyncBillsOnExit.asStateFlow()
    fun setAutoSyncBillsOnExit(v: Boolean) {
        appPrefs.setAutoSyncBillsOnExit(v); _autoSyncBillsOnExit.value = v
    }

    private val _autoSyncItemsOnChange = MutableStateFlow(appPrefs.autoSyncItemsOnChange())
    val autoSyncItemsOnChange: StateFlow<Boolean> = _autoSyncItemsOnChange.asStateFlow()
    fun setAutoSyncItemsOnChange(v: Boolean) {
        appPrefs.setAutoSyncItemsOnChange(v); _autoSyncItemsOnChange.value = v
    }

    private val _autoSyncItemsOnExit = MutableStateFlow(appPrefs.autoSyncItemsOnExit())
    val autoSyncItemsOnExit: StateFlow<Boolean> = _autoSyncItemsOnExit.asStateFlow()
    fun setAutoSyncItemsOnExit(v: Boolean) {
        appPrefs.setAutoSyncItemsOnExit(v); _autoSyncItemsOnExit.value = v
    }

    private val _autoSyncSettingsOnExit = MutableStateFlow(appPrefs.autoSyncSettingsOnExit())
    val autoSyncSettingsOnExit: StateFlow<Boolean> = _autoSyncSettingsOnExit.asStateFlow()
    fun setAutoSyncSettingsOnExit(v: Boolean) {
        appPrefs.setAutoSyncSettingsOnExit(v); _autoSyncSettingsOnExit.value = v
    }

    private val _dailySyncLimit = MutableStateFlow(appPrefs.dailySyncLimit())
    val dailySyncLimit: StateFlow<Int> = _dailySyncLimit.asStateFlow()
    fun setDailySyncLimit(v: Int) {
        appPrefs.setDailySyncLimit(v); _dailySyncLimit.value = v
    }

    private val _todaySyncCount = MutableStateFlow(appPrefs.todaySyncCount())
    val todaySyncCount: StateFlow<Int> = _todaySyncCount.asStateFlow()

    // 物品临期阈值（天）：到期日剩余 ≤ 该值视为临期
    private val _expirySoonDays = MutableStateFlow(appPrefs.expirySoonDays())
    val expirySoonDays: StateFlow<Int> = _expirySoonDays.asStateFlow()
    fun setExpirySoonDays(v: Int) {
        appPrefs.setExpirySoonDays(v); _expirySoonDays.value = v
    }

    /** 从「应用设置备份」恢复后，把 SharedPreferences 的最新值同步到所有 StateFlow 与内存缓存 */
    fun reloadAppSettings() {
        merchantRules.invalidate()
        _autoSaveScanAttachment.value = appPrefs.autoSaveScanAttachment()
        _includeAttachmentsInBackup.value = appPrefs.includeAttachmentsInBackup()
        _statRollUpToParent.value = appPrefs.statRollUpToParent()
        _showBillTime.value = appPrefs.showBillTime()
        _showNavLabels.value = appPrefs.showNavLabels()
        _fontScaleLevel.value = appPrefs.fontScaleLevel()
        _simpleCategoryLabels.value = appPrefs.simpleCategoryLabels()
        _amountColorMode.value = appPrefs.amountColorMode()
        _showCalendarLunar.value = appPrefs.showCalendarLunar()
        _appPasswordEnabled.value = appPrefs.hasAppPassword()
        _appPasswordLength.value = appPrefs.appPasswordLength()
        _biometricEnabled.value = appPrefs.biometricEnabled() && appPrefs.hasAppPassword()
        _autoLockDelayMinutes.value = appPrefs.autoLockDelayMinutes()
        _monthlyBudget.value = appPrefs.monthlyBudget()
        _tagHistory.value = appPrefs.tagHistory()
        _autoSyncBillsOnChange.value = appPrefs.autoSyncBillsOnChange()
        _autoSyncBillsOnExit.value = appPrefs.autoSyncBillsOnExit()
        _autoSyncItemsOnChange.value = appPrefs.autoSyncItemsOnChange()
        _autoSyncItemsOnExit.value = appPrefs.autoSyncItemsOnExit()
        _autoSyncSettingsOnExit.value = appPrefs.autoSyncSettingsOnExit()
        _dailySyncLimit.value = appPrefs.dailySyncLimit()
        _todaySyncCount.value = appPrefs.todaySyncCount()
        _expirySoonDays.value = appPrefs.expirySoonDays()
        _webDavConfig.value = webDavStore.load()
        _currentBookId.value = bookPrefs.getLong("current_book_id", DEFAULT_BOOK_ID)
    }

    // 到期提醒通知点击后要打开的物品 id（消费一次后清零）
    private val _openItemRequest = MutableStateFlow(0L)
    val openItemRequest: StateFlow<Long> = _openItemRequest.asStateFlow()
    fun requestOpenItem(id: Long) { _openItemRequest.value = id }
    fun consumeOpenItem() { _openItemRequest.value = 0L }

    // ---------- AI 通用：自定义服务商（识图/文本识别共用） ----------
    private val _customProviders = MutableStateFlow(customProviderStore.load())
    val customProviders: StateFlow<List<AiProvider>> = _customProviders.asStateFlow()

    fun saveCustomProviders(list: List<AiProvider>) {
        customProviderStore.save(list)
        _customProviders.value = list
    }

    // ---------- 识图记账 ----------
    private val _visionConfig = MutableStateFlow(visionStore.load())
    val visionConfig: StateFlow<VisionConfig> = _visionConfig.asStateFlow()

    fun saveVisionConfig(c: VisionConfig) {
        visionStore.save(c)
        _visionConfig.value = c
    }

    // ---------- 文本识别记账（独立配置） ----------
    private val _textVisionConfig = MutableStateFlow(textVisionStore.load())
    val textVisionConfig: StateFlow<TextVisionConfig> = _textVisionConfig.asStateFlow()

    fun saveTextVisionConfig(c: TextVisionConfig) {
        textVisionStore.save(c)
        _textVisionConfig.value = c
    }

    /** 识别图片为账单草稿（IO 线程） */
    suspend fun recognizeImage(bitmap: android.graphics.Bitmap) =
        VisionClient.recognize(_visionConfig.value, bitmap, categories.value)

    /** 识别账单描述文字为账单草稿（IO 线程） */
    suspend fun recognizeText(text: String) =
        VisionClient.recognizeText(_textVisionConfig.value, text, categories.value)

    // ---------- WebDAV 云端备份 ----------
    private val _webDavConfig = MutableStateFlow(webDavStore.load())
    val webDavConfig: StateFlow<WebDavConfig> = _webDavConfig.asStateFlow()

    fun saveWebDavConfig(c: WebDavConfig) {
        webDavStore.save(c)
        _webDavConfig.value = c
    }

    suspend fun testWebDav(c: WebDavConfig) = WebDavClient.test(c)
    suspend fun listCloudBackups(c: WebDavConfig) = WebDavClient.listBackups(c)

    /** 上传数据到云端指定文件名。scope 决定上传账单还是记物，互不包含。 */
    suspend fun uploadToCloud(
        c: WebDavConfig,
        fileName: String,
        includeAttachments: Boolean = false,
        scope: ImportScope = ImportScope.ALL
    ) = WebDavClient.upload(
        c, fileName,
        when (scope) {
            ImportScope.BILLS -> exportBillsCsv(includeAttachments)
            ImportScope.ITEMS -> exportItemsCsv(includeAttachments)
            ImportScope.ALL -> exportCsv(includeAttachments)
        }
    )

    /** 下载云端备份文本（校验文件头后交给 UI 复用导入流程） */
    suspend fun downloadFromCloud(c: WebDavConfig, fileName: String) =
        WebDavClient.download(c, fileName)

    /** 上传全量备份 Zip 到云端 */
    suspend fun uploadZipToCloud(c: WebDavConfig, fileName: String, bytes: ByteArray) =
        WebDavClient.uploadBytes(c, fileName, bytes)

    /** 下载云端全量备份 Zip */
    suspend fun downloadZipFromCloud(c: WebDavConfig, fileName: String) =
        WebDavClient.downloadBytes(c, fileName)

    /** 应用设置云端同步固定文件名（每次覆盖同一份） */
    private val appSettingsCloudFile = "ledger-app-settings-auto.json"

    /** 手动上传应用设置到云端，并记住当前指纹，避免退出前重复自动备份 */
    suspend fun uploadAppSettingsToCloud(c: WebDavConfig): String = withContext(Dispatchers.IO) {
        val json = AppSettingsBackup.exportJson(getApplication())
        WebDavClient.uploadBytes(c, appSettingsCloudFile, json.toByteArray(Charsets.UTF_8))
        appPrefs.setLastSettingsSyncHash(AppSettingsBackup.fingerprint(getApplication()))
        appSettingsCloudFile
    }

    /** 从云端恢复应用设置成功后调用，避免退出前再重复自动备份同一份设置 */
    fun markAppSettingsSynced() {
        appPrefs.setLastSettingsSyncHash(AppSettingsBackup.fingerprint(getApplication()))
    }

    /** 退出前自动备份应用设置：仅当设置相对上次云端同步有修改时上传 */
    suspend fun performAutoSyncSettings(): Boolean = withContext(Dispatchers.IO) {
        if (!autoSyncAllowed()) return@withContext false
        val cfg = _webDavConfig.value
        if (cfg.url.isBlank() || cfg.username.isBlank() || cfg.password.isBlank())
            return@withContext false
        val hash = AppSettingsBackup.fingerprint(getApplication())
        if (hash == appPrefs.lastSettingsSyncHash()) return@withContext false
        val ok = runCatching {
            val json = AppSettingsBackup.exportJson(getApplication())
            WebDavClient.uploadBytes(cfg, appSettingsCloudFile, json.toByteArray(Charsets.UTF_8))
        }.isSuccess
        if (ok) {
            appPrefs.setLastSettingsSyncHash(hash)
            appPrefs.recordAutoSync()
            _todaySyncCount.value = appPrefs.todaySyncCount()
        }
        ok
    }

    // ---------- 自动同步执行 ----------
    /** 自动同步固定文件名（每次覆盖同一份，不产生大量历史文件） */
    private fun autoFileName(scope: ImportScope) =
        if (scope == ImportScope.BILLS) "ledger-bills-auto.csv" else "ledger-items-auto.csv"

    /** 今日是否还能自动同步：limit<=0 表示无限制；返回 null 表示受次数限制已用完 */
    private fun autoSyncAllowed(): Boolean {
        val limit = _dailySyncLimit.value
        if (limit <= 0) return true
        val used = appPrefs.todaySyncCount()
        if (_todaySyncCount.value != used) _todaySyncCount.value = used
        return used < limit
    }

    /**
     * 执行一次自动同步（成功才计入每日次数）。
     * @param silent 失败时是否静默（自动同步统一静默，仅成功结果回传给 UI 提示）
     * @return true=本次确实上传成功
     */
    suspend fun performAutoSync(scope: ImportScope): Boolean = withContext(Dispatchers.IO) {
        if (!autoSyncAllowed()) return@withContext false
        val cfg = _webDavConfig.value
        if (cfg.url.isBlank() || cfg.username.isBlank() || cfg.password.isBlank())
            return@withContext false
        val ok = runCatching {
            uploadToCloud(cfg, autoFileName(scope), _includeAttachmentsInBackup.value, scope)
        }.isSuccess
        if (ok) {
            appPrefs.recordAutoSync()
            _todaySyncCount.value = appPrefs.todaySyncCount()
        }
        ok
    }

    /** 退出前自动同步（由 Activity.onStop 调用）：账单、记物与应用设置各按自己的开关执行，关闭或未配置则静默跳过 */
    fun syncOnExit() {
        if (_autoSyncBillsOnExit.value) viewModelScope.launch { performAutoSync(ImportScope.BILLS) }
        if (_autoSyncItemsOnExit.value) viewModelScope.launch { performAutoSync(ImportScope.ITEMS) }
        if (_autoSyncSettingsOnExit.value) viewModelScope.launch { performAutoSyncSettings() }
    }

    /** 刷新今日同步次数（进入云同步页时调用，确保跨天后显示归零） */
    fun refreshTodaySyncCount() {
        val n = appPrefs.todaySyncCount()
        if (_todaySyncCount.value != n) _todaySyncCount.value = n
    }

    val categories: StateFlow<List<Category>> = dao.categories().stateIn(viewModelScope, eager, emptyList())
    val allRecords: StateFlow<List<RecordEntity>> = dao.records().stateIn(viewModelScope, eager, emptyList())

    // ---------- 记物：物品与物品分类 ----------
    val itemCategories: StateFlow<List<ItemCategory>> = dao.itemCategories().stateIn(viewModelScope, eager, emptyList())
    val allItems: StateFlow<List<ItemEntity>> = dao.items().stateIn(viewModelScope, eager, emptyList())
    val allItemExtraFees: StateFlow<List<ItemExtraFeeEntity>> =
        dao.allItemExtraFees().stateIn(viewModelScope, eager, emptyList())

    /** 物品 id -> 额外费用明细列表 */
    val itemExtraFeeMap: StateFlow<Map<Long, List<ItemExtraFeeEntity>>> = allItemExtraFees
        .map { list -> list.groupBy { it.itemId } }
        .stateIn(viewModelScope, eager, emptyMap())

    fun addItemExtraFee(fee: ItemExtraFeeEntity, onDone: (() -> Unit)? = null) =
        viewModelScope.launch {
            dao.addItemExtraFee(fee)
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    fun updateItemExtraFee(fee: ItemExtraFeeEntity, onDone: (() -> Unit)? = null) =
        viewModelScope.launch {
            dao.updateItemExtraFee(fee)
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    fun deleteItemExtraFee(fee: ItemExtraFeeEntity, onDone: (() -> Unit)? = null) =
        viewModelScope.launch {
            dao.deleteItemExtraFee(fee)
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    /** 物品分类 id -> 分类 的索引 */
    val itemCategoryMap: StateFlow<Map<Long, ItemCategory>> = itemCategories.map { list ->
        list.associateBy { it.id }
    }.stateIn(viewModelScope, eager, emptyMap())

    fun addItemCategory(name: String, parentId: Long, onDone: ((Long) -> Unit)? = null) =
        viewModelScope.launch {
            val maxOrder = itemCategories.value.filter { it.parentId == parentId }
                .maxOfOrNull { it.sortOrder } ?: -1
            val preset = (DEFAULT_ITEM_CATEGORIES).firstOrNull { it.name == name.trim() }
            val id = dao.addItemCategory(
                ItemCategory(0, name.trim(), preset?.colorHex ?: "#78909C",
                    preset?.icon ?: "📦", false, maxOrder + 1, parentId)
            )
            withContext(Dispatchers.Main) { onDone?.invoke(id) }
        }

    fun updateItemCategory(c: ItemCategory) = viewModelScope.launch { dao.updateItemCategory(c) }

    /** 删除物品分类：自身或子分类下还有物品则拒绝；否则连同子分类一起删 */
    fun deleteItemCategory(c: ItemCategory, onResult: ((Boolean) -> Unit)? = null) = viewModelScope.launch {
        val children = dao.itemChildrenOf(c.id)
        val blocked = dao.countItemsInCategory(c.id) > 0 ||
            children.any { dao.countItemsInCategory(it.id) > 0 }
        if (blocked) {
            withContext(Dispatchers.Main) { onResult?.invoke(false) }
            return@launch
        }
        if (children.isNotEmpty()) dao.deleteItemCategories(children)
        dao.deleteItemCategory(c)
        withContext(Dispatchers.Main) { onResult?.invoke(true) }
    }

    /** 新增/编辑物品。图片路径为 app 内部文件路径（空=无图）。 */
    fun saveItem(item: ItemEntity, onDone: (() -> Unit)? = null) = viewModelScope.launch {
        if (item.id == 0L) dao.addItem(item) else dao.updateItem(item)
        withContext(Dispatchers.Main) { onDone?.invoke() }
    }

    /**
     * 从账单详情「记录物品」进入时保存：写入物品后与账单双向关联
     * （物品 recordId = 账单 id，账单 itemId = 物品 id）。
     * 若账单原本关联了别的物品，先解除旧物品上的引用，避免悬空 id。
     */
    fun saveItemForRecord(item: ItemEntity, recordId: Long, onDone: (() -> Unit)? = null) =
        viewModelScope.launch {
            val itemId = if (item.id == 0L) dao.addItem(item.copy(recordId = recordId))
                         else { dao.updateItem(item.copy(recordId = recordId)); item.id }
            if (recordId != 0L) {
                dao.recordById(recordId)?.let { r ->
                    if (r.itemId != 0L && r.itemId != itemId) {
                        dao.itemById(r.itemId)?.let { old -> dao.updateItem(old.copy(recordId = 0)) }
                    }
                    dao.updateRecord(r.copy(itemId = itemId))
                }
            }
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    fun deleteItem(item: ItemEntity, onDone: (() -> Unit)? = null) = viewModelScope.launch {
        // 解除关联账单上的物品引用
        if (item.recordId != 0L) dao.recordById(item.recordId)?.let { dao.updateRecord(it.copy(itemId = 0)) }
        if (item.imagePath.isNotBlank()) runCatching { File(item.imagePath).delete() }
        dao.deleteItemExtraFeesOf(item.id)
        dao.deleteItem(item)
        withContext(Dispatchers.Main) { onDone?.invoke() }
    }

    /** 批量删除物品（含图片文件与额外费用） */
    fun deleteItems(list: List<ItemEntity>, onDone: (() -> Unit)? = null) = viewModelScope.launch {
        list.forEach {
            if (it.recordId != 0L) dao.recordById(it.recordId)?.let { r -> dao.updateRecord(r.copy(itemId = 0)) }
        }
        list.forEach { if (it.imagePath.isNotBlank()) runCatching { File(it.imagePath).delete() } }
        list.forEach { dao.deleteItemExtraFeesOf(it.id) }
        dao.deleteItems(list)
        withContext(Dispatchers.Main) { onDone?.invoke() }
    }

    /** 批量把物品改到某分类 */
    suspend fun batchEditItemCategory(ids: Set<Long>, categoryId: Long): Int = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext 0
        val updated = allItems.value.filter { it.id in ids }.map { it.copy(categoryId = categoryId) }
        if (updated.isNotEmpty()) dao.updateItems(updated)
        updated.size
    }

    /** 把图片 Uri 压缩存到 app 内部 items 目录，返回路径；失败 null */
    suspend fun saveItemImage(uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
        com.example.ledger.data.ImageStorage.saveFromUri(
            getApplication(), uri, File(getApplication<Application>().filesDir, "items"), "item"
        )?.absolutePath
    }

    // ---------- 导入账单管理 ----------
    /** 每次导入生成一个批次；数量/金额由当前账单实时统计，删除单笔后自动更新。 */
    val importBatches: StateFlow<List<ImportBatchInfo>> = combine(
        dao.importBatches(), allRecords
    ) { batches, recs ->
        batches.map { b ->
            val items = recs.filter { it.importBatchId == b.id }
            ImportBatchInfo(
                batch = b,
                count = items.size,
                expense = items.filter { it.type == 0 }.sumOf { it.amount },
                income = items.filter { it.type == 1 }.sumOf { it.amount }
            )
        }
    }.stateIn(viewModelScope, eager, emptyList())

    /** 删除一个导入批次及其全部账单（含附件文件）；分类保留，避免误删仍在使用分类。 */
    fun deleteImportBatch(batch: ImportBatch) = viewModelScope.launch {
        val items = dao.recordsInBatch(batch.id)
        items.forEach { runCatching { dao.deleteAttachmentsFor(it.id) } }
        dao.deleteRecords(items)
        dao.deleteBatch(batch)
    }

    /** 清空全部导入批次及其账单；不动手动/识图账单。 */
    fun clearImportBatches() = viewModelScope.launch {
        val batches = dao.allBatchesOnce()
        batches.forEach { b ->
            dao.recordsInBatch(b.id).forEach { runCatching { dao.deleteAttachmentsFor(it.id) } }
        }
        dao.clearRecordsByBatch()
        dao.clearBatches()
    }

    /**
     * 分类 id -> 分类 的索引。列表项里用 map 查找替代 [categories] 的 O(n) 线性扫描，
     * 账单多时滚动明细是主要卡顿源。分类变动时只重建一次。
     */
    val categoryMap: StateFlow<Map<Long, Category>> = categories.map { list ->
        list.associateBy { it.id }
    }.stateIn(viewModelScope, eager, emptyMap())

    // ---------- 资产：账户 / 转账 / 余额调整 ----------
    val accounts: StateFlow<List<AccountEntity>> = dao.accounts().stateIn(viewModelScope, eager, emptyList())
    val transfers: StateFlow<List<TransferEntity>> = dao.transfers().stateIn(viewModelScope, eager, emptyList())
    val balanceAdjustments: StateFlow<List<BalanceAdjustment>> =
        dao.balanceAdjustments().stateIn(viewModelScope, eager, emptyList())

    val accountMap: StateFlow<Map<Long, AccountEntity>> = accounts.map { list ->
        list.associateBy { it.id }
    }.stateIn(viewModelScope, eager, emptyMap())

    private val _defaultAccountId = MutableStateFlow(appPrefs.defaultAccountId())
    val defaultAccountId: StateFlow<Long> = _defaultAccountId.asStateFlow()
    fun setDefaultAccountId(id: Long) {
        appPrefs.setDefaultAccountId(id)
        _defaultAccountId.value = id
    }

    /** 生效默认账户（0=未指定），随偏好/账户显隐实时变化；供各页面响应式收集 */
    val effectiveDefaultAccountIdFlow: StateFlow<Long> =
        combine(defaultAccountId, accounts) { pref, accs ->
            when {
                pref == 0L -> 0L
                accs.any { it.id == pref && !it.hidden } -> pref
                else -> accs.firstOrNull { !it.hidden }?.id ?: 0L
            }
        }.stateIn(viewModelScope, eager, 0L)

    /**
     * 账户余额 = 初始余额 + 收入 - 支出 - 转出 + 转入 + 余额调整（带符号空间）。
     * 负债账户初始欠款与支出取负，还款（转入）取正，因此 signedBalance 恒为「资产正、负债负」。
     */
    val accountBalances: StateFlow<List<AccountBalance>> = combine(
        accounts, allRecords, transfers, balanceAdjustments
    ) { accs, recs, trans, adjs ->
        accs.map { a ->
            val recDelta = recs.filter { it.accountId == a.id }.sumOf { r ->
                if (r.type == 1) r.amount else -r.amount
            }
            val transferDelta = trans.sumOf { t ->
                when {
                    t.fromAccountId == a.id && t.toAccountId == a.id -> 0.0
                    t.toAccountId == a.id -> t.amount
                    t.fromAccountId == a.id -> -t.amount
                    else -> 0.0
                }
            }
            val adjustDelta = adjs.filter { it.accountId == a.id }.sumOf { it.delta }
            val signed = a.signedInitial + recDelta + transferDelta + adjustDelta
            AccountBalance(a, signed, if (a.kind == 1) -signed else signed)
        }
    }.stateIn(viewModelScope, eager, emptyList())

    val assetSummary: StateFlow<AssetSummary> = accountBalances.map { list ->
        val visible = list.filter { !it.account.hidden }
        val assets = visible.filter { it.account.kind == 0 }
        val liabilities = visible.filter { it.account.kind == 1 }
        // 与下方分布占比口径保持一致（负余额资产账户不拉低总资产，避免占比总和≠100%）
        val totalAssets = assets.sumOf { maxOf(0.0, it.signedBalance) }
        val totalLiabilities = liabilities.sumOf { maxOf(0.0, it.displayBalance) }
        AssetSummary(
            totalAssets = totalAssets,
            totalLiabilities = totalLiabilities,
            netWorth = totalAssets - totalLiabilities,
            assetByType = assets.groupBy { it.account.type }
                .map { (type, items) -> type to items.sumOf { maxOf(0.0, it.signedBalance) } }
                .filter { it.second > 0.0 }.sortedByDescending { it.second },
            liabilityByType = liabilities.groupBy { it.account.type }
                .map { (type, items) -> type to items.sumOf { maxOf(0.0, it.displayBalance) } }
                .filter { it.second > 0.0 }.sortedByDescending { it.second }
        )
    }.stateIn(viewModelScope, eager, AssetSummary())

    /** 当前默认账户：0=未指定；失效时回退到首个未隐藏账户 */
    fun effectiveDefaultAccountId(): Long = effectiveDefaultAccountIdFlow.value

    fun saveAccount(a: AccountEntity, onDone: ((Long) -> Unit)? = null) = viewModelScope.launch {
        val id = if (a.id == 0L) {
            val maxOrder = accounts.value.maxOfOrNull { it.sortOrder } ?: -1
            dao.addAccount(a.copy(sortOrder = if (a.sortOrder == 0) maxOrder + 1 else a.sortOrder))
        } else {
            dao.updateAccount(a)
            a.id
        }
        if (id == _defaultAccountId.value && a.hidden) setDefaultAccountId(0L)
        withContext(Dispatchers.Main) { onDone?.invoke(id) }
    }

    fun setAccountHidden(a: AccountEntity, hidden: Boolean) = viewModelScope.launch {
        dao.updateAccount(a.copy(hidden = hidden))
        if (hidden && _defaultAccountId.value == a.id) setDefaultAccountId(0L)
    }

    fun moveAccount(a: AccountEntity, up: Boolean) = viewModelScope.launch {
        val sorted = accounts.value.sortedWith(compareBy<AccountEntity> { it.sortOrder }.thenBy { it.id })
        val idx = sorted.indexOfFirst { it.id == a.id }
        val swap = idx + if (up) -1 else 1
        if (idx < 0 || swap !in sorted.indices) return@launch
        val list = sorted.toMutableList()
        val tmp = list[idx]
        list[idx] = list[swap]
        list[swap] = tmp
        dao.updateAccounts(list.mapIndexed { i, item -> item.copy(sortOrder = i) })
    }

    /** 删除账户：存在账单/转账/余额调整引用时拒绝，避免余额计算失真 */
    fun deleteAccount(a: AccountEntity, onResult: ((Boolean, String) -> Unit)? = null) = viewModelScope.launch {
        val usedRecords = allRecords.value.count { it.accountId == a.id }
        val usedTransfers = transfers.value.count { it.fromAccountId == a.id || it.toAccountId == a.id }
        val usedAdjusts = balanceAdjustments.value.count { it.accountId == a.id }
        if (usedRecords > 0 || usedTransfers > 0 || usedAdjusts > 0) {
            withContext(Dispatchers.Main) {
                onResult?.invoke(false, "该账户已有 $usedRecords 笔账单、$usedTransfers 笔转账、$usedAdjusts 笔余额调整，不能删除，可改为隐藏")
            }
            return@launch
        }
        dao.deleteAccount(a)
        if (_defaultAccountId.value == a.id) setDefaultAccountId(0L)
        withContext(Dispatchers.Main) { onResult?.invoke(true, "已删除账户") }
    }

    /** 账户间转账：不计收支统计，只改变两个账户余额 */
    fun addTransfer(
        fromId: Long, toId: Long, amount: Double, timestamp: Long, note: String,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = viewModelScope.launch {
        when {
            fromId == toId -> withContext(Dispatchers.Main) { onResult?.invoke(false, "转出和转入账户不能相同") }
            amount <= 0.0 -> withContext(Dispatchers.Main) { onResult?.invoke(false, "金额必须大于 0") }
            dao.accountById(fromId) == null || dao.accountById(toId) == null ->
                withContext(Dispatchers.Main) { onResult?.invoke(false, "账户不存在") }
            else -> {
                dao.addTransfer(
                    TransferEntity(
                        fromAccountId = fromId, toAccountId = toId, amount = amount,
                        timestamp = timestamp, note = note.trim(), bookId = _currentBookId.value
                    )
                )
                withContext(Dispatchers.Main) { onResult?.invoke(true, "转账已保存") }
            }
        }
    }

    fun deleteTransfer(t: TransferEntity) = viewModelScope.launch { dao.deleteTransfer(t) }

    /** 余额调整：以「调整后展示余额」计算带符号增量，写入流水 */
    fun adjustBalance(
        accountId: Long, targetDisplay: Double, note: String,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = viewModelScope.launch {
        val acc = dao.accountById(accountId)
        if (acc == null) {
            withContext(Dispatchers.Main) { onResult?.invoke(false, "账户不存在") }
            return@launch
        }
        val currentDisplay = accountBalances.value.firstOrNull { it.account.id == accountId }?.displayBalance ?: 0.0
        val delta = if (acc.kind == 1) -(targetDisplay - currentDisplay) else (targetDisplay - currentDisplay)
        if (kotlin.math.abs(delta) < 0.001) {
            withContext(Dispatchers.Main) { onResult?.invoke(false, "余额未变化") }
            return@launch
        }
        dao.addBalanceAdjustment(BalanceAdjustment(accountId = accountId, delta = delta, note = note.trim()))
        withContext(Dispatchers.Main) { onResult?.invoke(true, "余额已调整") }
    }

    // ---------- 账本 ----------
    private val bookPrefs = app.getSharedPreferences("ledger_books_prefs", Application.MODE_PRIVATE)
    val books: StateFlow<List<LedgerBook>> = dao.books().stateIn(viewModelScope, eager, emptyList())

    private val _currentBookId = MutableStateFlow(
        bookPrefs.getLong("current_book_id", DEFAULT_BOOK_ID)
    )
    val currentBookId: StateFlow<Long> = _currentBookId.asStateFlow()

    val currentBook: StateFlow<LedgerBook?> = combine(books, currentBookId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, eager, null)

    /** 当前账本下的账单（明细/统计/日历共用） */
    val records: StateFlow<List<RecordEntity>> = combine(allRecords, currentBookId) { list, bookId ->
        list.filter { it.bookId == bookId }
    }.stateIn(viewModelScope, eager, emptyList())

    /** 当前账本下的物品（记物页共用） */
    val items: StateFlow<List<ItemEntity>> = combine(allItems, currentBookId) { list, bookId ->
        list.filter { it.bookId == bookId }
    }.stateIn(viewModelScope, eager, emptyList())

    fun setCurrentBook(id: Long) {
        _currentBookId.value = id
        bookPrefs.edit().putLong("current_book_id", id).apply()
    }

    fun addBook(b: LedgerBook, onDone: ((Long) -> Unit)? = null) = viewModelScope.launch {
        val id = dao.addBook(b)
        withContext(Dispatchers.Main) { onDone?.invoke(id) }
    }

    fun updateBook(b: LedgerBook) = viewModelScope.launch { dao.updateBook(b) }

    /** 删除账本：把该账本的账单与物品迁回日常账本后再删，避免数据丢失 */
    fun deleteBook(b: LedgerBook, onDone: (() -> Unit)? = null) = viewModelScope.launch {
        if (b.builtIn || b.id == DEFAULT_BOOK_ID) return@launch
        val affected = allRecords.value.filter { it.bookId == b.id }
        val moved = affected.map { it.copy(bookId = DEFAULT_BOOK_ID) }
        if (moved.isNotEmpty()) dao.insertRecords(moved)
        val affectedItems = allItems.value.filter { it.bookId == b.id }
        val movedItems = affectedItems.map { it.copy(bookId = DEFAULT_BOOK_ID) }
        if (movedItems.isNotEmpty()) dao.updateItems(movedItems)
        dao.deleteBook(b)
        if (_currentBookId.value == b.id) setCurrentBook(DEFAULT_BOOK_ID)
        withContext(Dispatchers.Main) { onDone?.invoke() }
    }

    // ---------- 明细页：按月 ----------
    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    /** 系统当前自然月的收支汇总，专供明细页顶部展示；与翻月/统计页状态解耦 */
    val currentMonthStats: StateFlow<MonthStats> = combine(records, categories) { list, cats ->
        val ym = YearMonth.now()
        val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        buildStats(list.filter { it.timestamp >= start && it.timestamp < end }, cats)
    }.stateIn(viewModelScope, eager, MonthStats(0.0, 0.0, emptyList(), emptyList()))

    /** 账单详情「不计入收支」开关：只影响统计口径，不影响账户余额 */
    fun setRecordExcludeFromStats(id: Long, value: Boolean) = viewModelScope.launch {
        dao.setRecordExcludeFromStats(id, value)
    }

    /** 账单详情「不计入预算」开关：只影响月度预算占用 */
    fun setRecordExcludeFromBudget(id: Long, value: Boolean) = viewModelScope.launch {
        dao.setRecordExcludeFromBudget(id, value)
    }

    /** 兼容旧调用：关闭两个开关后改为 Room 字段驱动，records 流变化会自动重算 */
    fun notifyBudgetChanged() { /* no-op: monthlyBudgetUsed 现由 records 流直接驱动 */ }

    /**
     * 本月计入预算的支出：「不计入预算」与「不计入收支」任一开启都不占用预算。
     * 依赖 monthlyBudget 触发重算，确保修改预算金额后立即刷新。
     */
    private val _budgetRevision = MutableStateFlow(0)

    val monthlyBudgetUsed: StateFlow<Double> = combine(records, monthlyBudget, _budgetRevision) { list, _, _ ->
        val ym = YearMonth.now()
        val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        list.filter {
            it.type == 0 && it.timestamp >= start && it.timestamp < end &&
                !it.excludeFromStats && !it.excludeFromBudget
        }.sumOf { it.amount }
    }.stateIn(viewModelScope, eager, 0.0)

    fun prevMonth() { _month.value = _month.value.minusMonths(1) }
    fun nextMonth() { _month.value = _month.value.plusMonths(1) }
    fun setMonth(ym: YearMonth) { _month.value = ym }

    // ---------- 统计页：月 / 年 / 自定义 ----------
    private val _statPeriod = MutableStateFlow(StatPeriod.MONTH)
    val statPeriod: StateFlow<StatPeriod> = _statPeriod.asStateFlow()

    private val _statYear = MutableStateFlow(LocalDate.now().year)
    val statYear: StateFlow<Int> = _statYear.asStateFlow()

    private val today = LocalDate.now()
    private val initialFrom = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val initialTo = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val _customRange = MutableStateFlow(TimeRange(initialFrom, initialTo))
    val customRange: StateFlow<TimeRange> = _customRange.asStateFlow()

    fun setStatPeriod(p: StatPeriod) { _statPeriod.value = p }
    fun setStatYear(year: Int) { _statYear.value = year }
    fun prevStatYear() { _statYear.value -= 1 }
    fun nextStatYear() { _statYear.value += 1 }

    /** 入参为 DateRangePicker 返回的 UTC 当日 00:00 毫秒，换算成本地时区的 [起始日 00:00, 结束日+1 00:00) */
    fun setCustomRange(fromDayMillis: Long, toDayMillis: Long) {
        val utc = java.time.ZoneOffset.UTC
        val fromDay = java.time.Instant.ofEpochMilli(fromDayMillis).atZone(utc).toLocalDate()
        val toDay = java.time.Instant.ofEpochMilli(toDayMillis).atZone(utc).toLocalDate()
        val lo = minOf(fromDay.toEpochDay(), toDay.toEpochDay())
        val hi = maxOf(fromDay.toEpochDay(), toDay.toEpochDay())
        _customRange.value = TimeRange(
            LocalDate.ofEpochDay(lo).atStartOfDay(zone).toInstant().toEpochMilli(),
            LocalDate.ofEpochDay(hi + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /** 根据当前周期算出统计区间 */
    val statRange: StateFlow<TimeRange> = combine(
        statPeriod, month, statYear, customRange
    ) { period, ym, year, custom ->
        when (period) {
            StatPeriod.MONTH -> TimeRange(
                ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            )
            StatPeriod.YEAR -> TimeRange(
                LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
                LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
            )
            StatPeriod.CUSTOM -> custom
        }
    }.stateIn(viewModelScope, eager, TimeRange(initialFrom, initialTo))

    // ---------- 统计页：账本多选（空集 = 全部账本） ----------
    private val _statBookIds = MutableStateFlow<Set<Long>>(emptySet())
    val statBookIds: StateFlow<Set<Long>> = _statBookIds.asStateFlow()

    /** 设为统计纳入的账本集合；传空集表示统计全部账本 */
    fun setStatBookIds(ids: Set<Long>) { _statBookIds.value = ids }
    /** 切换某个账本的纳入状态；空集语义是"全部"，此时点击某账本等于只看它 */
    fun toggleStatBook(id: Long) {
        val cur = _statBookIds.value
        _statBookIds.value = if (id in cur) cur - id else cur + id
    }
    /** 统计全部账本 */
    fun clearStatBooks() { _statBookIds.value = emptySet() }

    /** 纳入统计的账单：按账本集合（空=全部）+ 时间区间过滤，不依赖明细页的单一当前账本 */
    val statRecords: StateFlow<List<RecordEntity>> = combine(
        allRecords, statRange, statBookIds
    ) { list, r, bookIds ->
        list.filter { rec ->
            (bookIds.isEmpty() || rec.bookId in bookIds) &&
                rec.timestamp >= r.from && rec.timestamp < r.to
        }
    }.stateIn(viewModelScope, eager, emptyList())

    val statStats: StateFlow<MonthStats> = combine(
        statRecords, categories, statRollUpToParent
    ) { recs, cats, rollUp ->
        buildStats(recs, cats, rollUp)
    }.stateIn(viewModelScope, eager, MonthStats(0.0, 0.0, emptyList(), emptyList()))

    // ---------- 日历页 ----------
    private val _calendarMonth = MutableStateFlow(YearMonth.now())
    val calendarMonth: StateFlow<YearMonth> = _calendarMonth.asStateFlow()

    fun prevCalendarMonth() { _calendarMonth.value = _calendarMonth.value.minusMonths(1) }
    fun nextCalendarMonth() { _calendarMonth.value = _calendarMonth.value.plusMonths(1) }
    fun setCalendarMonth(ym: YearMonth) { _calendarMonth.value = ym }

    /** 当前日历月的每一天 -> 收支汇总（只有存在账单的日期才有条目） */
    val calendarDaySummaries: StateFlow<Map<LocalDate, DaySummary>> =
        combine(records, calendarMonth) { list, ym ->
            val start = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            list.filter { it.timestamp >= start && it.timestamp < end }
                .groupBy { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
                .mapValues { (_, items) ->
                    DaySummary(
                        expense = items.filter { it.type == 0 && !it.excludeFromStats }.sumOf { it.amount },
                        income = items.filter { it.type == 1 && !it.excludeFromStats }.sumOf { it.amount },
                        count = items.size
                    )
                }
        }.stateIn(viewModelScope, eager, emptyMap())

    // ---------- 账单操作 ----------
    /**
     * 添加账单。默认记入当前账本、手动方式。
     * @param imageUri 可选：把图片复制为附件并保存（识图/分享场景）。
     */
    fun addRecord(
        type: Int, categoryId: Long, amount: Double, note: String, timestamp: Long,
        bookId: Long = _currentBookId.value,
        source: Int = RecordSource.MANUAL,
        imageUri: android.net.Uri? = null,
        tags: String = "",
        accountId: Long = 0L
    ) = viewModelScope.launch {
        val cleanTags = joinTags(tags.parseTags())
        rememberTags(tags.parseTags())
        val id = dao.addRecord(
            RecordEntity(0, amount, type, categoryId, note, timestamp, bookId, source,
                tags = cleanTags, accountId = accountId)
        )
        if (imageUri != null) {
            val path = saveImageToAttachments(imageUri)
            if (path != null) dao.addAttachment(Attachment(0, id, path))
        }
    }

    /**
     * 添加账单并可同时创建关联物品（账单↔物品双向关联）。
     * itemName 非空时：创建物品（购买价=账单金额、购买日期=账单时间、账本一致），
     * 并把 recordId 写回物品、itemId 写回账单。
     */
    fun addRecordWithItem(
        type: Int, categoryId: Long, amount: Double, note: String, timestamp: Long,
        bookId: Long, source: Int, imageUri: android.net.Uri?,
        itemName: String, itemCategoryId: Long,
        tags: String = "",
        accountId: Long = 0L,
        onDone: (() -> Unit)? = null
    ) = viewModelScope.launch {
        val cleanTags = joinTags(tags.parseTags())
        rememberTags(tags.parseTags())
        val recordId = dao.addRecord(
            RecordEntity(0, amount, type, categoryId, note, timestamp, bookId, source,
                tags = cleanTags, accountId = accountId)
        )
        if (imageUri != null) {
            val path = saveImageToAttachments(imageUri)
            if (path != null) dao.addAttachment(Attachment(0, recordId, path))
        }
        if (itemName.isNotBlank()) {
            val itemId = dao.addItem(
                ItemEntity(
                    name = itemName.trim(), categoryId = itemCategoryId,
                    price = amount, purchaseDate = timestamp, note = note.trim(),
                    bookId = bookId, recordId = recordId
                )
            )
            dao.updateRecord(RecordEntity(
                id = recordId, amount = amount, type = type, categoryId = categoryId,
                note = note.trim(), timestamp = timestamp, bookId = bookId, source = source,
                importBatchId = 0, itemId = itemId, tags = cleanTags, accountId = accountId
            ))
        }
        withContext(Dispatchers.Main) { onDone?.invoke() }
    }

    /** 把某物品关联到账单（双向）。传 0 表示解除关联。 */
    fun linkItemToRecord(itemId: Long, recordId: Long, onDone: (() -> Unit)? = null) =
        viewModelScope.launch {
            val item = dao.itemById(itemId)
            val record = dao.recordById(recordId)
            if (item != null) dao.updateItem(item.copy(recordId = recordId))
            if (record != null) dao.updateRecord(record.copy(itemId = itemId))
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    fun updateRecord(r: RecordEntity) = viewModelScope.launch { dao.updateRecord(r) }

    fun deleteRecord(r: RecordEntity) = viewModelScope.launch {
        // 解除关联物品上的账单引用，避免出现指向已删账单的悬空 id
        if (r.itemId != 0L) dao.itemById(r.itemId)?.let { dao.updateItem(it.copy(recordId = 0)) }
        dao.deleteAttachmentsFor(r.id)
        dao.deleteRecord(r)
    }

    fun deleteRecords(list: List<RecordEntity>) = viewModelScope.launch {
        list.forEach {
            if (it.itemId != 0L) dao.itemById(it.itemId)?.let { item -> dao.updateItem(item.copy(recordId = 0)) }
        }
        list.forEach { dao.deleteAttachmentsFor(it.id) }
        dao.deleteRecords(list)
    }

    // ---------- 周期记账 ----------
    val recurringRules: StateFlow<List<RecurringRule>> =
        dao.recurringRules().stateIn(viewModelScope, eager, emptyList())

    fun saveRecurringRule(rule: RecurringRule, onDone: ((Long) -> Unit)? = null) =
        viewModelScope.launch {
            val id = if (rule.id == 0L) dao.addRecurringRule(rule) else {
                dao.updateRecurringRule(rule)
                rule.id
            }
            rememberTags(rule.tagList())
            withContext(Dispatchers.Main) { onDone?.invoke(id) }
        }

    fun deleteRecurringRule(rule: RecurringRule) = viewModelScope.launch {
        dao.deleteRecurringRule(rule)
    }

    fun setRecurringRuleEnabled(rule: RecurringRule, enabled: Boolean) = viewModelScope.launch {
        dao.updateRecurringRule(rule.copy(enabled = enabled))
    }

    /** 手动立即生成一笔账单，并把下次日期推进到下一周期 */
    fun generateRecurringNow(rule: RecurringRule, onDone: (() -> Unit)? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now(zone)
            val target = maxOf(today, java.time.Instant.ofEpochMilli(rule.nextDate).atZone(zone).toLocalDate())
            val ts = target.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            dao.addRecord(
                RecordEntity(0, rule.amount, rule.type, rule.categoryId, rule.note, ts,
                    rule.bookId, RecordSource.MANUAL, tags = joinTags(rule.tagList()),
                    accountId = rule.accountId)
            )
            rememberTags(rule.tagList())
            val next = rule.nextOccurrence(target, zone)
            dao.updateRecurringRule(
                rule.copy(
                    nextDate = next.atStartOfDay(zone).toInstant().toEpochMilli(),
                    lastGeneratedAt = System.currentTimeMillis()
                )
            )
            withContext(Dispatchers.Main) { onDone?.invoke() }
        }

    /**
     * 启动时补齐所有已到期的启用规则。按规则逐个周期推进直到超过今天，
     * 单条最多补 24 期，防止异常久远的起始日期一次生成过多账单。
     */
    fun processDueRecurringRules() = viewModelScope.launch(Dispatchers.IO) {
        val rules = dao.allRecurringRulesOnce().filter { it.enabled }
        if (rules.isEmpty()) return@launch
        val today = LocalDate.now(zone)
        val newRecords = mutableListOf<RecordEntity>()
        val updates = mutableListOf<RecurringRule>()
        rules.forEach { rule ->
            var cur = java.time.Instant.ofEpochMilli(rule.nextDate).atZone(zone).toLocalDate()
            var count = 0
            while (cur <= today && count < 24) {
                val ts = cur.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                newRecords.add(
                    RecordEntity(0, rule.amount, rule.type, rule.categoryId, rule.note, ts,
                        rule.bookId, RecordSource.MANUAL, tags = joinTags(rule.tagList()),
                    accountId = rule.accountId)
                )
                rememberTags(rule.tagList())
                cur = rule.nextOccurrence(cur, zone)
                count++
            }
            if (count > 0) {
                updates.add(
                    rule.copy(
                        nextDate = cur.atStartOfDay(zone).toInstant().toEpochMilli(),
                        lastGeneratedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        if (newRecords.isNotEmpty()) dao.insertRecords(newRecords)
        if (updates.isNotEmpty()) dao.updateRecurringRules(updates)
    }

    /** 按 id 集合取账单（批量操作/统计明细用） */
    suspend fun recordsByIds(ids: Set<Long>): List<RecordEntity> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) emptyList() else allRecords.value.filter { it.id in ids }
    }

    /** 对一组账单按指定字段批量修改，返回实际修改的条数 */
    suspend fun batchEdit(
        ids: Set<Long>,
        amount: Double? = null,
        categoryId: Long? = null,
        note: String? = null,
        timestamp: Long? = null,
        bookId: Long? = null,
        type: Int? = null
    ): Int = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext 0
        val targets = allRecords.value.filter { it.id in ids }
        val updated = targets.map { r ->
            r.copy(
                amount = amount ?: r.amount,
                categoryId = categoryId ?: r.categoryId,
                note = note ?: r.note,
                timestamp = timestamp ?: r.timestamp,
                bookId = bookId ?: r.bookId,
                type = type ?: r.type
            )
        }
        if (updated.isNotEmpty()) dao.updateRecords(updated)
        updated.size
    }

    /** 导出指定账单集合为通用 CSV / Excel（批量导出用） */
    suspend fun exportRecordsCsv(ids: Set<Long>, format: UniversalCsv.ExportFormat): String =
        withContext(Dispatchers.IO) {
            val recs = if (ids.isEmpty()) allRecords.value else allRecords.value.filter { it.id in ids }
            UniversalCsv.serialize(recs, dao.allCategoriesOnce(), format, dao.allAccountsOnce())
        }

    suspend fun exportRecordsExcel(ids: Set<Long>): ByteArray = withContext(Dispatchers.IO) {
        val recs = if (ids.isEmpty()) allRecords.value else allRecords.value.filter { it.id in ids }
        UniversalCsv.serializeExcel(recs, dao.allCategoriesOnce(), dao.allAccountsOnce())
    }

    // ---------- 附件 ----------
    fun attachmentsFor(recordId: Long): StateFlow<List<Attachment>> =
        dao.attachments(recordId).stateIn(viewModelScope, sub, emptyList())

    suspend fun deleteAttachment(a: Attachment) = withContext(Dispatchers.IO) {
        dao.deleteAttachment(a)
        runCatching { File(a.filePath).delete() }
    }

    /**
     * 附件管理：扫描指定目录的图片文件，标注是否被数据库引用。
     * @param kind "items"=实物主图目录，"attachments"=账单附件目录
     */
    suspend fun scanAttachmentFiles(kind: String): List<AttachmentFileInfo> = withContext(Dispatchers.IO) {
        val dir = File(getApplication<Application>().filesDir, kind)
        if (!dir.exists()) return@withContext emptyList()
        // 建立 路径 -> (归属描述, 归属id, 归属类型) 的引用表
        // ownerKind: 0=账单 1=物品
        data class Owner(val label: String, val id: Long, val kind: Int)
        val refMap: Map<String, Owner> = if (kind == "items") {
            dao.allItemsOnce().filter { it.imagePath.isNotBlank() }
                .associate { it.imagePath to Owner("物品：${it.name}", it.id, 1) }
        } else {
            val records = dao.allRecordsOnce().associateBy { it.id }
            dao.allAttachmentsOnce().associate { a ->
                val r = records[a.recordId]
                val label = r?.let { "${if (it.type == 0) "支出" else "收入"} ¥${"%.2f".format(it.amount)}" } ?: "账单 #${a.recordId}"
                a.filePath to Owner("账单：${label}", a.recordId, 0)
            }
        }
        (dir.listFiles()?.filter { it.isFile } ?: emptyList())
            .map { f ->
                val owner = refMap[f.absolutePath]
                AttachmentFileInfo(
                    path = f.absolutePath,
                    name = f.name,
                    size = f.length(),
                    referenced = owner != null,
                    ownerLabel = owner?.label ?: "",
                    ownerId = owner?.id ?: 0L,
                    ownerKind = owner?.kind ?: 0
                )
            }
            .sortedByDescending { it.size }
    }

    /** 删除一组图片文件（仅删文件，不动数据库；用于清理孤儿图片） */
    suspend fun deleteImageFiles(paths: List<String>) = withContext(Dispatchers.IO) {
        paths.forEach { runCatching { File(it).delete() } }
    }

    /** 为已存在的账单直接挂一个已落盘的附件路径 */
    suspend fun addDbAttachment(recordId: Long, path: String) = withContext(Dispatchers.IO) {
        dao.addAttachment(Attachment(0, recordId, path))
    }

    /** 把外部图片 Uri 压缩存到内部 attachments 目录，返回文件路径；失败返回 null */
    suspend fun saveImageToAttachments(uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
        com.example.ledger.data.ImageStorage.saveFromUri(
            getApplication(), uri, File(getApplication<Application>().filesDir, "attachments"), "att"
        )?.absolutePath
    }

    // ---------- 外部分享进来的图片（截图直接分享到 App 识图） ----------
    private val _externalImageUri = MutableStateFlow<android.net.Uri?>(null)
    val externalImageUri: StateFlow<android.net.Uri?> = _externalImageUri.asStateFlow()

    fun submitExternalImage(uri: android.net.Uri) { _externalImageUri.value = uri }
    fun clearExternalImage() { _externalImageUri.value = null }

    // ---------- 外部文件管理器打开 CSV/Excel 时传入的账单文件 ----------
    private val _externalImportUri = MutableStateFlow<android.net.Uri?>(null)
    val externalImportUri: StateFlow<android.net.Uri?> = _externalImportUri.asStateFlow()
    fun submitExternalImport(uri: android.net.Uri) { _externalImportUri.value = uri }
    fun clearExternalImport() { _externalImportUri.value = null }

    /** 压缩保存 Bitmap 到附件目录（识图时直接把已解码的图存下来，省一次解码） */
    suspend fun saveBitmapAttachment(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        com.example.ledger.data.ImageStorage.saveBitmap(
            bitmap, File(getApplication<Application>().filesDir, "attachments"), "att"
        )?.absolutePath
    }

    fun addCategory(c: Category) = viewModelScope.launch { dao.addCategory(c) }
    fun updateCategory(c: Category) = viewModelScope.launch { dao.updateCategory(c) }
    /** 删除分类：自身或任一子分类已关联账单则拒绝；无账单时连同子分类一起删除 */
    fun deleteCategory(c: Category) = viewModelScope.launch {
        val children = dao.childrenOf(c.id)
        if (dao.countRecordsInCategory(c.id) > 0) return@launch
        if (children.any { dao.countRecordsInCategory(it.id) > 0 }) return@launch
        if (children.isNotEmpty()) dao.deleteCategories(children)
        dao.deleteCategory(c)
    }

    /** 收集账单附件图片（含 base64） */
    private suspend fun collectAttachments(include: Boolean): List<CsvUtil.AttachmentBackup> {
        if (!include) return emptyList()
        return dao.allAttachmentsOnce().mapNotNull { a ->
            val f = File(a.filePath)
            if (!f.exists()) return@mapNotNull null
            val bytes = runCatching { f.readBytes() }.getOrNull() ?: return@mapNotNull null
            CsvUtil.AttachmentBackup(a.recordId, f.name, Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
    }

    /** 收集物品及主图（含 base64）与额外费用明细 */
    private suspend fun collectItemBackups(includeImages: Boolean): List<CsvUtil.ItemBackup> {
        val feesByItem = dao.allItemExtraFeesOnce().groupBy { it.itemId }
        return dao.allItemsOnce().map { i ->
            val fees = feesByItem[i.id].orEmpty()
            if (includeImages && i.imagePath.isNotBlank()) {
                val f = File(i.imagePath)
                val bytes = if (f.exists()) runCatching { f.readBytes() }.getOrNull() else null
                if (bytes != null) CsvUtil.ItemBackup(i, f.name, Base64.encodeToString(bytes, Base64.NO_WRAP), fees)
                else CsvUtil.ItemBackup(i, extraFees = fees)
            } else CsvUtil.ItemBackup(i, extraFees = fees)
        }
    }

    /** 账单专用备份文本（含 BOM、账本、账单分类、账单，可带附件图片；不含任何记物数据）。 */
    suspend fun exportBillsCsv(includeAttachments: Boolean = false): String = withContext(Dispatchers.IO) {
        CsvUtil.serializeBills(
            dao.allCategoriesOnce(), dao.allRecordsOnce(), dao.allBooksOnce(),
            collectAttachments(includeAttachments),
            dao.allAccountsOnce(), dao.allTransfersOnce(), dao.allBalanceAdjustmentsOnce()
        )
    }

    /** 记物专用备份文本（含 BOM、账本、物品分类、物品；可含主图，不含任何账单数据）。 */
    suspend fun exportItemsCsv(includeImages: Boolean = true): String = withContext(Dispatchers.IO) {
        CsvUtil.serializeItems(
            dao.allBooksOnce(), dao.allItemCategoriesOnce(), collectItemBackups(includeImages)
        )
    }

    /** 全量备份（账单+记物，兼容旧调用方）。 */
    suspend fun exportCsv(includeAttachments: Boolean = false): String = withContext(Dispatchers.IO) {
        CsvUtil.serialize(
            dao.allCategoriesOnce(), dao.allRecordsOnce(), dao.allBooksOnce(),
            collectAttachments(includeAttachments),
            dao.allItemCategoriesOnce(), collectItemBackups(includeAttachments),
            dao.allAccountsOnce(), dao.allTransfersOnce(), dao.allBalanceAdjustmentsOnce()
        )
    }

    /** 导出附件图片为一个 zip 字节数组；无附件返回 null。 */
    suspend fun exportAttachmentsZip(): ByteArray? = withContext(Dispatchers.IO) {
        val list = dao.allAttachmentsOnce()
        if (list.isEmpty()) return@withContext null
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            list.forEach { a ->
                val f = File(a.filePath)
                if (f.exists()) {
                    zip.putNextEntry(java.util.zip.ZipEntry("attachments/${f.name}"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        out.toByteArray()
    }

    /**
     * 导入备份。
     * @param replace true=覆盖（清空该范围后按备份原样恢复，ID 保留）；false=追加（合并分类，重映射 ID）
     * @param scope 导入范围：账单 / 记物 / 全部（ALL 用于兼容旧的全量备份）
     */
    /** 导入时按名称查找或新建账户，返回账户 id；空白名返回 0（未指定） */
    private suspend fun ensureAccountByName(name: String, type: Int = AccountType.OTHER, kind: Int = 0): Long {
        val clean = name.trim()
        if (clean.isBlank()) return 0L
        val all = dao.allAccountsOnce()
        all.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return it.id }
        val maxOrder = all.maxOfOrNull { it.sortOrder } ?: -1
        return dao.addAccount(AccountEntity(0, clean, type, kind, 0.0, sortOrder = maxOrder + 1))
    }

    suspend fun importCsv(
        text: String,
        replace: Boolean,
        scope: ImportScope = ImportScope.ALL
    ): ImportResult = withContext(Dispatchers.IO) {
        val parsed = CsvUtil.parse(text)
        val backup = parsed.data
        // 备份里可能没有账本段（旧版 v1）：补一个日常账本即可
        val booksInBackup = backup.books.ifEmpty { listOf(DEFAULT_BOOK) }
        val wantBills = scope == ImportScope.BILLS || scope == ImportScope.ALL
        val wantItems = scope == ImportScope.ITEMS || scope == ImportScope.ALL

        var resCategories = 0
        var resRecords = 0
        var resAtt = 0
        var resItemCats = 0
        var resItems = 0
        var resSkipped = 0

        // 账本按名称映射到现有账本（不新建，避免影响账本列表）；覆盖+账单范围时先重建账本
        if (replace && wantBills) {
            dao.allAttachmentsOnce().forEach { runCatching { File(it.filePath).delete() } }
            dao.clearRecords()
            dao.clearAttachments()
            dao.clearCategories()
            dao.clearCustomBooks()
            dao.clearBatches()
            dao.clearTransfers()
            dao.clearBalanceAdjustments()
            if (backup.accounts.isNotEmpty()) dao.insertAccounts(backup.accounts)
            else dao.insertAccounts(DEFAULT_ACCOUNTS)
            val restorableBooks = booksInBackup.map { b ->
                if (b.name == DEFAULT_BOOK.name) b.copy(id = DEFAULT_BOOK_ID, builtIn = true)
                else b.copy(id = if (b.id == DEFAULT_BOOK_ID) 0L else b.id)
            }
            dao.insertBooks(restorableBooks)
        }

        val bookMap = mutableMapOf<Long, Long>(DEFAULT_BOOK_ID to DEFAULT_BOOK_ID)
        val existingBooks = dao.allBooksOnce()
        booksInBackup.forEach { b ->
            if (b.name == DEFAULT_BOOK.name) { bookMap[b.id] = DEFAULT_BOOK_ID; return@forEach }
            val found = existingBooks.firstOrNull { it.name == b.name }
            if (found != null) bookMap[b.id] = found.id
        }

        // ---------- 账单范围 ----------
        if (wantBills) {
            if (replace) {
                dao.insertCategories(backup.categories)
                dao.insertRecords(backup.records)
                backup.transfers.forEach { runCatching { dao.addTransfer(it) } }
                backup.adjustments.forEach { runCatching { dao.addBalanceAdjustment(it) } }
                // 覆盖模式 id 原样保留，附件 recordId 直接对应
                val recIdMap = backup.records.associate { it.id to it.id }
                resAtt = restoreAttachments(backup.attachments, recIdMap)
                resCategories = backup.categories.size
                resRecords = backup.records.size
            } else {
                // 追加：分类做 旧 id -> 新 id 映射
                val idMap = mutableMapOf<Long, Long>()
                suspend fun ensureCategory(c: Category, mappedParent: Long): Long {
                    val existing = dao.findCategoryByName(c.name, c.type, mappedParent)
                    return if (existing != null) existing.id else
                        dao.addCategory(c.copy(id = 0, parentId = mappedParent))
                }
                // 先一级后二级，保证 parentId 能映射到新 id
                backup.categories.filter { it.parentId == 0L }.forEach { c ->
                    idMap[c.id] = ensureCategory(c, 0L)
                }
                backup.categories.filter { it.parentId != 0L }.forEach { c ->
                    idMap[c.id] = ensureCategory(c, idMap[c.parentId] ?: 0L)
                }
                val batchId = dao.addBatch(
                    ImportBatch(platform = "本地备份追加", fileName = "备份导入", bookId = _currentBookId.value)
                )
                // 账户按名称映射 / 新建，保证追加导入的账单仍能计入对应账户余额
                val accIdMap = mutableMapOf(0L to 0L)
                backup.accounts.forEach { a ->
                    accIdMap[a.id] = ensureAccountByName(a.name, a.type, a.kind)
                }
                val pairs = backup.records.mapNotNull { r ->
                    val mappedCat = idMap[r.categoryId]
                    if (mappedCat == null) {
                        resSkipped++
                        null
                    } else {
                        r to r.copy(
                            id = 0,
                            categoryId = mappedCat,
                            bookId = bookMap[r.bookId] ?: DEFAULT_BOOK_ID,
                            importBatchId = batchId,
                            accountId = accIdMap[r.accountId] ?: 0L
                        )
                    }
                }
                val newIds = dao.insertRecords(pairs.map { it.second })
                val recIdMap = pairs.mapIndexed { i, p -> p.first.id to newIds[i] }.toMap()
                backup.transfers.forEach { t ->
                    val from = accIdMap[t.fromAccountId] ?: return@forEach
                    val to = accIdMap[t.toAccountId] ?: return@forEach
                    if (from != 0L && to != 0L) {
                        dao.addTransfer(t.copy(id = 0, fromAccountId = from, toAccountId = to))
                    }
                }
                backup.adjustments.forEach { a ->
                    val acc = accIdMap[a.accountId] ?: return@forEach
                    if (acc != 0L) dao.addBalanceAdjustment(a.copy(id = 0, accountId = acc))
                }
                resAtt = restoreAttachments(backup.attachments, recIdMap)
                resCategories = idMap.size
                resRecords = pairs.size
            }
        }

        // ---------- 记物范围 ----------
        if (wantItems) {
            if (replace) {
                dao.clearItemExtraFees()
                dao.clearItems()
                dao.clearItemCategories()
                if (backup.itemCategories.isNotEmpty()) dao.insertItemCategories(backup.itemCategories)
                else DEFAULT_ITEM_CATEGORIES.forEach { c -> dao.addItemCategory(c.copy(id = 0)) }
                val imgPaths = restoreItemImages(backup.items)
                val newIds = dao.insertItems(backup.items.map { b ->
                    b.item.copy(
                        imagePath = imgPaths[b.item.id] ?: "",
                        bookId = bookMap[b.item.bookId] ?: DEFAULT_BOOK_ID
                    )
                })
                val idMap = backup.items.map { it.item.id }.zip(newIds).toMap()
                val fees = backup.items.flatMap { b ->
                    b.extraFees.mapNotNull { f ->
                        idMap[b.item.id]?.let { newId -> f.copy(id = 0, itemId = newId) }
                    }
                }
                if (fees.isNotEmpty()) dao.insertItemExtraFees(fees)
                resItemCats = backup.itemCategories.size
                resItems = backup.items.size
            } else {
                // 追加：物品分类按 名称+父级 映射/新建；物品按新 id、映射后的分类与账本追加
                val existingItemCats = dao.allItemCategoriesOnce().toMutableList()
                val itemCatMap = mutableMapOf<Long, Long>()
                suspend fun ensureItemCat(c: ItemCategory, mappedParent: Long): Long {
                    val found = existingItemCats.firstOrNull {
                        it.name == c.name.trim() && it.parentId == mappedParent
                    }
                    if (found != null) return found.id
                    val newId = dao.addItemCategory(c.copy(id = 0, parentId = mappedParent))
                    existingItemCats.add(c.copy(id = newId, parentId = mappedParent))
                    return newId
                }
                backup.itemCategories.filter { it.parentId == 0L }.forEach { c ->
                    itemCatMap[c.id] = ensureItemCat(c, 0L)
                }
                backup.itemCategories.filter { it.parentId != 0L }.forEach { c ->
                    itemCatMap[c.id] = ensureItemCat(c, itemCatMap[c.parentId] ?: 0L)
                }
                val itemImgPaths = restoreItemImages(backup.items)
                val itemsToInsert = backup.items.mapNotNull { b ->
                    val cat = if (b.item.categoryId == 0L) 0L else itemCatMap[b.item.categoryId]
                    if (b.item.categoryId != 0L && cat == null) return@mapNotNull null
                    b to b.item.copy(
                        id = 0,
                        categoryId = cat ?: 0L,
                        bookId = bookMap[b.item.bookId] ?: DEFAULT_BOOK_ID,
                        imagePath = itemImgPaths[b.item.id] ?: ""
                    )
                }
                val newIds = dao.insertItems(itemsToInsert.map { it.second })
                val fees = itemsToInsert.zip(newIds).flatMap { (pair, newId) ->
                    pair.first.extraFees.map { it.copy(id = 0, itemId = newId) }
                }
                if (fees.isNotEmpty()) dao.insertItemExtraFees(fees)
                resItemCats = itemCatMap.size
                resItems = itemsToInsert.size
            }
        }

        if (replace && wantBills) withContext(Dispatchers.Main) { setCurrentBook(DEFAULT_BOOK_ID) }
        ImportResult(
            resCategories, resRecords,
            parsed.categoryErrors, parsed.recordErrors,
            resSkipped, resAtt, resItemCats, resItems
        )
    }

    /** 把备份里的物品图片 base64 还原成图片文件，返回 旧物品id -> 图片路径 的映射 */
    private suspend fun restoreItemImages(list: List<CsvUtil.ItemBackup>): Map<Long, String> =
        withContext(Dispatchers.IO) {
            if (list.isEmpty()) return@withContext emptyMap()
            val dir = File(getApplication<Application>().filesDir, "items").apply { mkdirs() }
            val map = mutableMapOf<Long, String>()
            list.forEach { b ->
                if (b.base64.isBlank()) return@forEach
                val safe = b.imageFile.substringAfterLast('/').substringAfterLast('\\')
                if (safe.isBlank() || safe == "." || safe == "..") return@forEach
                val bytes = runCatching { Base64.decode(b.base64, Base64.DEFAULT) }.getOrNull()
                    ?: return@forEach
                val f = File(dir, "item-${System.currentTimeMillis()}-${(Math.random() * 100000).toInt()}.jpg")
                val written = runCatching { FileOutputStream(f).use { it.write(bytes) } }.isSuccess
                if (written) map[b.item.id] = f.absolutePath
            }
            map
        }

    // ========== 通用记账应用 CSV 导入 / 导出 ==========

    data class UniversalImportResult(
        val records: Int = 0,
        val categoriesAdded: Int = 0,
        val subcategoriesAdded: Int = 0,
        val skipped: Int = 0,
        val errors: Int = 0,
        val platform: String = ""
    )

    /** 仅解析通用 CSV 文本（用于导入前预览），不写入数据库。 */
    suspend fun previewUniversal(text: String): UniversalCsv.ParseResult = withContext(Dispatchers.IO) {
        UniversalCsv.parse(text)
    }

    /** 仅解析通用 Excel（xlsx）字节（用于导入前预览），不写入数据库。 */
    suspend fun previewUniversalExcel(bytes: ByteArray): UniversalCsv.ParseResult = withContext(Dispatchers.IO) {
        UniversalCsv.parseExcel(bytes)
    }

    /**
     * 导入主流记账应用导出的 CSV。按分类名映射到现有分类，不存在则自动新建（含二级分类），
     * 全部写入指定账本。replace=true 时先清空账单（不动分类/账本）。
     */
    suspend fun importUniversal(
        parsed: UniversalCsv.ParseResult,
        replace: Boolean,
        targetBookId: Long,
        fileName: String = ""
    ): UniversalImportResult = withContext(Dispatchers.IO) {
        if (parsed.records.isEmpty()) {
            return@withContext UniversalImportResult(skipped = parsed.skipped, errors = parsed.errors, platform = parsed.platform)
        }
        val existing = dao.allCategoriesOnce().toMutableList()
        var addedParents = 0
        var addedSubs = 0

        fun colorIconFor(name: String, type: Int, parentId: Long): Pair<String, String> {
            // 精确匹配（含同父级）：优先复用已有分类的颜色/图标
            val preset = (DEFAULT_CATEGORIES + existing).firstOrNull {
                it.name == name && it.type == type && it.parentId == parentId
            }
            if (preset != null) return preset.colorHex to preset.icon
            // 内置二级分类：按名字找到其默认图标，颜色沿用所属一级分类
            DEFAULT_SUBCATEGORIES.values.flatten().firstOrNull { it.first == name }?.let { sub ->
                val parent = existing.firstOrNull { p ->
                    p.parentId == 0L && DEFAULT_SUBCATEGORIES[p.name]?.any { s -> s.first == name } == true
                }
                if (parent != null) return parent.colorHex to sub.second
                return (if (type == 0) "#9E9E9E" else "#BDBDBD") to sub.second
            }
            // 一级分类：取内置同名分类的配色
            if (parentId == 0L) {
                DEFAULT_CATEGORIES.firstOrNull { it.name == name && it.type == type }?.let {
                    return it.colorHex to it.icon
                }
            }
            return (if (type == 0) "#9E9E9E" else "#BDBDBD") to ""
        }

        suspend fun ensureCategory(name: String, type: Int, parentId: Long): Long {
            val trimmed = name.trim().ifBlank { if (type == 1) "其他收入" else "其他" }
            val found = existing.firstOrNull {
                it.name == trimmed && it.type == type && it.parentId == parentId
            }
            if (found != null) return found.id
            val (color, icon) = colorIconFor(trimmed, type, parentId)
            val id = dao.addCategory(
                Category(0, trimmed, type, color, icon, false, existing.size, parentId)
            )
            if (parentId == 0L) addedParents++ else addedSubs++
            val created = Category(id, trimmed, type, color, icon, false, existing.size, parentId)
            existing.add(created)
            return id
        }

        if (replace) { dao.clearRecords(); dao.clearBatches() }
        // 本次导入单独建批次，便于之后按批次撤销/删除
        val batchId = dao.addBatch(
            ImportBatch(
                platform = parsed.platform,
                fileName = fileName.ifBlank { parsed.platform },
                createdAt = System.currentTimeMillis(),
                bookId = targetBookId
            )
        )
        val newRecords = parsed.records.map { u ->
            val parentId = ensureCategory(u.category, u.type, 0L)
            val catId = if (u.subCategory.isNotBlank()) ensureCategory(u.subCategory, u.type, parentId) else parentId
            val guessedType = AccountType.guess(u.account)
            val accountId = if (u.account.isBlank()) 0L
                else ensureAccountByName(u.account, guessedType, AccountType.guessKind(u.account))
            RecordEntity(
                id = 0,
                amount = u.amount,
                type = u.type,
                categoryId = catId,
                note = u.note,
                timestamp = u.timestamp,
                bookId = targetBookId,
                source = RecordSource.MANUAL,
                importBatchId = batchId,
                accountId = accountId
            )
        }
        dao.insertRecords(newRecords)
        UniversalImportResult(
            records = newRecords.size,
            categoriesAdded = addedParents,
            subcategoriesAdded = addedSubs,
            skipped = parsed.skipped,
            errors = parsed.errors,
            platform = parsed.platform
        )
    }

    /** 导出为通用 CSV 文本（钱迹模板 / 简洁通用），导出全部账本账单。 */
    suspend fun exportUniversal(format: UniversalCsv.ExportFormat): String = withContext(Dispatchers.IO) {
        UniversalCsv.serialize(dao.allRecordsOnce(), dao.allCategoriesOnce(), format, dao.allAccountsOnce())
    }

    /** 导出为 Excel（xlsx）字节，导出全部账本账单。 */
    suspend fun exportUniversalExcel(): ByteArray = withContext(Dispatchers.IO) {
        UniversalCsv.serializeExcel(dao.allRecordsOnce(), dao.allCategoriesOnce(), dao.allAccountsOnce())
    }

    /** 按筛选条件导出账单：Excel 返回 xlsx 字节，CSV 返回简洁通用格式 UTF-8 BOM 文本；返回内容与命中笔数。 */
    suspend fun exportFilteredBills(
        filter: UniversalCsv.BillExportFilter,
        excel: Boolean
    ): Pair<ByteArray, Int> = withContext(Dispatchers.IO) {
        val cats = dao.allCategoriesOnce()
        val accs = dao.allAccountsOnce()
        val recs = dao.allRecordsOnce().filter { filter.matches(it, cats) }
        val bytes = if (excel) {
            UniversalCsv.serializeExcel(recs, cats, accs)
        } else {
            UniversalCsv.serialize(recs, cats, UniversalCsv.ExportFormat.SIMPLE, accs)
                .toByteArray(Charsets.UTF_8)
        }
        bytes to recs.size
    }

    /** 把备份里的附件 base64 还原成 App 内部图片文件并挂到恢复后的账单上 */
    private suspend fun restoreAttachments(
        list: List<CsvUtil.AttachmentBackup>,
        recIdMap: Map<Long, Long>
    ): Int = withContext(Dispatchers.IO) {
        if (list.isEmpty()) return@withContext 0
        val dir = File(getApplication<Application>().filesDir, "attachments").apply { mkdirs() }
        var count = 0
        list.forEach { a ->
            val rid = recIdMap[a.recordId] ?: return@forEach
            val safe = a.fileName.substringAfterLast('/').substringAfterLast('\\')
            if (safe.isBlank() || safe == "." || safe == "..") return@forEach
            val bytes = runCatching { Base64.decode(a.base64, Base64.DEFAULT) }.getOrNull()
                ?: return@forEach
            val f = File(dir, safe)
            val written = runCatching { FileOutputStream(f).use { it.write(bytes) } }.isSuccess
            if (!written) return@forEach
            dao.addAttachment(Attachment(0, rid, f.absolutePath))
            count++
        }
        count
    }

    // ---------- 账单/记物 数据变动自动同步 ----------
    @OptIn(FlowPreview::class)
    private fun watchChangesForAutoSync() {
        viewModelScope.launch {
            // 跳过 ViewModel 初次发射的现有数据，仅在后续真实变动时触发
            allRecords.drop(1).debounce(1500).collectLatest {
                if (!_autoSyncBillsOnChange.value) return@collectLatest
                performAutoSync(ImportScope.BILLS)
            }
        }
        viewModelScope.launch {
            allItems.drop(1).debounce(1500).collectLatest {
                if (!_autoSyncItemsOnChange.value) return@collectLatest
                performAutoSync(ImportScope.ITEMS)
            }
        }
    }

    /**
     * 物品变动时重排到期提醒闹钟（含首次加载）。
     * 每次物品列表变化都重排：增删改后闹钟随之更新；关闭提醒的物品在 schedule 内先 cancel。
     */
    private fun watchItemsForReminders() {
        viewModelScope.launch {
            allItems.collect { list ->
                ItemReminder.rescheduleAll(getApplication(), list)
            }
        }
    }

    init {
        watchChangesForAutoSync()
        watchItemsForReminders()
        processDueRecurringRules()
    }
}
