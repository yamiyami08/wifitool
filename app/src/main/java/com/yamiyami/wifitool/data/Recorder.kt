package com.yamiyami.wifitool.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 流量记录核心。所有方法线程安全（synchronized）。
 *
 * 工作方式：
 * 1. 每次“刷新(flush)”读取系统的各软件 WiFi 累计流量，和上次的快照相减得到增量。
 * 2. 如果当前处于 WiFi 连接状态，把增量按时间比例分配到“上次刷新 -> 现在”覆盖的每个整点小时片段里。
 *    （刷新可能因为息屏/被系统延迟，所以要按时间比例拆开，保证每小时、每天的数据不串。）
 * 3. 每天本地 0 点自然切到新的一天（按小时片段的日期归属，天然实现“跨 0 点只算 0 点之后”）。
 * 4. 时间回拨：记录历史最高时间 high_water；当前时间低于它时，这段“重复的时间”里的流量直接丢弃，
 *    等时间重新超过 high_water 才继续叠加；已经记录的数据和“今天”的归属都不回退。
 */
class Recorder private constructor(private val ctx: Context) {

    companion object {
        private const val PREF = "recorder"
        private const val K_CONN = "connected"
        private const val K_CONN_ID = "conn_id"
        private const val K_LAST = "last_flush"
        private const val K_HIGH = "high_water"
        private const val K_READY = "baseline_ready"
        private const val K_TAIL = "tail_pending"
        private const val K_LAST_PIECE = "last_piece"
        private const val K_PRUNE_DAY = "prune_day"

        /** 时间回拨容忍值：联网校时造成的几秒误差不算回拨 */
        const val REPLAY_TOLERANCE_MS = 3_000L

        /** 两次刷新间隔超过它（比如服务被杀很久），就只把流量放到最近这段时间里，避免编造很长的连接时长 */
        const val MAX_GAP_MS = 6 * 3_600_000L
        const val FALLBACK_SPAN_MS = 10 * 60_000L

        /** 数据库里最多保留的天数 */
        const val KEEP_DAYS = 35L

        @Volatile
        private var inst: Recorder? = null

        fun get(ctx: Context): Recorder =
            inst ?: synchronized(this) {
                inst ?: Recorder(ctx.applicationContext).also { inst = it }
            }

        fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

        fun isConnected(ctx: Context): Boolean = prefs(ctx).getBoolean(K_CONN, false)

        /** 本地日期 -> 20261213 这样的整数 */
        fun dayKey(ms: Long): Int {
            val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
            return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
        }
    }

    private class Slice(val hourStart: Long, val day: Int, val start: Long, val end: Long)

    private val sp = prefs(ctx)
    private val baseline: HashMap<Int, LongArray> = loadBaseline()
    private val dirty = HashSet<Int>()

    // ---------------------------------------------------------------- 对外接口

    /** 定时刷新 / 系统时间变化 / 息屏亮屏时调用 */
    @Synchronized
    fun flush(now: Long) {
        flushInternal(now)
    }

    /** WiFi 连上或断开时调用（先把旧状态下的流量结算，再切换状态） */
    @Synchronized
    fun onNetworkState(connected: Boolean, now: Long) {
        flushInternal(now)
        val was = sp.getBoolean(K_CONN, false)
        if (connected == was) return
        val e = sp.edit()
        if (connected) {
            val db = Db.get(ctx).readableDatabase
            val maxInDb = queryLong(db, "SELECT IFNULL(MAX(conn_id),0) FROM segment")
            val next = maxOf(maxInDb, sp.getLong(K_CONN_ID, 0L)) + 1L
            e.putLong(K_CONN_ID, next).putBoolean(K_CONN, true).putBoolean(K_TAIL, false)
        } else {
            // 断开后系统统计可能还有几秒延迟，先标记“尾巴待结算”，几秒后再调用 finishTail
            e.putBoolean(K_CONN, false).putBoolean(K_TAIL, true)
        }
        e.apply()
    }

    /** 断开 WiFi 几秒后调用：把迟到的那一点流量并入刚结束的那一段 */
    @Synchronized
    fun finishTail(now: Long) {
        flushInternal(now)
        sp.edit().putBoolean(K_TAIL, false).apply()
    }

    // ---------------------------------------------------------------- 刷新主流程

