package com.yamiyami.wifitool.overlay

import android.net.TrafficStats
import android.os.Binder
import android.os.Parcel
import kotlin.system.exitProcess

/**
 * 这个类会被 Shizuku 放到“shell 权限的独立进程”里运行（不是在本软件的普通进程里）。
 * 不能用 Context，也不能碰界面。它只做一件事：
 * 收到一串 uid，返回每个 uid 当前的累计 下载/上传 字节（读不到的返回 -1）。
 * 为了少写 AIDL，直接手写 Binder：事务码 1 = 查询，16777115 = Shizuku 要求的“销毁”。
 */
class ShizukuSpeedService : Binder() {

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            CODE_QUERY -> {
                val uids = data.createIntArray() ?: IntArray(0)
                val rx = LongArray(uids.size)
                val tx = LongArray(uids.size)
                for (i in uids.indices) {
                    rx[i] = TrafficStats.getUidRxBytes(uids[i])
                    tx[i] = TrafficStats.getUidTxBytes(uids[i])
                }
                reply?.writeNoException()
                reply?.writeLongArray(rx)
                reply?.writeLongArray(tx)
                return true
            }
            CODE_DESTROY -> {
                reply?.writeNoException()
                exitProcess(0)
            }
        }
        return super.onTransact(code, data, reply, flags)
    }

    companion object {
        const val CODE_QUERY = 1
        const val CODE_DESTROY = 16777115
    }
}
