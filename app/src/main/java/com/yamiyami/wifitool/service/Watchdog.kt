package com.yamiyami.wifitool.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.yamiyami.wifitool.Prefs

/**
 * 后台保活的“看门狗”：用系统闹钟每隔约 1 分钟唤醒一次。
 * 闹钟由系统保管，即使本软件的进程被杀掉，闹钟照样会响；响了以后：
 *  - 服务还活着：顺便刷新一次统计
 *  - 服务已经没了：尝试把它重新拉起来（需要“不受电池优化限制”，否则安卓可能不允许从后台启动）
 */
object Watchdog {
    private const val TAG = "WifiToolWatchdog"
    private const val ACTION = "com.yamiyami.wifitool.WATCHDOG"
    const val INTERVAL_MS = 60_000L

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx.applicationContext, 7,
        Intent(ctx.applicationContext, WatchdogReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(ctx: Context, delayMs: Long = INTERVAL_MS) {
        try {
            val am = ctx.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pending(ctx)
            )
        } catch (e: Exception) {
            Log.w(TAG, "schedule failed: $e")
        }
    }

    fun cancel(ctx: Context) {
        try {
            val am = ctx.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pending(ctx))
        } catch (e: Exception) {
            Log.w(TAG, "cancel failed: $e")
        }
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Prefs.isMonitorEnabled(context)) {
            Watchdog.cancel(context)
            return
        }
        val s = MonitorService.instance
        if (s != null) {
            s.onWatchdogTick()
        } else {
            MonitorService.start(context)
        }
        // 无论如何都排下一次，形成“一直自己叫醒自己”的循环
        Watchdog.schedule(context)
    }
}
