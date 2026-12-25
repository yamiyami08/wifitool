package com.yamiyami.wifitool.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 本地数据库。
 * baseline    : 上一次读到的各软件 WiFi 累计流量（用来算增量）
 * segment     : 一段 WiFi 连接（同一次连接跨 0 点会按天拆成两条）
 * piece       : 一段连接在某个“整点小时”内的部分（用于按小时显示，如 1-2、2-3、3-3.5）
 * piece_usage : 每个小时片段内，各软件(uid)的上传/下载字节数
 */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "wifitool.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE baseline (uid INTEGER PRIMARY KEY, rx INTEGER NOT NULL, tx INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE segment (id INTEGER PRIMARY KEY AUTOINCREMENT, conn_id INTEGER NOT NULL, " +
                "day INTEGER NOT NULL, start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX idx_segment_day ON segment(day)")
        db.execSQL("CREATE UNIQUE INDEX idx_segment_conn_day ON segment(conn_id, day)")
        db.execSQL(
            "CREATE TABLE piece (id INTEGER PRIMARY KEY AUTOINCREMENT, seg_id INTEGER NOT NULL, " +
                "hour_start INTEGER NOT NULL, start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX idx_piece_seg_hour ON piece(seg_id, hour_start)")
        db.execSQL(
            "CREATE TABLE piece_usage (piece_id INTEGER NOT NULL, uid INTEGER NOT NULL, " +
                "rx INTEGER NOT NULL, tx INTEGER NOT NULL, PRIMARY KEY (piece_id, uid))"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    companion object {
        @Volatile
        private var inst: Db? = null

        fun get(ctx: Context): Db =
            inst ?: synchronized(this) {
                inst ?: Db(ctx.applicationContext).also { inst = it }
            }
    }
}
