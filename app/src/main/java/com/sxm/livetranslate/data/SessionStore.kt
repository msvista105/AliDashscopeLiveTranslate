package com.sxm.livetranslate.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SessionStore(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "live_translate.db"
        private const val DB_VERSION = 2
        private const val SRT_AI_NOTICE = "本字幕由人工智能翻译生成，仅供参考"
    }

    class SessionRow(
        val id: Long,
        val startTime: Long,
        val endTime: Long?,
        val sourceLang: String?,
        val targetLang: String,
        val micFile: String?,
        val translatedFile: String?,
    )

    class SegmentRow(
        val id: Long,
        val sessionId: Long,
        val startMs: Long,
        val speakerId: String?,
        val sourceText: String,
        val translationText: String,
        val endMs: Long?,
        val audioStartMs: Long?,
        val audioEndMs: Long?,
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions(
            _id INTEGER PRIMARY KEY AUTOINCREMENT,
            start_time INTEGER NOT NULL,
            end_time INTEGER,
            source_lang TEXT,
            target_lang TEXT NOT NULL,
            mic_file TEXT,
            translated_file TEXT
        )"""
        )
        db.execSQL(
            """CREATE TABLE segments(
            _id INTEGER PRIMARY KEY AUTOINCREMENT,
            session_id INTEGER NOT NULL,
            start_ms INTEGER NOT NULL,
            speaker_id TEXT,
            source_text TEXT NOT NULL DEFAULT '',
            translation_text TEXT NOT NULL DEFAULT '',
            end_ms INTEGER,
            audio_start_ms INTEGER,
            audio_end_ms INTEGER,
            FOREIGN KEY(session_id) REFERENCES sessions(_id) ON DELETE CASCADE
        )"""
        )
        db.execSQL("CREATE INDEX idx_segments_session ON segments(session_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 -> v2：补时间轴列，保留已有会话数据
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE segments ADD COLUMN end_ms INTEGER")
            db.execSQL("ALTER TABLE segments ADD COLUMN audio_start_ms INTEGER")
            db.execSQL("ALTER TABLE segments ADD COLUMN audio_end_ms INTEGER")
        }
    }

    fun insertSession(startTime: Long, targetLang: String, micFile: String?, translatedFile: String?): Long =
        writableDatabase.use { db ->
            db.insert(
                "sessions", null, ContentValues().apply {
                    put("start_time", startTime)
                    put("target_lang", targetLang)
                    put("mic_file", micFile)
                    put("translated_file", translatedFile)
                }
            )
        }

    fun finishSession(id: Long, endTime: Long, sourceLang: String?) {
        writableDatabase.use { db ->
            db.execSQL(
                "UPDATE sessions SET end_time=?, source_lang=COALESCE(?, source_lang) WHERE _id=?",
                arrayOf<Any?>(endTime, sourceLang, id)
            )
        }
    }

    /** 双语对话中途换方向：同一会话只保留最后一次译文语言。 */
    fun updateSessionTargetLang(id: Long, targetLang: String) {
        writableDatabase.use { db ->
            db.execSQL("UPDATE sessions SET target_lang=? WHERE _id=?", arrayOf<Any?>(targetLang, id))
        }
    }

    fun insertSegment(sessionId: Long, startMs: Long, speakerId: String?): Long =        writableDatabase.use { db ->
            db.insert(
                "segments", null, ContentValues().apply {
                    put("session_id", sessionId)
                    put("start_ms", startMs)
                    put("speaker_id", speakerId)
                }
            )
        }

    fun updateSegmentText(id: Long, source: String?, translation: String?) {
        writableDatabase.use { db ->
            db.execSQL(
                """UPDATE segments SET
                source_text=COALESCE(?, source_text),
                translation_text=COALESCE(?, translation_text)
                WHERE _id=?""",
                // 服务端 delta 拼接后常带尾随空格，不清洗会一路带进 SRT 导出
                arrayOf<Any?>(source?.trim(), translation?.trim(), id)
            )
        }
    }

    fun updateSegmentTiming(id: Long, endMs: Long?, audioStartMs: Long?, audioEndMs: Long?) {
        writableDatabase.use { db ->
            db.execSQL(
                """UPDATE segments SET
                end_ms=COALESCE(?, end_ms),
                audio_start_ms=COALESCE(?, audio_start_ms),
                audio_end_ms=COALESCE(?, audio_end_ms)
                WHERE _id=?""",
                arrayOf<Any?>(endMs, audioStartMs, audioEndMs, id)
            )
        }
    }

    fun listSessions(): List<SessionRow> {
        val out = ArrayList<SessionRow>()
        readableDatabase.use { db ->
            db.rawQuery("SELECT * FROM sessions ORDER BY start_time DESC", null).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        SessionRow(
                            c.getLong(0), c.getLong(1),
                            if (c.isNull(2)) null else c.getLong(2),
                            if (c.isNull(3)) null else c.getString(3),
                            c.getString(4),
                            if (c.isNull(5)) null else c.getString(5),
                            if (c.isNull(6)) null else c.getString(6),
                        )
                    )
                }
            }
        }
        return out
    }

    fun getSession(id: Long): SessionRow? {
        readableDatabase.use { db ->
            db.rawQuery("SELECT * FROM sessions WHERE _id=?", arrayOf(id.toString())).use { c ->
                if (c.moveToFirst()) {
                    return SessionRow(
                        c.getLong(0), c.getLong(1),
                        if (c.isNull(2)) null else c.getLong(2),
                        if (c.isNull(3)) null else c.getString(3),
                        c.getString(4),
                        if (c.isNull(5)) null else c.getString(5),
                        if (c.isNull(6)) null else c.getString(6),
                    )
                }
            }
        }
        return null
    }

    fun listSegments(sessionId: Long): List<SegmentRow> {
        val out = ArrayList<SegmentRow>()
        readableDatabase.use { db ->
            db.rawQuery(
                """SELECT _id, session_id, start_ms, speaker_id, source_text, translation_text,
                end_ms, audio_start_ms, audio_end_ms
                FROM segments WHERE session_id=? ORDER BY start_ms""",
                arrayOf(sessionId.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        SegmentRow(
                            c.getLong(0), c.getLong(1), c.getLong(2),
                            if (c.isNull(3)) null else c.getString(3),
                            c.getString(4), c.getString(5),
                            if (c.isNull(6)) null else c.getLong(6),
                            if (c.isNull(7)) null else c.getLong(7),
                            if (c.isNull(8)) null else c.getLong(8),
                        )
                    )
                }
            }
        }
        return out
    }

    fun deleteSession(id: Long) {
        getSession(id)?.let { row ->
            row.micFile?.let { File(it).delete() }
            row.translatedFile?.let { File(it).delete() }
        }
        writableDatabase.use { db ->
            db.execSQL("DELETE FROM segments WHERE session_id=?", arrayOf(id.toString()))
            db.execSQL("DELETE FROM sessions WHERE _id=?", arrayOf(id.toString()))
        }
    }

    /** 导出会话字幕为 SRT 格式（时间戳为会话内相对时间）。 */
    fun exportSrt(sessionId: Long): String {
        val sb = StringBuilder()
        val segments = listSegments(sessionId).filter { it.translationText.isNotBlank() }
        if (segments.isEmpty()) {
            // 导出文件须含显式 AI 生成标识（《人工智能生成合成内容标识办法》），无字幕时单独成 cue。
            sb.append("1\n00:00:00,000 --> 00:00:02,000\n")
            sb.append(SRT_AI_NOTICE).append("\n\n")
            return sb.toString()
        }
        for ((i, seg) in segments.withIndex()) {
            val naturalEnd = seg.endMs?.takeIf { it > seg.startMs }
                ?: (seg.startMs + estimateDurationMs(seg))
            // 说话人重叠时避免后一条压在前一条上
            val nextStart = segments.getOrNull(i + 1)?.startMs
            val end = if (nextStart != null && nextStart > seg.startMs) {
                minOf(naturalEnd, nextStart - 1).coerceAtLeast(seg.startMs + 200)
            } else {
                naturalEnd
            }
            sb.append(i + 1).append('\n')
            sb.append(formatSrtTime(seg.startMs)).append(" --> ")
            sb.append(formatSrtTime(end)).append('\n')
            // 标识并入首条字幕 cue，避免独立标识 cue 与开头 2 秒内的真实字幕重叠而被播放器吞掉。
            if (i == 0) sb.append(SRT_AI_NOTICE).append('\n')
            if (seg.sourceText.isNotBlank()) {
                sb.append(seg.sourceText).append('\n')
            }
            sb.append(seg.translationText).append('\n').append('\n')
        }
        return sb.toString()
    }

    private fun estimateDurationMs(seg: SegmentRow): Long {
        val chars = maxOf(seg.sourceText.length, seg.translationText.length)
        return maxOf(1200L, chars * 120L)
    }

    private fun formatSrtTime(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        val millis = ms % 1000
        return "%02d:%02d:%02d,%03d".format(h, m, s, millis)
    }
}
