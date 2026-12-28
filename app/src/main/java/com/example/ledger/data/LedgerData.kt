package com.example.ledger.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Calendar

/** 默认账本 id（日常账本） */
const val DEFAULT_BOOK_ID = 1L

/** 记账方式 */
object RecordSource {
    const val MANUAL = 0      // 手动
    const val SCAN = 1        // 识图
    const val TEXT = 2        // 文本识别
    const val SHARE = 3       // 分享进来的图片识别
    const val MCP = 4         // MCP 客户端

    fun label(v: Int): String = when (v) {
        SCAN -> "识图"
        TEXT -> "文本识别"
        SHARE -> "分享识图"
        MCP -> "MCP"
        else -> "手动"
    }
}

/** 账本 */
@Entity(tableName = "ledger_books")
data class LedgerBook(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String = "📒",
    val colorHex: String = "#4CAF50",
    val builtIn: Boolean = false,
    val sortOrder: Int = 0
)

/**
 * 账户类型：0=现金 1=银行卡 2=支付宝 3=微信 4=信用卡 5=花呗 6=投资理财 7=其他 8=白条。
 * 注意：类型只是「分类标签」，是否需还款由 [AccountEntity.kind] 显式决定；
 * 这里的是否负债仅用于新建 / 导入时的默认建议，用户可随时手动切换。
 */
object AccountType {
    const val CASH = 0
    const val BANK = 1
    const val ALIPAY = 2
    const val WECHAT = 3
    const val CREDIT_CARD = 4
    const val HUABEI = 5          // 兼容旧数据：原 5=花呗/白条，现拆分为花呗(5)与白条(8)
    const val INVESTMENT = 6
    const val OTHER = 7
    const val BAITIAO = 8
    const val CREDIT_PRODUCT = HUABEI  // 旧常量别名

    val ALL = listOf(
        CASH, BANK, ALIPAY,
        WECHAT, CREDIT_CARD, HUABEI,
        BAITIAO, INVESTMENT, OTHER
    )

    /** 默认建议为负债的类型（信用卡、花呗、白条）；实际以账户 kind 为准 */
    fun isLiability(type: Int): Boolean =
        type == CREDIT_CARD || type == HUABEI || type == BAITIAO

    fun kindOf(type: Int): Int = if (isLiability(type)) 1 else 0

    fun label(type: Int): String = when (type) {
        CASH -> "现金"
        BANK -> "银行卡"
        ALIPAY -> "支付宝"
        WECHAT -> "微信"
        CREDIT_CARD -> "信用卡"
        HUABEI -> "花呗"
        BAITIAO -> "白条"
        INVESTMENT -> "投资理财"
        OTHER -> "其他"
        else -> "其他"
    }

    fun icon(type: Int): String = when (type) {
        CASH -> "💵"
        BANK -> "🏦"
        ALIPAY -> "🅰️"
        WECHAT -> "💬"
        CREDIT_CARD -> "💳"
        HUABEI -> "🌸"
        BAITIAO -> "🧾"
        INVESTMENT -> "📈"
        else -> "👛"
    }

    /** 按账户名推断类型（导入外部账单时用） */
    fun guess(name: String): Int = when {
        name.contains("信用") || name.contains("贷记卡") -> CREDIT_CARD
        name.contains("花呗") -> HUABEI
        name.contains("白条") || name.contains("京东") || name.contains("金条") -> BAITIAO
        name.contains("借呗") || name.contains("借款") || name.contains("贷款") ||
            name.contains("分期") || name.contains("还款") -> OTHER
        name.contains("支付宝") || name.contains("余额宝") -> ALIPAY
        name.contains("微信") || name.contains("零钱") -> WECHAT
        name.contains("现金") || name.contains("钱包") -> CASH
        name.contains("银行") || name.contains("储蓄卡") || name.contains("借记卡") ||
            name.contains("银行卡") || name.contains("卡") -> BANK
        name.contains("基金") || name.contains("理财") || name.contains("证券") || name.contains("股票") -> INVESTMENT
        else -> OTHER
    }

    /** 按账户名推断是否需还款（负债）：任意类型的账户都可能是需还款账户 */
    fun guessKind(name: String): Int =
        if (isLiability(guess(name)) ||
            name.contains("借呗") || name.contains("借款") || name.contains("贷款") ||
            name.contains("分期") || name.contains("还款") || name.contains("欠款") ||
            name.contains("负债")
        ) 1 else 0

    fun colorHex(type: Int): String = when (type) {
        CASH -> "#66BB6A"
        BANK -> "#42A5F5"
        ALIPAY -> "#29B6F6"
        WECHAT -> "#4CAF50"
        CREDIT_CARD -> "#EC407A"
        HUABEI -> "#29B6F6"
        BAITIAO -> "#EF5350"
        INVESTMENT -> "#FFA726"
        else -> "#9E9E9E"
    }
}

/** 资金 / 负债账户（v12）。signed 余额：资产为正、负债为负；初始欠款按 kind=1 存为负值。 */
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["sortOrder"], name = "index_accounts_sortOrder")]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: Int = AccountType.CASH,
    val kind: Int = 0,                      // 0=资产 1=负债
    val initialBalance: Double = 0.0,       // 资产账户=初始余额；负债账户=初始欠款额（非负）
    val icon: String = "",                  // emoji，空时按类型取默认
    val colorHex: String = "",              // 空时按类型取默认
    val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    @ColumnInfo(defaultValue = "0") val builtIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    /** 账户显示图标与颜色 */
    val displayIcon: String get() = icon.ifBlank { AccountType.icon(type) }
    val displayColor: String get() = colorHex.ifBlank { AccountType.colorHex(type) }
    /** 带符号的初始余额：负债账户取负 */
    val signedInitial: Double get() = if (kind == 1) -kotlin.math.abs(initialBalance) else initialBalance
}

/** 账户间转账（v12）：不计入收支统计，只改变两个账户余额 */
@Entity(
    tableName = "transfers",
    indices = [Index(value = ["timestamp"], name = "index_transfers_timestamp")]
)
data class TransferEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromAccountId: Long,
    val toAccountId: Long,
    val amount: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val note: String = "",
    val bookId: Long = DEFAULT_BOOK_ID,
    val createdAt: Long = System.currentTimeMillis()
)