    private fun flushInternal(now: Long) {
        val db = Db.get(ctx).writableDatabase
        val connected = sp.getBoolean(K_CONN, false)
        val tail = sp.getBoolean(K_TAIL, false)
        var last = sp.getLong(K_LAST, 0L)
        val high = sp.getLong(K_HIGH, 0L)
        if (last == 0L) last = now

        val delta = readDelta()
        var newHigh = high

        db.beginTransaction()
        try {
            persistBaseline(db)
            if (now < high - REPLAY_TOLERANCE_MS) {
                // 时间被回拨：这段“重复的时间”里的流量不统计（增量已丢弃，快照已推进）
            } else {
                if (connected) {
                    var start = maxOf(last, high)
                    if (now - start > MAX_GAP_MS) start = now - FALLBACK_SPAN_MS
                    if (start > now) start = now
                    distribute(db, start, now, delta)
                } else if (tail && delta.isNotEmpty()) {
                    val pid = sp.getLong(K_LAST_PIECE, 0L)
                    if (pid > 0L) {
                        for ((uid, d) in delta) addUsage(db, pid, uid, d[0], d[1])
                    }
                }
                maybePrune(db, now)
                newHigh = maxOf(high, now)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        sp.edit().putLong(K_LAST, now).putLong(K_HIGH, newHigh).apply()
    }

    /** 读系统累计值，和上次快照相减。第一次只建立快照，不产生增量。 */
    private fun readDelta(): Map<Int, LongArray> {
        val totals = WifiStats.readTotals(ctx) ?: return emptyMap()
        if (!sp.getBoolean(K_READY, false)) {
            for ((uid, t) in totals) {
                baseline[uid] = t.copyOf()
                dirty.add(uid)
            }
            sp.edit().putBoolean(K_READY, true).apply()
            return emptyMap()
        }
        val delta = HashMap<Int, LongArray>()
        for ((uid, t) in totals) {
            val b = baseline[uid]
            val drx = if (b == null) t[0] else if (t[0] >= b[0]) t[0] - b[0] else 0L
            val dtx = if (b == null) t[1] else if (t[1] >= b[1]) t[1] - b[1] else 0L
            if (drx > 0L || dtx > 0L) delta[uid] = longArrayOf(drx, dtx)
            if (b == null || b[0] != t[0] || b[1] != t[1]) {
                baseline[uid] = t.copyOf()
                dirty.add(uid)
            }
        }
        return delta
    }

    private fun loadBaseline(): HashMap<Int, LongArray> {
        val map = HashMap<Int, LongArray>()
        val db = Db.get(ctx).readableDatabase
        db.rawQuery("SELECT uid, rx, tx FROM baseline", null).use { c ->
            while (c.moveToNext()) {
                map[c.getInt(0)] = longArrayOf(c.getLong(1), c.getLong(2))
            }
        }
        return map
    }

    private fun persistBaseline(db: SQLiteDatabase) {
        for (uid in dirty) {
            val b = baseline[uid] ?: continue
            db.execSQL(
                "INSERT OR REPLACE INTO baseline(uid, rx, tx) VALUES(?,?,?)",
                arrayOf<Any>(uid, b[0], b[1])
            )
        }
        dirty.clear()
    }

    // ---------------------------------------------------------------- 把增量分配到小时片段

    private fun distribute(db: SQLiteDatabase, start: Long, end: Long, delta: Map<Int, LongArray>) {
        val connId = sp.getLong(K_CONN_ID, 1L)
        val slices = splitByHour(start, end)
        val total = (end - start).coerceAtLeast(1L)
        val remRx = HashMap<Int, Long>()
        val remTx = HashMap<Int, Long>()
        for ((uid, d) in delta) {
            remRx[uid] = d[0]
            remTx[uid] = d[1]
        }
        var lastPiece = 0L
        for ((i, s) in slices.withIndex()) {
            val pid = ensurePiece(db, connId, s)
            lastPiece = pid
            val isLast = i == slices.size - 1
            for ((uid, d) in delta) {
                val leftRx = remRx[uid] ?: 0L
                val leftTx = remTx[uid] ?: 0L
                val rx: Long
                val tx: Long
                if (isLast) {
                    rx = leftRx
                    tx = leftTx
                } else {
                    val frac = (s.end - s.start).toDouble() / total.toDouble()
                    rx = (d[0].toDouble() * frac).toLong().coerceIn(0L, leftRx)
                    tx = (d[1].toDouble() * frac).toLong().coerceIn(0L, leftTx)
                }
                remRx[uid] = leftRx - rx
                remTx[uid] = leftTx - tx
                addUsage(db, pid, uid, rx, tx)
            }
        }
        sp.edit().putLong(K_LAST_PIECE, lastPiece).apply()
    }

    private fun splitByHour(start: Long, end: Long): List<Slice> {
        val zone = ZoneId.systemDefault()
        val out = ArrayList<Slice>()
        var cur = start
        while (cur < end) {
            val z = Instant.ofEpochMilli(cur).atZone(zone)
            val hourStart = z.truncatedTo(ChronoUnit.HOURS)
            val nextHour = hourStart.plusHours(1).toInstant().toEpochMilli()
            val b = minOf(nextHour, end)
            val d = z.toLocalDate()
            out.add(
                Slice(
                    hourStart.toInstant().toEpochMilli(),
                    d.year * 10000 + d.monthValue * 100 + d.dayOfMonth,
                    cur,
                    b
                )
            )
            cur = b
        }
        if (out.isEmpty()) {
            val z = Instant.ofEpochMilli(end).atZone(zone)
            val d = z.toLocalDate()
            out.add(
                Slice(
                    z.truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli(),
                    d.year * 10000 + d.monthValue * 100 + d.dayOfMonth,
                    end,
                    end
                )
            )
        }
        return out
    }

    private fun ensurePiece(db: SQLiteDatabase, connId: Long, s: Slice): Long {
        var segId = queryLong(
            db, "SELECT id FROM segment WHERE conn_id=? AND day=?",
            connId.toString(), s.day.toString()
        )
        if (segId < 0L) {
            val cv = ContentValues()
            cv.put("conn_id", connId)
            cv.put("day", s.day)
            cv.put("start_ms", s.start)
            cv.put("end_ms", s.end)
            segId = db.insert("segment", null, cv)
        } else {
            db.execSQL(
                "UPDATE segment SET end_ms = MAX(end_ms, ?) WHERE id=?",
                arrayOf<Any>(s.end, segId)
            )
        }
        var pid = queryLong(
            db, "SELECT id FROM piece WHERE seg_id=? AND hour_start=?",
            segId.toString(), s.hourStart.toString()
        )
        if (pid < 0L) {
            val cv = ContentValues()
            cv.put("seg_id", segId)
            cv.put("hour_start", s.hourStart)
            cv.put("start_ms", s.start)
            cv.put("end_ms", s.end)
            pid = db.insert("piece", null, cv)
        } else {
            db.execSQL(
                "UPDATE piece SET end_ms = MAX(end_ms, ?) WHERE id=?",
                arrayOf<Any>(s.end, pid)
            )
        }
        return pid
    }

    private fun addUsage(db: SQLiteDatabase, pieceId: Long, uid: Int, rx: Long, tx: Long) {
        if (rx <= 0L && tx <= 0L) return
        val st = db.compileStatement("UPDATE piece_usage SET rx = rx + ?, tx = tx + ? WHERE piece_id = ? AND uid = ?")
        st.bindLong(1, rx)
        st.bindLong(2, tx)
        st.bindLong(3, pieceId)
        st.bindLong(4, uid.toLong())
        val n = st.executeUpdateDelete()
        st.close()
        if (n == 0) {
            val cv = ContentValues()
            cv.put("piece_id", pieceId)
            cv.put("uid", uid)
            cv.put("rx", rx)
            cv.put("tx", tx)
            db.insert("piece_usage", null, cv)
        }
    }

    private fun queryLong(db: SQLiteDatabase, sql: String, vararg args: String): Long {
        db.rawQuery(sql, if (args.isEmpty()) null else arrayOf(*args)).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return -1L
    }

    // ---------------------------------------------------------------- 清理旧数据

    private fun maybePrune(db: SQLiteDatabase, now: Long) {
        val today = dayKey(now)
        if (sp.getInt(K_PRUNE_DAY, 0) == today) return
        val cutoff = dayKey(now - KEEP_DAYS * 24L * 3600L * 1000L).toString()
        val a = arrayOf<Any>(cutoff)
        db.execSQL(
            "DELETE FROM piece_usage WHERE piece_id IN " +
                "(SELECT p.id FROM piece p JOIN segment s ON s.id = p.seg_id WHERE s.day < ?)", a
        )
        db.execSQL("DELETE FROM piece WHERE seg_id IN (SELECT id FROM segment WHERE day < ?)", a)
        db.execSQL("DELETE FROM segment WHERE day < ?", a)
        sp.edit().putInt(K_PRUNE_DAY, today).apply()
    }
}
