package com.yamiyami.wifitool.data

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager

object WifiStats {

    /**
     * 读取系统记录的“各软件(uid) WiFi 累计流量”。返回 uid -> [下载字节, 上传字节]。
     * 没有“使用情况访问权限”或读取失败时返回 null。
     * 起点用 0（不依赖当前时钟），这样手动改时间也不会影响读取；程序自己用前后两次的差值算增量。
     */
    fun readTotals(ctx: Context): Map<Int, LongArray>? {
        return try {
            val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val end = System.currentTimeMillis() + 7L * 24 * 3600 * 1000
            @Suppress("DEPRECATION")
            val stats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, 0L, end)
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
        } catch (e: SecurityException) {
            null
        } catch (e: Exception) {
            null
        }
    }
}
