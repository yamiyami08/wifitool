package com.yamiyami.wifitool.util

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** 日期/时间显示用的小工具。day 是形如 20261213 的整数 */
object TimeFmt {
    fun date(day: Int): LocalDate = LocalDate.of(day / 10000, (day / 100) % 100, day % 100)

    fun key(d: LocalDate): Int = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth

    fun shift(day: Int, delta: Int): Int = key(date(day).plusDays(delta.toLong()))

    fun dayStartMs(day: Int): Long =
        date(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 时刻显示为 HH:mm（四舍五入到分钟）；恰好是次日 0 点时显示 24:00 */
    fun clock(ms: Long, day: Int): String {
        var mins = ((ms - dayStartMs(day)) + 30_000L) / 60_000L
        if (mins < 0L) mins = 0L
        if (mins > 1440L) mins = 1440L
        return String.format(Locale.US, "%02d:%02d", mins / 60L, mins % 60L)
    }

    fun range(startMs: Long, endMs: Long, day: Int): String =
        clock(startMs, day) + " – " + clock(maxOf(startMs, endMs), day)

    fun duration(ms: Long): String {
        val mins = ms / 60_000L
        return when {
            mins < 1L -> "不足1分钟"
            mins < 60L -> "${mins}分钟"
            mins % 60L == 0L -> "${mins / 60L}小时"
            else -> "${mins / 60L}小时${mins % 60L}分"
        }
    }

    fun dayTitle(day: Int, today: Int): String {
        val d = date(day)
        val week = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
        val base = "${d.monthValue}月${d.dayOfMonth}日 $week"
        return when (day) {
            today -> "$base · 今天"
            shift(today, -1) -> "$base · 昨天"
            else -> base
        }
    }
}
