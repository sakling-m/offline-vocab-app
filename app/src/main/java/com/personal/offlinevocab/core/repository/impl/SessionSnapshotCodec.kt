package com.personal.offlinevocab.core.repository.impl

import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionResult
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SessionWordSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** SessionSnapshot 与 JSON 文本互转（存 meta 表 `session_snapshot`）。version 不匹配或损坏返回 null。 */
internal object SessionSnapshotCodec {

    fun encode(s: SessionSnapshot): String {
        val root = JSONObject()
        root.put("version", s.version)
        root.put("sessionType", s.sessionType.dbValue)
        root.put("bookId", s.bookId ?: JSONObject.NULL)
        root.put("groupIndex", s.groupIndex)
        root.put("pending", JSONArray().also { arr -> s.pending.forEach { arr.put(encodeWord(it)) } })
        root.put("current", s.current?.let { encodeWord(it) } ?: JSONObject.NULL)
        root.put("completed", JSONArray().also { arr -> s.completed.forEach { arr.put(encodeResult(it)) } })
        root.put("totalErrors", s.totalErrors)
        root.put("cursorPosition", s.cursorPosition ?: JSONObject.NULL)
        root.put("savedAt", s.savedAt)
        return root.toString()
    }

    private fun encodeWord(w: SessionWordSnapshot): JSONObject = JSONObject().apply {
        put("wordId", w.wordId)
        put("spelling", w.spelling)
        put("gate", w.gate.dbValue)
        put("streak", w.streak)
        put("errors", w.errors)
        put("finished", w.finished)
        put("mastered", w.mastered)
        put("failed", w.failed)
        put("attempts", w.attempts)
    }

    private fun encodeResult(r: SessionResult): JSONObject = JSONObject().apply {
        put("wordId", r.wordId)
        put("rating", r.rating.value)
        put("errors", r.errors)
        put("finished", r.finished)
        put("mastered", r.mastered)
        put("attempts", r.attempts)
    }

    private fun decodeWord(o: JSONObject): SessionWordSnapshot? {
        val gate = Gate.fromDbValue(o.optString("gate")) ?: return null
        return SessionWordSnapshot(
            wordId = o.optLong("wordId"),
            spelling = o.optString("spelling"),
            gate = gate,
            streak = o.optInt("streak"),
            errors = o.optInt("errors"),
            finished = o.optBoolean("finished"),
            mastered = o.optBoolean("mastered"),
            failed = o.optBoolean("failed"),
            attempts = o.optInt("attempts"),
        )
    }

    private fun decodeResult(o: JSONObject): SessionResult? {
        val rating = Rating.fromValue(o.optInt("rating")) ?: return null
        return SessionResult(
            wordId = o.optLong("wordId"),
            rating = rating,
            errors = o.optInt("errors"),
            finished = o.optBoolean("finished"),
            mastered = o.optBoolean("mastered"),
            attempts = o.optInt("attempts"),
        )
    }

    fun decode(raw: String): SessionSnapshot? {
        return try {
            val root = JSONObject(raw)
            val version = root.optInt("version", -1)
            if (version != SessionSnapshot.CURRENT_VERSION) return null
            val sessionType = SessionType.fromDbValue(root.optString("sessionType")) ?: return null
            val pendingArr = root.optJSONArray("pending") ?: JSONArray()
            val pending = ArrayList<SessionWordSnapshot>(pendingArr.length())
            for (i in 0 until pendingArr.length()) {
                val obj = pendingArr.optJSONObject(i) ?: continue
                pending.add(decodeWord(obj) ?: return null)
            }
            val currentObj = root.optJSONObject("current")
            val current = currentObj?.let { decodeWord(it) ?: return null }
            val completedArr = root.optJSONArray("completed") ?: JSONArray()
            val completed = ArrayList<SessionResult>(completedArr.length())
            for (i in 0 until completedArr.length()) {
                val obj = completedArr.optJSONObject(i) ?: continue
                completed.add(decodeResult(obj) ?: return null)
            }
            SessionSnapshot(
                version = version,
                sessionType = sessionType,
                bookId = if (root.isNull("bookId")) null else root.optLong("bookId"),
                groupIndex = root.optInt("groupIndex"),
                pending = pending,
                current = current,
                completed = completed,
                totalErrors = root.optInt("totalErrors"),
                cursorPosition = if (root.isNull("cursorPosition")) null else root.optLong("cursorPosition").toInt(),
                savedAt = root.optLong("savedAt"),
            )
        } catch (_: Exception) {
            null
        }
    }
}
