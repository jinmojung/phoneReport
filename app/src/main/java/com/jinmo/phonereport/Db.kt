package com.jinmo.phonereport

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** 아직 못 올린 문자 한 건 */
data class SmsRow(
    val id: Long,
    val senderName: String,
    val number: String,
    val body: String,
    val receivedAt: Long
)

/**
 * 폰에 남기는 기록.
 *
 *  - sms      : 받은 문자. 올리기 전 임시 보관하고, 올린 뒤에도 중복 방지용으로 남긴다.
 *  - call_done: 이미 올린 녹음 파일의 MediaStore id. 같은 파일을 두 번 올리지 않기 위함.
 */
class Db private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "phonereport.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sms (
                id          INTEGER PRIMARY KEY AUTOINCREMENT,
                sender_name TEXT    NOT NULL,
                number      TEXT    NOT NULL,
                body        TEXT    NOT NULL,
                received_at INTEGER NOT NULL,
                synced      INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        // 같은 문자가 두 번 들어오는 것을 DB 차원에서 막는다
        db.execSQL("CREATE UNIQUE INDEX idx_sms_unique ON sms(number, received_at, body)")

        db.execSQL(
            """
            CREATE TABLE call_done (
                media_id    INTEGER PRIMARY KEY,
                file_name   TEXT    NOT NULL,
                uploaded_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ------------------------------------------------------------------ 문자

    /** 새 문자를 넣는다. 이미 있는 문자면 false. */
    fun insertSms(senderName: String, number: String, body: String, receivedAt: Long): Boolean {
        val values = ContentValues().apply {
            put("sender_name", senderName)
            put("number", number)
            put("body", body)
            put("received_at", receivedAt)
        }
        return writableDatabase
            .insertWithOnConflict("sms", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun pendingSms(limit: Int = 50): List<SmsRow> {
        val sql = """
            SELECT id, sender_name, number, body, received_at
            FROM sms WHERE synced = 0
            ORDER BY received_at ASC LIMIT $limit
        """.trimIndent()
        return readableDatabase.rawQuery(sql, null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(SmsRow(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
                }
            }
        }
    }

    fun markSmsSynced(ids: List<Long>) {
        if (ids.isEmpty()) return
        writableDatabase.execSQL("UPDATE sms SET synced = 1 WHERE id IN (${ids.joinToString(",")})")
    }

    fun countSms(synced: Boolean): Int = count("sms", "synced = ${if (synced) 1 else 0}")

    // ------------------------------------------------------------------ 통화

    fun isCallUploaded(mediaId: Long): Boolean =
        readableDatabase
            .rawQuery("SELECT 1 FROM call_done WHERE media_id = ?", arrayOf(mediaId.toString()))
            .use { it.moveToFirst() }

    fun markCallUploaded(mediaId: Long, fileName: String) {
        val values = ContentValues().apply {
            put("media_id", mediaId)
            put("file_name", fileName)
            put("uploaded_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "call_done", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun countCalls(): Int = count("call_done", null)

    // ------------------------------------------------------------------ 공통

    private fun count(table: String, where: String?): Int {
        val sql = "SELECT COUNT(*) FROM $table" + if (where != null) " WHERE $where" else ""
        return readableDatabase.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    companion object {
        @Volatile
        private var instance: Db? = null

        fun get(context: Context): Db =
            instance ?: synchronized(this) {
                instance ?: Db(context).also { instance = it }
            }
    }
}
