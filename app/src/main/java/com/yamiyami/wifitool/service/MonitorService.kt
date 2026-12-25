package com.yamiyami.wifitool.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.content.res.Configuration
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yamiyami.wifitool.MainActivity
import com.yamiyami.wifitool.Prefs
import com.yamiyami.wifitool.R
import com.yamiyami.wifitool.data.Recorder
import com.yamiyami.wifitool.data.Repo
import com.yamiyami.wifitool.overlay.FloatController
import com.yamiyami.wifitool.util.Format

/**
 * 常驻后台的统计服务：监听 WiFi 连接/断开，定时刷新流量记录。
 * 悬浮窗（overlay/FloatController）也由这个服务持有：服务活着，悬浮窗就活着。
 * 保活：前台服务 + START_STICKY + 看门狗闹钟（Watchdog）+ 开机/更新自启 + 电池优化白名单引导。
 */
class MonitorService : Service() {

    companion object {
        private const val TAG = "WifiToolService"
        private const val CHANNEL = "monitor"
        private const val NOTIF_ID = 1001
        const val ACTION_APPLY_FLOAT = "com.yamiyami.wifitool.APPLY_FLOAT"
        private const val TICK_MS = 20_000L      // 亮屏时每 20 秒刷新一次
        private const val TAIL_DELAY_MS = 3_000L // 断开 WiFi 后等几秒，把迟到的流量并入

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "start failed: $e")
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }

        /** 服务当前是否在运行（同一进程内才准；进程被杀后自然为 null） */
        @Volatile
        var instance: MonitorService? = null

        /** 悬浮窗设置变了（开关/隐藏/权限）：让服务按最新设置显示或移除悬浮窗 */
        fun applyFloat(ctx: Context) {
            val s = instance
            if (s != null) {
                s.floatCtl.refresh()
                return
            }
            if (!Prefs.isMonitorEnabled(ctx)) return
            try {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, MonitorService::class.java).setAction(ACTION_APPLY_FLOAT)
                )
            } catch (e: Exception) {
                Log.w(TAG, "applyFloat start failed: $e")
            }
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var cm: ConnectivityManager
    private lateinit var floatCtl: FloatController
    private lateinit var rec: Recorder
    private val wifiNets = HashSet<Network>()
    private var lastText = ""

    private val tickRunnable = object : Runnable {
        override fun run() {
            doFlush()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val now = System.currentTimeMillis()
            synchronized(wifiNets) { wifiNets.add(network) }
            safe { rec.onNetworkState(true, now) }
            refreshNotification()
        }

        override fun onLost(network: Network) {
            val now = System.currentTimeMillis()
            val empty = synchronized(wifiNets) {
                wifiNets.remove(network)
                wifiNets.isEmpty()
            }
            safe { rec.onNetworkState(!empty, now) }
            if (empty) {
                handler.postDelayed({
                    safe { rec.finishTail(System.currentTimeMillis()) }
                    refreshNotification()
                }, TAIL_DELAY_MS)
            }
            refreshNotification()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    floatCtl.setScreenOn(false)
                    handler.removeCallbacks(tickRunnable)
                    doFlush()
                }
                Intent.ACTION_SCREEN_ON -> {
                    floatCtl.setScreenOn(true)
                    handler.removeCallbacks(tickRunnable)
                    handler.post(tickRunnable)
                }
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED -> doFlush()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val n = buildNotification("正在启动…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }

        thread = HandlerThread("wifitool-monitor").also { it.start() }
        handler = Handler(thread.looper)
        cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        rec = Recorder.get(this)
        floatCtl = FloatController(this)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)

        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        cm.registerNetworkCallback(req, netCallback, handler)

        handler.post { syncInitial() }
        handler.postDelayed(tickRunnable, TICK_MS)
        Watchdog.schedule(this)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        floatCtl.setScreenOn(pm.isInteractive)
        floatCtl.refresh()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_APPLY_FLOAT) floatCtl.refresh()
        return START_STICKY
    }

    /** 看门狗闹钟响了，而且服务还活着：顺手刷新一次统计 */
    fun onWatchdogTick() {
        handler.post { doFlush() }
    }

    /** 用户把软件从最近任务划掉：尽快让看门狗再检查一次（部分手机会连服务一起杀） */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Watchdog.schedule(this, 3_000L)
        super.onTaskRemoved(rootIntent)
    }

    /** 折叠屏开合 / 转屏：把悬浮窗拉回屏幕范围内 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        floatCtl.onConfigChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        instance = null
        floatCtl.destroy()
        handler.removeCallbacksAndMessages(null)
        try { cm.unregisterNetworkCallback(netCallback) } catch (_: Exception) {}
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        // 只有用户主动关闭统计才取消看门狗；否则保留，让它在服务被系统杀掉后把服务拉起来
        if (!Prefs.isMonitorEnabled(this)) Watchdog.cancel(this)
        val now = System.currentTimeMillis()
        safe {
            if (Prefs.isMonitorEnabled(this)) {
                rec.flush(now)
            } else {
                // 用户主动关闭：先结算，再把状态置为未连接，避免下次开启时把关闭期间算进去
                rec.onNetworkState(false, now)
                rec.finishTail(now)
            }
        }
        thread.quitSafely()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 内部

    private fun safe(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "error: $e")
        }
    }

    private fun doFlush() {
        safe { rec.flush(System.currentTimeMillis()) }
        refreshNotification()
    }

    @Suppress("DEPRECATION")
    private fun syncInitial() {
        val now = System.currentTimeMillis()
        val found = cm.allNetworks.filter {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val has = synchronized(wifiNets) {
            wifiNets.addAll(found)
            wifiNets.isNotEmpty()
        }
        safe { rec.onNetworkState(has, now) }
        refreshNotification()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "WiFi 流量统计", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_wifi)
        .setContentTitle("WiFi 流量统计运行中")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun refreshNotification() {
        safe {
            val total = Repo.dayTotal(this, Repo.currentDay(this))
            val state = if (Recorder.isConnected(this)) "已连接 WiFi" else "未连接 WiFi"
            val text = "$state · 今日 " + Format.bytes(total.first + total.second)
            if (text != lastText) {
                lastText = text
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(text))
            }
        }
    }
}