/** 账户余额调整（v12）：delta 为带符号余额增量，用于校正账实差异 */
@Entity(
    tableName = "balance_adjustments",
    indices = [Index(value = ["accountId"], name = "index_balance_adjustments_accountId")]
)
data class BalanceAdjustment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val delta: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** 新库 / 升级时播种的默认账户（固定 id 1..5） */
val DEFAULT_ACCOUNTS = listOf(
    AccountEntity(1, "现金", AccountType.CASH, 0, 0.0, sortOrder = 0, builtIn = true),
    AccountEntity(2, "银行卡", AccountType.BANK, 0, 0.0, sortOrder = 1, builtIn = true),
    AccountEntity(3, "支付宝", AccountType.ALIPAY, 0, 0.0, sortOrder = 2, builtIn = true),
    AccountEntity(4, "微信", AccountType.WECHAT, 0, 0.0, sortOrder = 3, builtIn = true),
    AccountEntity(5, "信用卡", AccountType.CREDIT_CARD, 1, 0.0, sortOrder = 4, builtIn = true)
)

private fun seedDefaultAccounts(db: SupportSQLiteDatabase) {
    if (db.query("SELECT COUNT(*) FROM `accounts`").use { c -> c.moveToFirst(); c.getInt(0) } > 0) return
    DEFAULT_ACCOUNTS.forEach { a ->
        db.execSQL(
            "INSERT INTO `accounts`(`id`,`name`,`type`,`kind`,`initialBalance`,`icon`,`colorHex`,`sortOrder`,`hidden`,`builtIn`,`createdAt`) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(a.id, a.name, a.type, a.kind, a.initialBalance, a.icon, a.colorHex, a.sortOrder, 0, 1, a.createdAt)
        )
    }
}

@Entity(tableName = "categories")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: Int,          // 0=支出, 1=收入
    val colorHex: String,   // "#FF7043"
    val icon: String = "",  // emoji
    val builtIn: Boolean = false,
    val sortOrder: Int = 0,
    /** 上级分类 id；0 表示一级分类。二级分类继承上级的 type 与颜色。 */
    val parentId: Long = 0L
)

/**
 * 索引必须全部声明在 @Entity 上：Room 迁移校验会严格比对索引集合，
 * 早期在 onOpen 里手动 CREATE INDEX 会让老库迁移时报 "Migration didn't properly handle"。
 */
@Entity(
    tableName = "records",
    indices = [
        Index(value = ["importBatchId"], name = "index_records_importBatchId"),
        Index(value = ["timestamp"], name = "idx_records_timestamp"),
        Index(value = ["categoryId"], name = "idx_records_category"),
        Index(value = ["bookId"], name = "idx_records_book")
    ]
)
data class RecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val type: Int,
    val categoryId: Long,
    val note: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val bookId: Long = DEFAULT_BOOK_ID,   // 所属账本
    val source: Int = RecordSource.MANUAL,  // 记账方式
    val importBatchId: Long = 0L,          // 0=非导入；>0 对应 import_batches.id
    @ColumnInfo(defaultValue = "0") val itemId: Long = 0L,  // v8：关联物品 id（0=无），与 ItemEntity.recordId 双向对应
    @ColumnInfo(defaultValue = "''") val tags: String = "",  // v11：账单标签（英文逗号分隔，标签名不含逗号）
    @ColumnInfo(defaultValue = "0") val accountId: Long = 0L, // v12：收支账户 id（0=未指定，历史账单保持 0）
    @ColumnInfo(defaultValue = "0") val excludeFromStats: Boolean = false,   // v13：不计入收支统计（仍影响账户余额）
    @ColumnInfo(defaultValue = "0") val excludeFromBudget: Boolean = false   // v13：不计入月度预算
)

/** 逗号分隔的标签字符串拆分：兼容空串与连续逗号 */
fun String.parseTags(): List<String> =
    split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** 账单标签拆分 */
fun RecordEntity.tagList(): List<String> = tags.parseTags()

/** 周期规则标签拆分 */
fun RecurringRule.tagList(): List<String> = tags.parseTags()

/** 把标签列表规范化为存储字符串（去掉逗号、#，去重） */
fun joinTags(tags: List<String>): String =
    tags.map { it.trim().replace(",", " ").replace("#", "").replace("\n", " ") }
        .filter { it.isNotEmpty() }.distinct().joinToString(",")

/** 周期单位：0=日 1=周 2=月 3=年 */
object RecurringUnit {
    const val DAY = 0
    const val WEEK = 1
    const val MONTH = 2
    const val YEAR = 3
    fun label(v: Int): String = when (v) {
        DAY -> "日"
        WEEK -> "周"
        YEAR -> "年"
        else -> "月"
    }
}

/**
 * 周期记账规则：到 [nextDate] 时自动生成一笔账单，并按 [intervalUnit] + [intervalValue] 推进下次日期。
 * 时间均存本地时区毫秒时间戳；[nextDate] 与 [startDate] 通常为当天 00:00。
 */
@Entity(tableName = "recurring_rules", indices = [Index("nextDate")])
data class RecurringRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val type: Int,           // 0=支出 1=收入
    val categoryId: Long,
    val note: String = "",
    val tags: String = "",
    val bookId: Long = DEFAULT_BOOK_ID,
    @ColumnInfo(defaultValue = "0") val accountId: Long = 0L, // v12：生成账单时使用的收支账户
    val intervalUnit: Int = RecurringUnit.MONTH,
    val intervalValue: Int = 1,
    val startDate: Long = System.currentTimeMillis(),
    val nextDate: Long = System.currentTimeMillis(),
    val lastGeneratedAt: Long = 0L,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    /** 按周期推进一次；月末日期按自然日历收敛（如 1/31 + 1月 = 2/28） */
    fun nextOccurrence(after: LocalDate, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val base = after.coerceAtLeast(
            java.time.Instant.ofEpochMilli(startDate).atZone(zone).toLocalDate()
        )
        val step = intervalValue.coerceAtLeast(1).toLong()
        return when (intervalUnit) {
            RecurringUnit.DAY -> base.plusDays(step)
            RecurringUnit.WEEK -> base.plusWeeks(step)
            RecurringUnit.YEAR -> {
                val target = base.plusYears(step)
                target.withDayOfMonth(minOf(base.dayOfMonth, YearMonth.from(target).lengthOfMonth()))
            }
            else -> {
                val target = base.plusMonths(step)
                target.withDayOfMonth(minOf(base.dayOfMonth, YearMonth.from(target).lengthOfMonth()))
            }
        }
    }

    fun periodLabel(): String = "每$intervalValue${RecurringUnit.label(intervalUnit)}"
}

/** 物品状态：0=在用 1=闲置 2=已处理 */
object ItemStatus {
    const val IN_USE = 0
    const val IDLE = 1
    const val DISPOSED = 2
    fun label(v: Int): String = when (v) {
        IDLE -> "闲置"
        DISPOSED -> "已处理"
        else -> "在用"
    }
}

/**
 * 有效期类型：0=无 1=保质期（食品/药品，购买日+N天）2=保修期（数码/家电，购买日+N天/月/年）
 * 3=有效期至（会员/订阅/虚拟商品，直接指定日期）。
 */
