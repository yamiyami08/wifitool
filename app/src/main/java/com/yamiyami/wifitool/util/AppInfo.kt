package com.yamiyami.wifitool.util

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap

/** 把 uid（数字）换成软件名称和图标，带缓存。第3、4、5步都用它 */
object AppInfoCache {
    class Info(val name: String, val icon: ImageBitmap?)

    private val cache = ConcurrentHashMap<Int, Info>()

    fun peek(uid: Int): Info? = cache[uid]

    /** 可能比较慢，请在后台线程调用 */
    fun load(ctx: Context, uid: Int): Info {
        cache[uid]?.let { return it }
        val info = build(ctx.applicationContext, uid)
        cache[uid] = info
        return info
    }

    private fun build(ctx: Context, uid: Int): Info {
        val pm = ctx.packageManager
        val special: String? = when (uid) {
            1000 -> "Android 系统"
            -4 -> "已卸载软件"
            -5 -> "热点共享"
            0 -> "系统（root）"
            else -> null
        }
        if (special != null) {
            val icon = if (uid == 1000) iconOf(ctx, "android") else null
            return Info(special, icon)
        }
        val pkgs = try {
            pm.getPackagesForUid(uid)
        } catch (e: Exception) {
            null
        }
        if (pkgs.isNullOrEmpty()) return Info("未知软件（$uid）", null)
        // 同一个 uid 可能对应多个包，优先选有桌面图标的那个
        var chosen = pkgs[0]
        for (p in pkgs) {
            if (pm.getLaunchIntentForPackage(p) != null) {
                chosen = p
                break
            }
        }
        val name = try {
            pm.getApplicationInfo(chosen, 0).loadLabel(pm).toString()
        } catch (e: Exception) {
            chosen
        }
        return Info(name, iconOf(ctx, chosen))
    }

    private fun iconOf(ctx: Context, pkg: String): ImageBitmap? {
        return try {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }
}
