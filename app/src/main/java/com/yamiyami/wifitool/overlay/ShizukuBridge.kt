package com.yamiyami.wifitool.overlay

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * Shizuku 接入层（客户端一侧）。所有调用都包了 try/catch：
 * 没装 Shizuku、没启动、没授权、读不到数据，都只是“不可用”，悬浮窗会自动退回近似版。
 */
object ShizukuBridge {
    private const val TAG = "WifiToolShizuku"
    const val PKG = "moe.shizuku.privileged.api"
    private const val REQ_CODE = 4242

    @Volatile private var binder: IBinder? = null
    private var args: Shizuku.UserServiceArgs? = null
    private var binding = false
    private val main = Handler(Looper.getMainLooper())

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            binding = false
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            binding = false
        }
    }

    /** 0 = Shizuku 没运行/没装；1 = 在运行但还没授权给本软件；2 = 可用 */
    fun status(): Int {
        return try {
            if (!Shizuku.pingBinder()) 0
            else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) 2
            else 1
        } catch (t: Throwable) {
            0
        }
    }

    fun requestPermission() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.shouldShowRequestPermissionRationale()) {
                Shizuku.requestPermission(REQ_CODE)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "requestPermission failed: $t")
        }
    }

    /** 已授权 + 已连上 Shizuku 里的读数服务才算就绪；没连上就在后台发起连接，下一秒再看 */
    fun isReady(ctx: Context): Boolean {
        if (status() != 2) return false
        val b = binder
        if (b != null && b.isBinderAlive) return true
        ensureBound(ctx.applicationContext)
        return false
    }

    private fun ensureBound(ctx: Context) {
        if (binding) return
        binding = true
        main.post {
            try {
                val a = args ?: Shizuku.UserServiceArgs(
                    ComponentName(ctx.packageName, ShizukuSpeedService::class.java.name)
                ).processNameSuffix("speed").debuggable(false).daemon(false).version(1).also { args = it }
                Shizuku.bindUserService(a, conn)
            } catch (t: Throwable) {
                Log.w(TAG, "bind failed: $t")
                binding = false
            }
        }
    }

    /** 查询一批 uid 的累计流量。读不到（返回 -1）的 uid 跳过；全部读不到返回 null */
    fun readUids(uids: IntArray): HashMap<Int, LongArray>? {
        val b = binder ?: return null
        if (uids.isEmpty()) return null
        val d = Parcel.obtain()
        val r = Parcel.obtain()
        try {
            d.writeIntArray(uids)
            b.transact(ShizukuSpeedService.CODE_QUERY, d, r, 0)
            r.readException()
            val rx = r.createLongArray() ?: return null
            val tx = r.createLongArray() ?: return null
            val map = HashMap<Int, LongArray>()
            for (i in uids.indices) {
                if (i < rx.size && i < tx.size && rx[i] >= 0L && tx[i] >= 0L) {
                    map[uids[i]] = longArrayOf(rx[i], tx[i])
                }
            }
            return if (map.isEmpty()) null else map
        } catch (t: Throwable) {
            Log.w(TAG, "read failed: $t")
            return null
        } finally {
            d.recycle()
            r.recycle()
        }
    }
}