object ValidityType {
    const val NONE = 0
    const val SHELF_LIFE = 1
    const val WARRANTY = 2
    const val FIXED_DATE = 3
    fun label(v: Int): String = when (v) {
        SHELF_LIFE -> "保质期"
        WARRANTY -> "保修期"
        FIXED_DATE -> "有效期至"
        else -> "无"
    }
    /** 到期状态文案前缀（列表/详情/通知共用） */
    fun subject(v: Int): String = when (v) {
        SHELF_LIFE -> "保质期"
        WARRANTY -> "保修"
        FIXED_DATE -> "有效期"
        else -> "有效期"
    }
}

/** 保修期单位：0=天 1=月 2=年（保质期固定按天，不用该字段） */
object ValidityUnit {
    const val DAY = 0
    const val MONTH = 1
    const val YEAR = 2
    fun label(v: Int): String = when (v) {
        MONTH -> "月"
        YEAR -> "年"
        else -> "天"
    }
    /** 到期天数换算（月/年按自然日历加，闰年/大小月更准确） */
    fun addTo(baseMillis: Long, amount: Int, unit: Int): Long {
        if (baseMillis <= 0 || amount <= 0) return 0L
        val cal = Calendar.getInstance().apply { timeInMillis = baseMillis }
        when (unit) {
            MONTH -> cal.add(Calendar.MONTH, amount)
            YEAR -> cal.add(Calendar.YEAR, amount)
            else -> cal.add(Calendar.DAY_OF_YEAR, amount)
        }
        return cal.timeInMillis
    }
}

/** 物品分类（独立于记账分类，支持一级+二级，parentId=0 为一级） */
@Entity(tableName = "item_categories", indices = [Index("parentId")])
data class ItemCategory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: String = "#78909C",
    val icon: String = "📦",
    val builtIn: Boolean = false,
    val sortOrder: Int = 0,
    val parentId: Long = 0L
)

/**
 * 记物：一件物品。图片为单张主图，路径存在 app 内部 filesDir/items。
 * price/purchaseDate 为 0 表示未填写；imagePath 为空表示无图。
 *
 * v7 新增：
 * - shelfLifeDays：保质期天数（0=不适用），配合 purchaseDate 计算到期日
 * - extraCost：额外费用（如运费、保养费），计入日均成本
 * - countInDailyCost：是否计入日均成本
 * - remindEnabled / remindDaysBefore：到期提醒开关与提前天数（-1=到期当天，0=不提醒）
 */
@Entity(tableName = "items", indices = [Index("categoryId"), Index("bookId")])
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val categoryId: Long = 0L,
    val imagePath: String = "",
    val price: Double = 0.0,
    val purchaseDate: Long = 0L,
    val location: String = "",
    val quantity: Int = 1,
    val status: Int = ItemStatus.IN_USE,
    val note: String = "",
    val bookId: Long = DEFAULT_BOOK_ID,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val shelfLifeDays: Int = 0,
    @ColumnInfo(defaultValue = "0") val extraCost: Double = 0.0,
    @ColumnInfo(defaultValue = "0") val countInDailyCost: Boolean = false,
    @ColumnInfo(defaultValue = "0") val remindEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "-1") val remindDaysBefore: Int = -1,
    @ColumnInfo(defaultValue = "0") val recordId: Long = 0L,  // v8：关联账单 id（0=无），与 RecordEntity.itemId 双向对应
    // v9：有效期（替代旧 shelfLifeDays，旧数据迁移时归为 SHELF_LIFE）
    @ColumnInfo(defaultValue = "0") val validityType: Int = ValidityType.NONE,
    @ColumnInfo(defaultValue = "0") val validityAmount: Int = 0,   // 保质期/保修期的数值（配合单位）
    @ColumnInfo(defaultValue = "0") val validityUnit: Int = ValidityUnit.DAY,
    @ColumnInfo(defaultValue = "0") val fixedExpiryDate: Long = 0L  // 类型=有效期至时的到期日
) {
    /**
     * 统一到期日（毫秒时间戳）。三类有效期统一由此计算，提醒/列表/详情/小卡都用它。
     * - 保质期：购买日期 + N 天（兼容旧 shelfLifeDays）
     * - 保修期：购买日期 + N 天/月/年（自然日历）
     * - 有效期至：直接用指定日期
     * 无有效期 / 缺少必要输入则返回 0。
     */
    fun validityEndDate(): Long = when (validityType) {
        ValidityType.SHELF_LIFE ->
            if (purchaseDate > 0 && validityAmount > 0) purchaseDate + validityAmount.toLong() * 86400000L else 0L
        ValidityType.WARRANTY -> ValidityUnit.addTo(purchaseDate, validityAmount, validityUnit)
        ValidityType.FIXED_DATE -> fixedExpiryDate
        // 兼容未迁移/旧代码构造的对象：仅填了 shelfLifeDays 时按保质期处理
        else -> if (validityType == ValidityType.NONE && purchaseDate > 0 && shelfLifeDays > 0)
            purchaseDate + shelfLifeDays.toLong() * 86400000L else 0L
    }

    /** 旧接口保留，委托给统一函数，避免遗漏调用点 */
    fun expiryDate(): Long = validityEndDate()
}

/**
 * 到期状态：由有效期类型 + 到期日 + 临期阈值算出，供列表/详情/小卡/通知复用。
 * level: 0=无有效期 1=充足 2=临期 3=已过期
 */
data class ExpiryInfo(
    val endDate: Long,
    val daysLeft: Int,
    val level: Int,
    val label: String
)

object ExpiryLevel {
    const val NONE = 0
    const val OK = 1
    const val SOON = 2
    const val EXPIRED = 3
}

/** 计算物品到期状态。soonDays 为临期阈值（默认30天）。 */
fun ItemEntity.expiryInfo(soonDays: Int = 30, now: Long = System.currentTimeMillis()): ExpiryInfo {
    val end = validityEndDate()
    if (end <= 0) return ExpiryInfo(0, 0, ExpiryLevel.NONE, "")
    val daysLeft = ((end - now) / 86400000L).toInt()
    val subject = ValidityType.subject(validityType)
    val (level, label) = when {
        daysLeft < 0 -> ExpiryLevel.EXPIRED to "已过期${-daysLeft}天"
        daysLeft == 0 -> ExpiryLevel.SOON to "${subject}今天到期"
        daysLeft <= soonDays -> ExpiryLevel.SOON to "剩${daysLeft}天"
        else -> ExpiryLevel.OK to "剩${daysLeft}天"
    }
    return ExpiryInfo(end, daysLeft, level, label)
}

