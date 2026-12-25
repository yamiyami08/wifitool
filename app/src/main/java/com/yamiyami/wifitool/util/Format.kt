package com.yamiyami.wifitool.util

import java.util.Locale

object Format {
    /** 1 MB（后面“小于 1 MB 不显示、合并为其他”要用） */
    const val MB = 1024L * 1024L

    fun bytes(b: Long): String {
        val v = b.toDouble()
        return when {
            b < 1024L -> "$b B"
            b < MB -> String.format(Locale.US, "%.0f KB", v / 1024.0)
            b < MB * 1024L -> String.format(Locale.US, "%.1f MB", v / MB)
            else -> String.format(Locale.US, "%.2f GB", v / (MB * 1024.0))
        }
    }
}
