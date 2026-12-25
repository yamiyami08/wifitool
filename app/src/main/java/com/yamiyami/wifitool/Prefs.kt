package com.yamiyami.wifitool

import android.content.Context

object Prefs {
    private const val FILE = "wifitool"
    private const val KEY_SPEED_MODE = "speed_mode"
    private const val KEY_MONITOR = "monitor_enabled"
    private const val KEY_FLOAT = "float_enabled"
    private const val KEY_FLOAT_HIDDEN = "float_hidden"
    private const val KEY_FLOAT_X = "float_x"
    private const val KEY_FLOAT_Y = "float_y"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 0 = 近似版（不需要 Shizuku），1 = Shizuku 精确版 */
    fun getSpeedMode(ctx: Context): Int = sp(ctx).getInt(KEY_SPEED_MODE, 0)

    fun setSpeedMode(ctx: Context, mode: Int) {
        sp(ctx).edit().putInt(KEY_SPEED_MODE, mode).apply()
    }

    /** 后台统计服务是否开启（默认开启） */
    fun isMonitorEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_MONITOR, true)

    fun setMonitorEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_MONITOR, enabled).apply()
    }

    /** 悬浮窗是否开启（默认关闭，需要用户在“悬浮窗”页打开） */
    fun isFloatEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FLOAT, false)

    fun setFloatEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_FLOAT, enabled).apply()
    }

    /** 悬浮窗当前是否收成了贴左边的小竖条 */
    fun isFloatHidden(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FLOAT_HIDDEN, false)

    fun setFloatHidden(ctx: Context, hidden: Boolean) {
        sp(ctx).edit().putBoolean(KEY_FLOAT_HIDDEN, hidden).apply()
    }

    /** 悬浮窗位置（像素）；-1 表示还没保存过，用默认位置 */
    fun getFloatX(ctx: Context): Int = sp(ctx).getInt(KEY_FLOAT_X, -1)

    fun getFloatY(ctx: Context): Int = sp(ctx).getInt(KEY_FLOAT_Y, -1)

    fun setFloatPos(ctx: Context, x: Int, y: Int) {
        sp(ctx).edit().putInt(KEY_FLOAT_X, x).putInt(KEY_FLOAT_Y, y).apply()
    }
}