/** 物品额外费用类型：支出增加物品成本，收入冲减物品成本 */
object ItemExtraFeeTypes {
    const val EXPENSE = "支出"
    const val INCOME = "收入"
    val TYPES = listOf(EXPENSE, INCOME)
}

/** 一条物品额外费用：与物品一对多，可分别设置是否计入日均成本。 */
@Entity(tableName = "item_extra_fees", indices = [Index("itemId")])
data class ItemExtraFeeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val description: String = "",
    val amount: Double = 0.0,
    val type: String = ItemExtraFeeTypes.EXPENSE,
    val date: Long = 0L,
    @ColumnInfo(defaultValue = "1") val countInDailyCost: Boolean = true
) {
    /** 对物品成本的净影响：支出为正、收入为负；旧版其他类型按支出处理 */
    fun signedAmount(): Double = if (type == ItemExtraFeeTypes.INCOME) -amount else amount
}

/** 日均成本：计入开关开启、且有购买日期时，按已持有天数摊销（购买价 + 额外费用净额）；否则 null。
 *  额外费用包含多条明细中勾选了「计入日均成本」的净额（支出减收入），并兼容旧版 items.extraCost 字段。
 *  持有天数从购买日期算到今天，最少按 1 天计，避免除零。 */
fun ItemEntity.dailyCost(
    extraFees: List<ItemExtraFeeEntity> = emptyList(),
    now: Long = System.currentTimeMillis()
): Double? {
    if (!countInDailyCost || purchaseDate <= 0) return null
    val feesTotal = extraFees.filter { it.countInDailyCost }.sumOf { it.signedAmount() }
    val total = price + extraCost + feesTotal
    if (total <= 0) return null
    val days = ((now - purchaseDate) / 86400000L).coerceAtLeast(1)
    return total / days
}

/** 物品的额外费用净额（支出减收入，兼容旧版 items.extraCost 字段） */
fun ItemEntity.extraFeeTotal(extraFees: List<ItemExtraFeeEntity>): Double =
    extraCost + extraFees.sumOf { it.signedAmount() }

/** 一次导入的记录批次，用于「导入账单管理」按批次查看和删除已导入账单。 */
@Entity(tableName = "import_batches")
data class ImportBatch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val platform: String = "",
    val fileName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val bookId: Long = DEFAULT_BOOK_ID
)

