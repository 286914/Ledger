package com.example.ledger.data

import android.icu.util.ChineseCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 农历日期工具（零依赖，基于系统 ICU，minSdk 24+）。
 * - dayName：农历日名（初一/十五/廿三），供账单日历页占位；
 * - dayLabel：节日 > 节气 > 农历节日 > 农历月首 > 农历日名，供日期选择弹窗日历格子显示。
 */
object LunarUtil {
    private val DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    )
    private val MONTH_NAMES = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月"
    )

    // 公历节日（月 to 日）
    private val SOLAR_FESTIVALS = mapOf(
        1 to mapOf(1 to "元旦"),
        2 to mapOf(14 to "情人节"),
        3 to mapOf(8 to "妇女节", 12 to "植树节"),
        4 to mapOf(1 to "愚人节"),
        5 to mapOf(1 to "劳动节", 4 to "青年节"),
        6 to mapOf(1 to "儿童节"),
        7 to mapOf(1 to "建党节"),
        8 to mapOf(1 to "建军节"),
        9 to mapOf(10 to "教师节"),
        10 to mapOf(1 to "国庆节"),
        11 to mapOf(11 to "光棍节"),
        12 to mapOf(24 to "平安夜", 25 to "圣诞节")
    )

    // 农历节日（农历月 to 农历日）
    private val LUNAR_FESTIVALS = mapOf(
        1 to mapOf(1 to "春节", 15 to "元宵"),
        2 to mapOf(2 to "龙抬头"),
        5 to mapOf(5 to "端午"),
        7 to mapOf(7 to "七夕"),
        8 to mapOf(15 to "中秋"),
        9 to mapOf(9 to "重阳"),
        12 to mapOf(8 to "腊八")
    )

    // 24 节气（小寒起，每月两个）：1900 基准毫秒偏移表，计算出的时刻为中国当地时间
    private val TERM_NAMES = arrayOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨",
        "立夏", "小满", "芒种", "夏至", "小暑", "大暑", "立秋", "处暑",
        "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至"
    )
    private val TERM_INFO = intArrayOf(
        0, 21208, 42467, 63836, 85337, 107014, 128867, 150921,
        173149, 195551, 218072, 240693, 263343, 285989, 308563, 331033,
        353350, 375494, 397447, 419210, 440795, 462224, 483532, 504758
    )
    private const val UTC_1900 = -2208988800000L   // 1900-01-01T00:00Z
    private const val TERM_BASE = 439500000L       // 1900-01-06T02:05Z
    private val CN_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    // 农历换算要构造 GregorianCalendar + ChineseCalendar（ICU 初始化较重），
    // 而日历格子每次选中/滑动都会重组。用有限 LRU 缓存，同一天只算一次。
    private const val MAX_CACHE = 512
    private val cache = object : LinkedHashMap<LocalDate, String>(MAX_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LocalDate, String>?) =
            size > MAX_CACHE
    }
    private val labelCache = object : LinkedHashMap<LocalDate, String>(MAX_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LocalDate, String>?) =
            size > MAX_CACHE
    }

    private fun chineseCalendar(date: LocalDate): ChineseCalendar? = try {
        val gregorian = java.util.GregorianCalendar()
        gregorian.clear()
        gregorian.set(date.year, date.monthValue - 1, date.dayOfMonth)
        ChineseCalendar().apply { time = gregorian.time }
    } catch (e: Exception) {
        null
    }

    /** 返回公历日期对应的农历日名；异常时返回空串 */
    @Synchronized
    fun dayName(date: LocalDate): String {
        cache[date]?.let { return it }
        val result = try {
            val cal = chineseCalendar(date)
            val day = cal?.get(ChineseCalendar.DAY_OF_MONTH) ?: -1
            if (day in 1..30) DAY_NAMES[day - 1] else ""
        } catch (e: Exception) {
            ""
        }
        cache[date] = result
        return result
    }

    /** 纯农历月日（如「冬月十七」「闰二月初一」），用于当日汇总显示 */
    @Synchronized
    fun lunarMonthDay(date: LocalDate): String = try {
        val cal = chineseCalendar(date)
        if (cal == null) "" else {
            val lm = cal.get(ChineseCalendar.MONTH) + 1
            val ld = cal.get(ChineseCalendar.DAY_OF_MONTH)
            val leap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
            val month = MONTH_NAMES.getOrNull(lm - 1).orEmpty()
            val day = DAY_NAMES.getOrNull(ld - 1).orEmpty()
            (if (leap) "闰$month" else month) + day
        }
    } catch (e: Exception) {
        ""
    }

    /** 当天节气名（仅当月两个节气参与计算），无则 null */
    private fun solarTerm(date: LocalDate): String? {
        val base = (date.year - 1900).toDouble()
        for (n in ((date.monthValue - 1) * 2)..((date.monthValue - 1) * 2 + 1)) {
            val ms = (31556925974.7 * base + TERM_INFO[n] * 60000L).toLong() + UTC_1900 + TERM_BASE
            val termDate = Instant.ofEpochMilli(ms).atZone(CN_ZONE).toLocalDate()
            if (termDate == date) return TERM_NAMES[n]
        }
        return null
    }

    /** 日历格子显示：公历节日 > 节气 > 农历节日 > 农历月首 > 农历日名 */
    @Synchronized
    fun dayLabel(date: LocalDate): String {
        labelCache[date]?.let { return it }
        val result = try {
            SOLAR_FESTIVALS[date.monthValue]?.get(date.dayOfMonth)
                ?: solarTerm(date)
                ?: run {
                    val cal = chineseCalendar(date)
                    if (cal == null) "" else {
                        val lm = cal.get(ChineseCalendar.MONTH) + 1
                        val ld = cal.get(ChineseCalendar.DAY_OF_MONTH)
                        val leap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
                        when {
                            // 除夕：次日为正月初一（腊月可能是 29 或 30 天）
                            !leap && chineseCalendar(date.plusDays(1))?.let {
                                it.get(ChineseCalendar.MONTH) == 0 &&
                                it.get(ChineseCalendar.DAY_OF_MONTH) == 1 &&
                                it.get(ChineseCalendar.IS_LEAP_MONTH) != 1
                            } == true -> "除夕"
                            !leap && LUNAR_FESTIVALS[lm]?.get(ld) != null -> LUNAR_FESTIVALS[lm]!![ld]!!
                            ld == 1 && lm in 1..12 -> MONTH_NAMES[lm - 1]
                            ld in 1..30 -> DAY_NAMES[ld - 1]
                            else -> ""
                        }
                    }
                }
        } catch (e: Exception) {
            ""
        }
        labelCache[date] = result
        return result
    }
}
