package com.yamiyami.wifitool.overlay

import android.Manifest
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.SystemClock
import com.yamiyami.wifitool.Prefs
import com.yamiyami.wifitool.data.Recorder

/**
 * 每秒调用一次 sample()，返回“这一秒的实时网速”（字节/秒）。
 * 必须在后台线程调用（不是主线程）。
 *
 * 两种数据来源：
 *  - 近似版：系统 NetworkStatsManager 的各软件 WiFi 累计流量，前后两次相减。
 *  - Shizuku 版：通过 Shizuku 拿到更高权限，直接读各软件实时累计流量（更及时）。
 *    Shizuku 没就绪或读不到时，自动退回近似版。
 * 顶部“总网速”优先用 WiFi 网卡自己的计数器（更平滑），读不到再用各软件相加。
 */
class SpeedSampler(context: Context) {

    class AppSpeed(val uid: Int, val rx: Long, val tx: Long)
    class Snapshot(val rx: Long, val tx: Long, val apps: List<AppSpeed>)

    private val app = context.applicationContext
    private val nsm = app.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var prev: HashMap<Int, LongArray>? = null
    private var prevAt = 0L
    private var prevEff = -1

    // 近似版：固定一个查询起点，保证累计值只增不减；每小时换一次起点
    private var winStart = 0L
    private var winAt = 0L

    // WiFi 网卡计数器
    private var iface: String? = null
    private var ifaceAt = -1_000_000L
    private var prevIfRx = -1L
    private var prevIfTx = -1L
    private var prevIfAt = 0L

    // Shizuku 版要查询的 uid 列表
    private var uids = IntArray(0)
    private var uidsAt = -1_000_000L

    /** 重新开始（比如亮屏恢复、切换模式）：丢掉上一次的读数，避免算出一个巨大的“差值” */
    fun reset() {
        prev = null
        prevIfRx = -1L
        prevIfTx = -1L
    }

    fun sample(): Snapshot {
        val now = SystemClock.elapsedRealtime()

        // 没连 WiFi：全部显示 0
        if (!Recorder.isConnected(app)) {
            reset()
            return Snapshot(0L, 0L, emptyList())
        }

        var eff = 0
        var cur: HashMap<Int, LongArray>? = null
        if (Prefs.getSpeedMode(app) == 1 && ShizukuBridge.isReady(app)) {
            refreshUids(now)
            cur = ShizukuBridge.readUids(uids)
            if (cur != null) eff = 1
        }
        if (cur == null) cur = readApprox(now)
        if (eff != prevEff) {
            prev = null
            prevEff = eff
        }

        // ---- 各软件速度
        val p = prev
        val dt = now - prevAt
        val apps = ArrayList<AppSpeed>()
        var sumRx = 0L
        var sumTx = 0L
        if (cur != null) {
            if (p != null && dt > 0L) {
                for ((uid, a) in cur) {
                    val o = p[uid] ?: continue
                    val drx = maxOf(0L, a[0] - o[0])
                    val dtx = maxOf(0L, a[1] - o[1])
                    if (drx == 0L && dtx == 0L) continue
                    val rxs = drx * 1000L / dt
                    val txs = dtx * 1000L / dt
                    sumRx += rxs
                    sumTx += txs
                    apps.add(AppSpeed(uid, rxs, txs))
                }
            }
            prev = cur
            prevAt = now
        }

        // ---- 总速度：优先用 WiFi 网卡计数器
        var totRx = sumRx
        var totTx = sumTx
        val name = wifiIface(now)
        if (name != null) {
            val ifRx = TrafficStats.getRxBytes(name)
            val ifTx = TrafficStats.getTxBytes(name)
            if (ifRx >= 0L && ifTx >= 0L) {
                val dti = now - prevIfAt
                if (prevIfRx >= 0L && prevIfTx >= 0L && dti > 0L) {
                    totRx = maxOf(0L, ifRx - prevIfRx) * 1000L / dti
                    totTx = maxOf(0L, ifTx - prevIfTx) * 1000L / dti
                }
                prevIfRx = ifRx
                prevIfTx = ifTx
                prevIfAt = now
            }
        }
        return Snapshot(totRx, totTx, apps)
    }

    // ------------------------------------------------------------------ 近似版

    private fun readApprox(now: Long): HashMap<Int, LongArray>? {
        if (winStart == 0L || now - winAt > 3_600_000L) {
            winStart = System.currentTimeMillis() - 3L * 3_600_000L
            winAt = now
            prev = null
        }
        return try {
            val end = System.currentTimeMillis() + 24L * 3_600_000L
            @Suppress("DEPRECATION")
            val stats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, winStart, end)
            val map = HashMap<Int, LongArray>()
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val arr = map.getOrPut(bucket.uid) { LongArray(2) }
                arr[0] += bucket.rxBytes
                arr[1] += bucket.txBytes
            }
            stats.close()
            map
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ 公共小工具

    @Suppress("DEPRECATION")
    private fun wifiIface(now: Long): String? {
        if (now - ifaceAt < 10_000L && iface != null) return iface
        ifaceAt = now
        iface = null
        try {
            for (n in cm.allNetworks) {
                val c = cm.getNetworkCapabilities(n) ?: continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    val name = cm.getLinkProperties(n)?.interfaceName
                    if (name != null) {
                        iface = name
                        break
                    }
                }
            }
        } catch (e: Exception) {
            // 忽略
        }
        return iface
    }

    /** Shizuku 版：需要查询的 uid = 有联网权限的软件 + 系统。每 5 分钟刷新一次 */
    private fun refreshUids(now: Long) {
        if (uids.isNotEmpty() && now - uidsAt < 300_000L) return
        uidsAt = now
        val set = HashSet<Int>()
        set.add(1000)
        set.add(0)
        try {
            val pm = app.packageManager
            @Suppress("DEPRECATION")
            for (ai in pm.getInstalledApplications(0)) {
                if (pm.checkPermission(Manifest.permission.INTERNET, ai.packageName) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    set.add(ai.uid)
                }
            }
        } catch (e: Exception) {
            // 忽略
        }
        uids = set.toIntArray()
    }
}