/** 账单附件（图片，保存在 app 内部 filesDir/attachments） */
@Entity(tableName = "attachments", indices = [Index("recordId")])
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordId: Long,
    val filePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface LedgerDao {
    // ---- 账本 ----
    @Query("SELECT * FROM ledger_books ORDER BY builtIn DESC, sortOrder, id")
    fun books(): Flow<List<LedgerBook>>

    @Query("SELECT * FROM ledger_books ORDER BY builtIn DESC, sortOrder, id")
    suspend fun allBooksOnce(): List<LedgerBook>

    @Query("SELECT * FROM ledger_books WHERE id = :id")
    suspend fun bookById(id: Long): LedgerBook?

    @Insert suspend fun addBook(b: LedgerBook): Long
    @Update suspend fun updateBook(b: LedgerBook)
    @Delete suspend fun deleteBook(b: LedgerBook)

    @Query("SELECT COUNT(*) FROM records WHERE bookId = :id")
    suspend fun countRecordsInBook(id: Long): Int

    // ---- 分类 ----
    @Query("SELECT * FROM categories ORDER BY type, sortOrder, id")
    fun categories(): Flow<List<Category>>

    // ---- 账单 ----
    @Query("SELECT * FROM records ORDER BY timestamp DESC, id DESC")
    fun records(): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun recordById(id: Long): RecordEntity?

    @Insert suspend fun addCategory(c: Category): Long
    @Update suspend fun updateCategory(c: Category)
    @Delete suspend fun deleteCategory(c: Category)

    @Insert suspend fun addRecord(r: RecordEntity): Long
    @Update suspend fun updateRecord(r: RecordEntity)
    @Update suspend fun updateRecords(list: List<RecordEntity>)
    @Delete suspend fun deleteRecord(r: RecordEntity)
    @Delete suspend fun deleteRecords(list: List<RecordEntity>)

    @Query("UPDATE records SET excludeFromStats = :value WHERE id = :id")
    suspend fun setRecordExcludeFromStats(id: Long, value: Boolean)
    @Query("UPDATE records SET excludeFromBudget = :value WHERE id = :id")
    suspend fun setRecordExcludeFromBudget(id: Long, value: Boolean)
    @Query("UPDATE records SET excludeFromStats = :value WHERE id IN (:ids)")
    suspend fun setRecordsExcludeFromStats(ids: List<Long>, value: Boolean)
    @Query("UPDATE records SET excludeFromBudget = :value WHERE id IN (:ids)")
    suspend fun setRecordsExcludeFromBudget(ids: List<Long>, value: Boolean)

    @Query("SELECT COUNT(*) FROM records WHERE categoryId = :id")
    suspend fun countRecordsInCategory(id: Long): Int

    @Query("SELECT * FROM categories WHERE parentId = :id ORDER BY sortOrder, id")
    suspend fun childrenOf(id: Long): List<Category>

    @Delete suspend fun deleteCategories(list: List<Category>)

    // ---- 附件 ----
    @Query("SELECT * FROM attachments WHERE recordId = :recordId ORDER BY id")
    fun attachments(recordId: Long): Flow<List<Attachment>>

    @Query("SELECT * FROM attachments WHERE recordId = :recordId ORDER BY id")
    suspend fun attachmentsOnce(recordId: Long): List<Attachment>

    @Query("SELECT * FROM attachments")
    suspend fun allAttachmentsOnce(): List<Attachment>

    @Insert suspend fun addAttachment(a: Attachment): Long
    @Insert suspend fun addAttachments(list: List<Attachment>)
    @Delete suspend fun deleteAttachment(a: Attachment)
    @Query("DELETE FROM attachments WHERE recordId = :recordId")
    suspend fun deleteAttachmentsFor(recordId: Long)

    // ---- 备份 / 恢复 ----
    @Query("SELECT * FROM categories ORDER BY type, sortOrder, id")
    suspend fun allCategoriesOnce(): List<Category>

    @Query("SELECT * FROM records ORDER BY timestamp DESC, id DESC")
    suspend fun allRecordsOnce(): List<RecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(list: List<Category>)

    /** 批量插入并返回新生成的 id（恢复附件时需要 旧记录id -> 新记录id 的映射） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(list: List<RecordEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBooks(list: List<LedgerBook>)

    @Query("DELETE FROM categories")
    suspend fun clearCategories()

    @Query("DELETE FROM records")
    suspend fun clearRecords()

    @Query("DELETE FROM ledger_books WHERE builtIn = 0")
    suspend fun clearCustomBooks()

    @Query("DELETE FROM attachments")
    suspend fun clearAttachments()

    /** 追加导入时按 名称+收支类型+上级分类 精确匹配，避免一级/二级同名分类串位 */
    @Query("SELECT * FROM categories WHERE name = :name AND type = :type AND parentId = :parentId LIMIT 1")
    suspend fun findCategoryByName(name: String, type: Int, parentId: Long): Category?

    // ---- 导入批次管理 ----
    @Query("SELECT * FROM import_batches ORDER BY createdAt DESC, id DESC")
    fun importBatches(): Flow<List<ImportBatch>>

    @Query("SELECT * FROM import_batches ORDER BY createdAt DESC, id DESC")
    suspend fun allBatchesOnce(): List<ImportBatch>

    @Insert suspend fun addBatch(b: ImportBatch): Long
    @Delete suspend fun deleteBatch(b: ImportBatch)
    @Query("DELETE FROM import_batches") suspend fun clearBatches()

    @Query("SELECT * FROM records WHERE importBatchId = :batchId")
    suspend fun recordsInBatch(batchId: Long): List<RecordEntity>

    @Query("DELETE FROM records WHERE importBatchId > 0")
    suspend fun clearRecordsByBatch()

    // ---- 记物：物品分类 ----
    @Query("SELECT * FROM item_categories ORDER BY parentId, sortOrder, id")
    fun itemCategories(): Flow<List<ItemCategory>>

    @Query("SELECT * FROM item_categories ORDER BY parentId, sortOrder, id")
    suspend fun allItemCategoriesOnce(): List<ItemCategory>

    @Insert suspend fun addItemCategory(c: ItemCategory): Long
    @Update suspend fun updateItemCategory(c: ItemCategory)
    @Delete suspend fun deleteItemCategory(c: ItemCategory)
    @Delete suspend fun deleteItemCategories(list: List<ItemCategory>)
    @Query("SELECT * FROM item_categories WHERE parentId = :id ORDER BY sortOrder, id")
    suspend fun itemChildrenOf(id: Long): List<ItemCategory>
    @Query("SELECT COUNT(*) FROM items WHERE categoryId = :id")
    suspend fun countItemsInCategory(id: Long): Int

    // ---- 记物：物品 ----
    @Query("SELECT * FROM items ORDER BY createdAt DESC, id DESC")
    fun items(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items ORDER BY createdAt DESC, id DESC")
    suspend fun allItemsOnce(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun itemById(id: Long): ItemEntity?

    @Insert suspend fun addItem(i: ItemEntity): Long
    @Update suspend fun updateItem(i: ItemEntity)
    @Update suspend fun updateItems(list: List<ItemEntity>)
    @Delete suspend fun deleteItem(i: ItemEntity)
    @Delete suspend fun deleteItems(list: List<ItemEntity>)

    // ---- 记物：物品额外费用（v14） ----
    @Query("SELECT * FROM item_extra_fees WHERE itemId = :itemId ORDER BY date DESC, id DESC")
    fun itemExtraFees(itemId: Long): Flow<List<ItemExtraFeeEntity>>

    @Query("SELECT * FROM item_extra_fees ORDER BY id")
    fun allItemExtraFees(): Flow<List<ItemExtraFeeEntity>>

    @Query("SELECT * FROM item_extra_fees ORDER BY id")
    suspend fun allItemExtraFeesOnce(): List<ItemExtraFeeEntity>

    @Insert suspend fun addItemExtraFee(fee: ItemExtraFeeEntity): Long
    @Update suspend fun updateItemExtraFee(fee: ItemExtraFeeEntity)
    @Delete suspend fun deleteItemExtraFee(fee: ItemExtraFeeEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemExtraFees(list: List<ItemExtraFeeEntity>)
    @Query("DELETE FROM item_extra_fees WHERE itemId = :itemId")
    suspend fun deleteItemExtraFeesOf(itemId: Long)
    @Query("DELETE FROM item_extra_fees") suspend fun clearItemExtraFees()

    // ---- 记物：备份 / 恢复 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemCategories(list: List<ItemCategory>)

    /** 批量插入物品并返回新 id（恢复时 旧id -> 新id 映射，用于图片路径重挂） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(list: List<ItemEntity>): List<Long>

    @Query("DELETE FROM items") suspend fun clearItems()
    @Query("DELETE FROM item_categories") suspend fun clearItemCategories()

    // ---- 周期记账 ----
    @Query("SELECT * FROM recurring_rules ORDER BY enabled DESC, nextDate, id")
    fun recurringRules(): Flow<List<RecurringRule>>

    @Query("SELECT * FROM recurring_rules ORDER BY id")
    suspend fun allRecurringRulesOnce(): List<RecurringRule>

    @Query("SELECT * FROM recurring_rules WHERE id = :id")
    suspend fun recurringRuleById(id: Long): RecurringRule?

    @Insert suspend fun addRecurringRule(r: RecurringRule): Long
    @Update suspend fun updateRecurringRule(r: RecurringRule)
    @Update suspend fun updateRecurringRules(list: List<RecurringRule>)
    @Delete suspend fun deleteRecurringRule(r: RecurringRule)

    // ---- 账户 / 转账 / 余额调整（v12） ----
    @Query("SELECT * FROM accounts ORDER BY sortOrder, id")
    fun accounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY sortOrder, id")
    suspend fun allAccountsOnce(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun accountById(id: Long): AccountEntity?

    @Insert suspend fun addAccount(a: AccountEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAccounts(list: List<AccountEntity>)
    @Update suspend fun updateAccount(a: AccountEntity)
    @Update suspend fun updateAccounts(list: List<AccountEntity>)
    @Delete suspend fun deleteAccount(a: AccountEntity)

    @Query("SELECT * FROM transfers ORDER BY timestamp DESC, id DESC")
    fun transfers(): Flow<List<TransferEntity>>

    @Query("SELECT * FROM transfers ORDER BY timestamp DESC, id DESC")
    suspend fun allTransfersOnce(): List<TransferEntity>

    @Insert suspend fun addTransfer(t: TransferEntity): Long
    @Delete suspend fun deleteTransfer(t: TransferEntity)
    @Query("DELETE FROM transfers WHERE fromAccountId = :id OR toAccountId = :id")
    suspend fun deleteTransfersOf(id: Long)
    @Query("DELETE FROM transfers") suspend fun clearTransfers()

    @Query("SELECT * FROM balance_adjustments ORDER BY timestamp DESC, id DESC")
    fun balanceAdjustments(): Flow<List<BalanceAdjustment>>

    @Query("SELECT * FROM balance_adjustments ORDER BY timestamp DESC, id DESC")
    suspend fun allBalanceAdjustmentsOnce(): List<BalanceAdjustment>

    @Insert suspend fun addBalanceAdjustment(a: BalanceAdjustment): Long
    @Delete suspend fun deleteBalanceAdjustment(a: BalanceAdjustment)
    @Query("DELETE FROM balance_adjustments WHERE accountId = :id")
    suspend fun deleteAdjustmentsOf(id: Long)
    @Query("DELETE FROM balance_adjustments") suspend fun clearBalanceAdjustments()
}

val DEFAULT_CATEGORIES = listOf(
    Category(0, "餐饮", 0, "#FF7043", "🍚", true, 0),
    Category(0, "交通", 0, "#42A5F5", "🚌", true, 1),
    Category(0, "购物", 0, "#EC407A", "🛍️", true, 2),
    Category(0, "居住", 0, "#8D6E63", "🏠", true, 3),
    Category(0, "娱乐", 0, "#AB47BC", "🎮", true, 4),
    Category(0, "医疗", 0, "#26A69A", "💊", true, 5),
    Category(0, "其他", 0, "#9E9E9E", "📦", true, 6),
    Category(0, "工资", 1, "#66BB6A", "💰", true, 7),
    Category(0, "兼职", 1, "#29B6F6", "🧾", true, 8),
    Category(0, "理财", 1, "#FFA726", "📈", true, 9),
    Category(0, "其他收入", 1, "#BDBDBD", "🎁", true, 10)
)

val DEFAULT_BOOK = LedgerBook(
    id = DEFAULT_BOOK_ID, name = "日常账本", icon = "📒",
    colorHex = "#4CAF50", builtIn = true, sortOrder = 0
)

/** 物品内置一级分类 */
val DEFAULT_ITEM_CATEGORIES = listOf(
    ItemCategory(0, "电子产品", "#42A5F5", "💻", true, 0),
    ItemCategory(0, "虚拟会员", "#7E57C2", "👑", true, 1),
    ItemCategory(0, "药品管理", "#EF5350", "💊", true, 2),
    ItemCategory(0, "厨房用品", "#26A69A", "🍳", true, 3),
    ItemCategory(0, "美妆护肤", "#AB47BC", "💄", true, 4),
    ItemCategory(0, "零食饮品", "#FFA726", "🍿", true, 5)
)

/** 给空库播种物品内置分类 */
private fun seedDefaultItemCategories(db: SupportSQLiteDatabase) {
    DEFAULT_ITEM_CATEGORIES.forEach { c ->
        db.execSQL(
            "INSERT INTO item_categories(name,colorHex,icon,builtIn,sortOrder,parentId) VALUES(?,?,?,?,?,0)",
            arrayOf<Any?>(c.name, c.colorHex, c.icon, 1, c.sortOrder)
        )
    }
}

/** 内置二级分类：一级分类名 -> (子分类名, emoji)。颜色与收支类型继承一级分类。 */
val DEFAULT_SUBCATEGORIES: Map<String, List<Pair<String, String>>> = mapOf(
    "餐饮" to listOf("早餐" to "🥣", "午餐" to "🍚", "晚餐" to "🍲", "外卖" to "🛵", "饮品" to "🧋"),
    "交通" to listOf("公交" to "🚌", "地铁" to "🚇", "打车" to "🚕", "加油" to "⛽"),
    "购物" to listOf("日用品" to "🧻", "服饰" to "👕", "数码" to "📱"),
    "居住" to listOf("房租" to "🏠", "水电" to "💡", "物业" to "🧹"),
    "娱乐" to listOf("电影" to "🎬", "游戏" to "🎮", "旅游" to "✈️"),
    "医疗" to listOf("药品" to "💊", "挂号" to "🏥"),
    "工资" to listOf("基本工资" to "💰", "奖金" to "🏆"),
    "理财" to listOf("利息" to "🏦", "基金" to "📈"),
    "其他收入" to listOf("红包" to "🧧")
)

/** 给已存在的一级内置分类补二级分类；子分类继承父级 type/colorHex，sortOrder 从 100 起 */
private fun seedDefaultSubcategories(db: SupportSQLiteDatabase) {
    DEFAULT_SUBCATEGORIES.forEach { (parentName, subs) ->
        subs.forEachIndexed { idx, (name, icon) ->
            db.execSQL(
                "INSERT INTO categories(name,type,colorHex,icon,builtIn,sortOrder,parentId) " +
                    "SELECT ?, type, colorHex, ?, 0, ?, id FROM categories " +
                    "WHERE name = ? AND parentId = 0 AND builtIn = 1",
                arrayOf<Any?>(name, icon, 100 + idx, parentName)
            )
        }
    }
}

/** v1 -> v2：新增账本表、附件表，账单增加 bookId 与 source 列。旧数据 bookId=1（日常账本）、source=0（手动）。 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ledger_books` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `icon` TEXT NOT NULL, `colorHex` TEXT NOT NULL, " +
                "`builtIn` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `ledger_books` (`id`,`name`,`icon`,`colorHex`,`builtIn`,`sortOrder`) " +
                "VALUES (1, '日常账本', '📒', '#4CAF50', 1, 0)"
        )
        db.execSQL("ALTER TABLE `records` ADD COLUMN `bookId` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `records` ADD COLUMN `source` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `attachments` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`recordId` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachments_recordId` ON `attachments` (`recordId`)")
    }
}

/** v2 -> v3：分类增加 parentId 列（0=一级），并补一批内置二级分类。旧数据全部保持一级，不丢。 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `categories` ADD COLUMN `parentId` INTEGER NOT NULL DEFAULT 0")
        seedDefaultSubcategories(db)
    }
}

/**
 * 重建 records 表，使列定义/默认值/索引与 Room 生成的预期严格一致。
 * 关键点：
 * - ALTER TABLE ADD COLUMN ... DEFAULT 会留下 defaultValue，Room 校验期望 'undefined'，必须重建表；
 * - 索引必须和 @Entity 声明的四个完全同名同列同排序，多一个/少一个都会校验失败。
 */
private fun rebuildRecords(db: SupportSQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS `import_batches` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`platform` TEXT NOT NULL, `fileName` TEXT NOT NULL, " +
            "`createdAt` INTEGER NOT NULL, `bookId` INTEGER NOT NULL)"
    )
    val hasBatchColumn = db.query("PRAGMA table_info(`records`)").use { c ->
        val nameIdx = c.getColumnIndex("name")
        (0 until c.count).any { c.moveToPosition(it); c.getString(nameIdx) == "importBatchId" }
    }
    val batchExpr = if (hasBatchColumn) "`importBatchId`" else "0"
    db.execSQL("DROP TABLE IF EXISTS `records_new`")
    db.execSQL(
        "CREATE TABLE `records_new` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`amount` REAL NOT NULL, `type` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
            "`note` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `bookId` INTEGER NOT NULL, " +
            "`source` INTEGER NOT NULL, `importBatchId` INTEGER NOT NULL)"
    )
    db.execSQL(
        "INSERT INTO `records_new` " +
            "(`id`,`amount`,`type`,`categoryId`,`note`,`timestamp`,`bookId`,`source`,`importBatchId`) " +
            "SELECT `id`,`amount`,`type`,`categoryId`,`note`,`timestamp`,`bookId`,`source`,$batchExpr " +
            "FROM `records`"
    )
    db.execSQL("DROP TABLE `records`")
    db.execSQL("ALTER TABLE `records_new` RENAME TO `records`")
    db.execSQL("CREATE INDEX `index_records_importBatchId` ON `records` (`importBatchId`)")
    db.execSQL("CREATE INDEX `idx_records_timestamp` ON `records` (`timestamp`)")
    db.execSQL("CREATE INDEX `idx_records_category` ON `records` (`categoryId`)")
    db.execSQL("CREATE INDEX `idx_records_book` ON `records` (`bookId`)")
}

/** v3 -> v4：新增导入批次表与账单的 importBatchId 列，用于导入账单管理。 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) = rebuildRecords(db)
}

/** v4 -> v5：修复 v4 迁移遗留的默认值/索引不一致（会导致启动闪退）。同时兼容卡在 v4 的安装。 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) = rebuildRecords(db)
}

/** v6 -> v7：物品表新增保质期(天)、额外费用、计入日均成本、到期提醒(开关+提前天数)。
 *  ALTER 追加列并给出默认值；默认值字面量须与 @ColumnInfo(defaultValue) 完全一致
 *  （extraCost 用 "0" 而非 "0.0"，否则 Room 迁移校验报 defaultValue 不匹配）。 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `items` ADD COLUMN `shelfLifeDays` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `extraCost` REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `countInDailyCost` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `remindEnabled` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `remindDaysBefore` INTEGER NOT NULL DEFAULT -1")
    }
}

/** v7 -> v8：账单与物品双向关联。items 加 recordId，records 加 itemId，均默认 0（无关联）。 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `items` ADD COLUMN `recordId` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `records` ADD COLUMN `itemId` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v8 -> v9：有效期升级。新增 validityType/validityAmount/validityUnit/fixedExpiryDate。
 * 旧数据 shelfLifeDays>0 的记录迁移为「保质期」类型并把天数搬到 validityAmount，历史到期日不丢；
 * 添加/编辑页重写后 shelfLifeDays 由新字段接管（写入时同步保留，兼容旧备份）。
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `items` ADD COLUMN `validityType` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `validityAmount` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `validityUnit` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `fixedExpiryDate` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "UPDATE `items` SET `validityType`=1, `validityAmount`=`shelfLifeDays`, `validityUnit`=0 " +
                "WHERE `shelfLifeDays` > 0"
        )
    }
}

/**
 * v9 -> v10：替换物品内置一级分类为新的 6 个（电子产品/虚拟会员/药品管理/厨房用品/美妆护肤/零食饮品）。
 * 只处理 builtIn=1 的内置分类；用户自定义分类（builtIn=0）与其下物品一律保留。
 * 注意：用户可能在「内置一级分类」下挂自定义二级分类——删除旧内置一级分类前必须先把这些
 * 自定义二级分类提升为一级（parentId=0），否则会被父子级联删除，导致其下物品引用悬空。
 * 物品若直接引用旧内置一级分类，按名称尽量映射到新分类，否则归 0（未分类）。
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 旧内置「一级」分类：id -> name（内置分类默认只有一级，这里限定 parentId=0 更稳妥）
        val old = mutableMapOf<Long, String>()
        db.query("SELECT id, name FROM `item_categories` WHERE `builtIn` = 1 AND `parentId` = 0").use { c ->
            while (c.moveToNext()) old[c.getLong(0)] = c.getString(1)
        }
        // 旧名 -> 新名（名称相同则保持不变）
        val renameMap = mapOf(
            "数码电子" to "电子产品",
            "美妆个护" to "美妆护肤"
        )
        val oldIds = old.keys.toList()
        if (oldIds.isNotEmpty()) {
            val marks = oldIds.joinToString(",") { "?" }
            val args = oldIds.map { it as Any }.toTypedArray()

            // 关键：把挂在旧内置一级分类下的「用户自定义二级分类」提升为一级，
            // 保留其 id 与物品引用，避免被随后的父子级联 DELETE 误删造成数据丢失。
            db.execSQL(
                "UPDATE `item_categories` SET `parentId` = 0 WHERE `parentId` IN ($marks) AND `builtIn` = 0",
                args
            )

            // 先记录物品对旧内置一级分类的直接引用（旧分类id -> 目标新分类名）
            val itemMoves = mutableListOf<Pair<Long, String>>()
            old.forEach { (id, name) ->
                val targetName = renameMap[name] ?: name
                val cnt = db.query(
                    "SELECT COUNT(*) FROM `items` WHERE `categoryId` = ?", arrayOf<Any>(id)
                ).use { c -> c.moveToFirst(); c.getInt(0) }
                if (cnt > 0) itemMoves.add(id to targetName)
            }
            // 删除旧内置分类可能残留的「内置」二级子分类（自定义二级已提升为一级，不受影响）
            db.execSQL("DELETE FROM `item_categories` WHERE `parentId` IN ($marks) AND `builtIn` = 1", args)
            // 删除旧内置一级分类
            db.execSQL("DELETE FROM `item_categories` WHERE `id` IN ($marks)", args)
            // 插入新的 6 个内置分类
            DEFAULT_ITEM_CATEGORIES.forEach { c ->
                db.execSQL(
                    "INSERT INTO `item_categories`(`name`,`colorHex`,`icon`,`builtIn`,`sortOrder`,`parentId`) VALUES(?,?,?,?,?,0)",
                    arrayOf<Any?>(c.name, c.colorHex, c.icon, 1, c.sortOrder)
                )
            }
            // 按新分类名回填物品引用（新分类此时已存在）；无同名新分类则归 0（未分类）
            itemMoves.forEach { (oldId, targetName) ->
                val newId = db.query(
                    "SELECT id FROM `item_categories` WHERE `name` = ? AND `builtIn` = 1 LIMIT 1",
                    arrayOf<Any>(targetName)
                ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                db.execSQL("UPDATE `items` SET `categoryId` = ? WHERE `categoryId` = ?",
                    arrayOf<Any>(newId, oldId))
            }
        } else {
            // 无旧内置分类（异常场景）也确保新分类存在
            DEFAULT_ITEM_CATEGORIES.forEach { c ->
                db.execSQL(
                    "INSERT INTO `item_categories`(`name`,`colorHex`,`icon`,`builtIn`,`sortOrder`,`parentId`) VALUES(?,?,?,?,?,0)",
                    arrayOf<Any?>(c.name, c.colorHex, c.icon, 1, c.sortOrder)
                )
            }
        }
    }
}

/**
 * v10 -> v11：账单增加标签字段，新增周期记账规则表。
 * 默认值字面量必须与 @ColumnInfo(defaultValue) 严格一致（''），否则 Room 迁移校验失败。
 */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `records` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `recurring_rules` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`amount` REAL NOT NULL, `type` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                "`note` TEXT NOT NULL, `tags` TEXT NOT NULL, `bookId` INTEGER NOT NULL, " +
                "`intervalUnit` INTEGER NOT NULL, `intervalValue` INTEGER NOT NULL, " +
                "`startDate` INTEGER NOT NULL, `nextDate` INTEGER NOT NULL, " +
                "`lastGeneratedAt` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurring_rules_nextDate` ON `recurring_rules` (`nextDate`)")
    }
}

