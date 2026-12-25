package com.yamiyami.wifitool.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yamiyami.wifitool.Prefs

/** 开机或软件更新后，自动把后台统计服务拉起来，并重新排上看门狗闹钟 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        if (a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (Prefs.isMonitorEnabled(context)) {
                MonitorService.start(context)
                Watchdog.schedule(context)
            }
        }
    }
}
