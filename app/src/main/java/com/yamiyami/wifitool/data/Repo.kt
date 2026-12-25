package com.yamiyami.wifitool.data

import android.content.Context
import com.yamiyami.wifitool.Permissions
import com.yamiyami.wifitool.util.Format
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SegmentRow(val id: Long, val startMs: Long, val endMs: Long, val rx: Long, val tx: Long) {
    val total: Long get() = rx + tx
}

data class PieceRow(val id: Long, val startMs: Long, val endMs: Long, val rx: Long, val tx: Long) {
    val total: Long get() = rx + tx
}

/** uid 是安卓给每个软件分配的编号；rx=下载，tx=上传 */
data class AppUsage(val uid: Int, val rx: Long, val tx: Long) {
    val total: Long get() = rx + tx
}

/** 第3、4步的界面从这里取数据 */
object Repo {

    /** “今天”是哪一天：取 当前时间 和 历史最高时间 中较晚的那天，所以手动回拨时间时“今天”不会倒退 */
    fun currentDay(ctx: Context): Int {
        val high = Recorder.prefs(ctx).getLong("high_water", 0L)
        return Recorder.dayKey(maxOf(System.currentTimeMillis(), high))
    }

    /** 某天的 WiFi 总量：Pair(下载, 上传) */
    fun dayTotal(ctx: Context, day: Int): Pair<Long, Long> {
        val db = Db.get(ctx).readableDatabase
        db.rawQuery(
            "SELECT IFNULL(SUM(u.rx),0), IFNULL(SUM(u.tx),0) FROM segment s " +
                "JOIN piece p ON p.seg_id = s.id JOIN piece_usage u ON u.piece_id = p.id WHERE s.day = ?",
            arrayOf(day.toString())
        ).use { c ->
            if (c.moveToFirst()) return Pair(c.getLong(0), c.getLong(1))
        }
        return Pair(0L, 0L)
    }

    /** 功能1：某天的所有 WiFi 连接段（按开始时间从早到晚） */
    fun segments(ctx: Context, day: Int): List<SegmentRow> {
        val out = ArrayList<SegmentRow>()
        val db = Db.get(ctx).readableDatabase
        db.rawQuery(
            "SELECT s.id, s.start_ms, s.end_ms, IFNULL(SUM(u.rx),0), IFNULL(SUM(u.tx),0) FROM segment s " +
                "LEFT JOIN piece p ON p.seg_id = s.id LEFT JOIN piece_usage u ON u.piece_id = p.id " +
                "WHERE s.day = ? GROUP BY s.id ORDER BY s.start_ms",
            arrayOf(day.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(SegmentRow(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4)))
        }
        return out
    }

    /** 某个连接段内各软件的用量（从大到小） */
    fun segmentApps(ctx: Context, segId: Long): List<AppUsage> = queryApps(
        ctx,
        "SELECT u.uid, SUM(u.rx), SUM(u.tx) FROM piece p JOIN piece_usage u ON u.piece_id = p.id " +
            "WHERE p.seg_id = ? GROUP BY u.uid ORDER BY SUM(u.rx) + SUM(u.tx) DESC",
        segId.toString()
    )

    /** 功能2：某天按小时的片段（按时间从早到晚；没连 WiFi 的时段不存在） */
    fun pieces(ctx: Context, day: Int): List<PieceRow> {
        val out = ArrayList<PieceRow>()
        val db = Db.get(ctx).readableDatabase
        db.rawQuery(
            "SELECT p.id, p.start_ms, p.end_ms, IFNULL(SUM(u.rx),0), IFNULL(SUM(u.tx),0) FROM piece p " +
                "JOIN segment s ON s.id = p.seg_id LEFT JOIN piece_usage u ON u.piece_id = p.id " +
                "WHERE s.day = ? GROUP BY p.id ORDER BY p.start_ms",
            arrayOf(day.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(PieceRow(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4)))
        }
        return out
    }

    fun pieceApps(ctx: Context, pieceId: Long): List<AppUsage> = queryApps(
        ctx,
        "SELECT uid, rx, tx FROM piece_usage WHERE piece_id = ? ORDER BY rx + tx DESC",
        pieceId.toString()
    )

    /** 功能3：某天各软件的总用量（从大到小） */
    fun dayApps(ctx: Context, day: Int): List<AppUsage> = queryApps(
        ctx,
        "SELECT u.uid, SUM(u.rx), SUM(u.tx) FROM segment s JOIN piece p ON p.seg_id = s.id " +
            "JOIN piece_usage u ON u.piece_id = p.id WHERE s.day = ? GROUP BY u.uid " +
            "ORDER BY SUM(u.rx) + SUM(u.tx) DESC",
        day.toString()
    )

    private fun queryApps(ctx: Context, sql: String, arg: String): List<AppUsage> {
        val out = ArrayList<AppUsage>()
        val db = Db.get(ctx).readableDatabase
        db.rawQuery(sql, arrayOf(arg)).use { c ->
            while (c.moveToNext()) out.add(AppUsage(c.getInt(0), c.getLong(1), c.getLong(2)))
        }
        return out
    }

    /** 复制到剪贴板给开发者看的诊断文字 */
    fun diagnostics(ctx: Context): String {
        val sp = Recorder.prefs(ctx)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        fun t(ms: Long) = if (ms <= 0L) "无" else fmt.format(Date(ms))
        val day = currentDay(ctx)
        val total = dayTotal(ctx, day)
        val db = Db.get(ctx).readableDatabase
        fun count(sql: String): Long {
            db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) return c.getLong(0) }
            return -1L
        }
        val sb = StringBuilder()
        sb.append("wifitool 诊断\n")
        sb.append("现在: ").append(t(System.currentTimeMillis())).append('\n')
        sb.append("使用情况权限: ").append(Permissions.hasUsageAccess(ctx)).append('\n')
        sb.append("当前连着WiFi: ").append(sp.getBoolean("connected", false)).append('\n')
        sb.append("快照已建立: ").append(sp.getBoolean("baseline_ready", false)).append('\n')
        sb.append("上次刷新: ").append(t(sp.getLong("last_flush", 0L))).append('\n')
        sb.append("历史最高时间: ").append(t(sp.getLong("high_water", 0L))).append('\n')
        sb.append("今天(day): ").append(day).append('\n')
        sb.append("今日 下载 ").append(Format.bytes(total.first)).append(" 上传 ").append(Format.bytes(total.second)).append('\n')
        sb.append("今日连接段数: ").append(segments(ctx, day).size).append('\n')
        sb.append("今日小时片段数: ").append(pieces(ctx, day).size).append('\n')
        sb.append("库内总行数 segment/piece/usage: ")
            .append(count("SELECT COUNT(*) FROM segment")).append('/')
            .append(count("SELECT COUNT(*) FROM piece")).append('/')
            .append(count("SELECT COUNT(*) FROM piece_usage")).append('\n')
        sb.append("今日前5名(uid 下载/上传):\n")
        for (a in dayApps(ctx, day).take(5)) {
            sb.append("  ").append(a.uid).append("  ").append(Format.bytes(a.rx)).append(" / ").append(Format.bytes(a.tx)).append('\n')
        }
        return sb.toString()
    }
}