/** v5 -> v6：新增记物的物品表与物品分类表，并播种内置分类。旧账单数据完全不动。 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `item_categories` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `icon` TEXT NOT NULL, " +
                "`builtIn` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `parentId` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_item_categories_parentId` ON `item_categories` (`parentId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `items` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `categoryId` INTEGER NOT NULL, `imagePath` TEXT NOT NULL, " +
                "`price` REAL NOT NULL, `purchaseDate` INTEGER NOT NULL, `location` TEXT NOT NULL, " +
                "`quantity` INTEGER NOT NULL, `status` INTEGER NOT NULL, `note` TEXT NOT NULL, " +
                "`bookId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_categoryId` ON `items` (`categoryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_bookId` ON `items` (`bookId`)")
        if (db.query("SELECT COUNT(*) FROM `item_categories`").use { c -> c.moveToFirst(); c.getInt(0) } == 0) {
            seedDefaultItemCategories(db)
        }
    }
}

/**
 * v11 -> v12：账单增加 accountId（0=未指定，历史账单不改动），
 * 新增账户、转账、余额调整三张表并播种默认账户。
 * 默认值字面量必须与 @ColumnInfo(defaultValue) 严格一致（0）。
 */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `records` ADD COLUMN `accountId` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `recurring_rules` ADD COLUMN `accountId` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `accounts` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `type` INTEGER NOT NULL, `kind` INTEGER NOT NULL, " +
                "`initialBalance` REAL NOT NULL, `icon` TEXT NOT NULL, `colorHex` TEXT NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL, `hidden` INTEGER NOT NULL DEFAULT 0, " +
                "`builtIn` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_sortOrder` ON `accounts` (`sortOrder`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transfers` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`fromAccountId` INTEGER NOT NULL, `toAccountId` INTEGER NOT NULL, " +
                "`amount` REAL NOT NULL, `timestamp` INTEGER NOT NULL, `note` TEXT NOT NULL, " +
                "`bookId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transfers_timestamp` ON `transfers` (`timestamp`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `balance_adjustments` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`accountId` INTEGER NOT NULL, `delta` REAL NOT NULL, `timestamp` INTEGER NOT NULL, " +
                "`note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_balance_adjustments_accountId` ON `balance_adjustments` (`accountId`)")
        seedDefaultAccounts(db)
    }
}

/** v13：账单统计排除标记（不计入收支 / 不计入预算），从 SharedPreferences 迁移由 ViewModel 启动时完成 */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `records` ADD COLUMN `excludeFromStats` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `records` ADD COLUMN `excludeFromBudget` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v13 -> v14：物品额外费用由单个数字升级为一对多明细表，
 * 旧 items.extraCost > 0 的记录自动转成一条「原有额外费用」明细并清零旧字段，避免重复计算。
 */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `item_extra_fees` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`itemId` INTEGER NOT NULL, `description` TEXT NOT NULL, `amount` REAL NOT NULL, " +
                "`type` TEXT NOT NULL, `date` INTEGER NOT NULL, " +
                "`countInDailyCost` INTEGER NOT NULL DEFAULT 1)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_item_extra_fees_itemId` ON `item_extra_fees` (`itemId`)")
        db.execSQL(
            "INSERT INTO `item_extra_fees` (`itemId`, `description`, `amount`, `type`, `date`, `countInDailyCost`) " +
                "SELECT `id`, '原有额外费用', `extraCost`, '支出', `purchaseDate`, 1 " +
                "FROM `items` WHERE `extraCost` > 0"
        )
        db.execSQL("UPDATE `items` SET `extraCost` = 0 WHERE `extraCost` > 0")
    }
}

@Database(
    entities = [LedgerBook::class, Category::class, RecordEntity::class, Attachment::class, ImportBatch::class,
        ItemCategory::class, ItemEntity::class, ItemExtraFeeEntity::class, RecurringRule::class,
        AccountEntity::class, TransferEntity::class, BalanceAdjustment::class],
    version = 14,
    exportSchema = false
)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao

    companion object {
        @Volatile private var instance: LedgerDatabase? = null
        fun get(ctx: Context): LedgerDatabase = instance ?: synchronized(this) {
            Room.databaseBuilder(ctx.applicationContext, LedgerDatabase::class.java, "ledger.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                    MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                    MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        // 默认账本
                        db.execSQL(
                            "INSERT INTO ledger_books(id,name,icon,colorHex,builtIn,sortOrder) VALUES(1,?,?,?,?,?)",
                            arrayOf(DEFAULT_BOOK.name, DEFAULT_BOOK.icon, DEFAULT_BOOK.colorHex, 1, DEFAULT_BOOK.sortOrder)
                        )
                        DEFAULT_CATEGORIES.forEach { c ->
                            db.execSQL(
                                "INSERT INTO categories(name,type,colorHex,icon,builtIn,sortOrder,parentId) VALUES(?,?,?,?,?,?,0)",
                                arrayOf(c.name, c.type, c.colorHex, c.icon, 1, c.sortOrder)
                            )
                        }
                        seedDefaultSubcategories(db)
                        seedDefaultItemCategories(db)
                        seedDefaultAccounts(db)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        // 幂等创建查询索引：账单按时间排序、按分类/账本过滤，附件按记录查。
                        // 放在 onOpen 而非 Migration，老用户升级无需变更版本号即可受益。
                        db.execSQL("CREATE INDEX IF NOT EXISTS idx_records_timestamp ON records(timestamp)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS idx_records_category ON records(categoryId)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS idx_records_book ON records(bookId)")
                    }
                })
                .build().also { instance = it }
        }
    }
}
