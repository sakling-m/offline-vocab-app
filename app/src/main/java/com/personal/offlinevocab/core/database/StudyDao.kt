package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyDao {
    @Query("SELECT * FROM study_state WHERE word_id = :wordId")
    suspend fun getState(wordId: Long): StudyStateEntity?

    @Query("SELECT * FROM study_state WHERE word_id = :wordId")
    fun observeState(wordId: Long): Flow<StudyStateEntity?>

    @Query("SELECT * FROM study_state")
    fun observeAllStates(): Flow<List<StudyStateEntity>>

    @Query("SELECT * FROM study_state")
    suspend fun getAllStates(): List<StudyStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertState(state: StudyStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStates(states: List<StudyStateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStates(states: List<StudyStateEntity>)

    @Query("DELETE FROM study_state WHERE word_id = :wordId")
    suspend fun deleteState(wordId: Long)

    @Query("DELETE FROM study_state WHERE word_id IN (:wordIds)")
    suspend fun deleteStates(wordIds: List<Long>)

    @Query("DELETE FROM study_state WHERE word_id IN (SELECT word_id FROM book_word WHERE book_id = :bookId)")
    suspend fun deleteStatesInBook(bookId: Long)

    /**
     * 「重置本书学习进度」：只删除仅属于该词书的单词（不同时属于其它词书）的 study_state；
     * 同时属于其它词书的共有词保留学习状态（蓝图 F6）。
     */
    @Query(
        "DELETE FROM study_state WHERE word_id IN (" +
            "SELECT bw.word_id FROM book_word bw WHERE bw.book_id = :bookId " +
            "AND NOT EXISTS (SELECT 1 FROM book_word other WHERE other.word_id = bw.word_id AND other.book_id != :bookId))"
    )
    suspend fun deleteExclusiveStatesInBook(bookId: Long)

    @Query("DELETE FROM study_state")
    suspend fun clearStates()

    @Query("SELECT COUNT(*) FROM study_state")
    suspend fun countStates(): Int

    @Query("SELECT COUNT(*) FROM study_state WHERE status = 'MASTERED'")
    suspend fun countMastered(): Int

    @Query("SELECT COUNT(*) FROM study_state WHERE status = 'MASTERED' AND word_id IN (SELECT word_id FROM book_word WHERE book_id = :bookId)")
    suspend fun countMasteredInBook(bookId: Long): Int

    @Query("SELECT COUNT(*) FROM study_state WHERE word_id IN (SELECT word_id FROM book_word WHERE book_id = :bookId)")
    suspend fun countLearnedInBook(bookId: Long): Int

    /**
     * 今天到期：未掌握（status != 'MASTERED'，含学习课结算后的 LEARNING/RELEARNING 与 REVIEW）
     * 且 due_at < endOfToday（= 次日本地零点）；排除 MASTERED；按 due_at、word_id 升序。
     */
    @Query(
        "SELECT s.*, w.* FROM study_state s INNER JOIN word w ON w.id = s.word_id " +
            "WHERE s.status != 'MASTERED' AND s.due_at < :endOfToday " +
            "ORDER BY s.due_at ASC, s.word_id ASC LIMIT :limit"
    )
    suspend fun getDueWordRows(endOfToday: Long, limit: Int): List<DueWordRow>

    @Query(
        "SELECT COUNT(*) FROM study_state WHERE status != 'MASTERED' AND due_at < :endOfToday"
    )
    suspend fun countDue(endOfToday: Long): Int

    /**
     * 下一批新词：position > cursor、无 study_state、可选单元范围内，按 position 升序。
     * rangeStart/rangeEnd 为 null 表示不限范围。
     */
    @Query(
        "SELECT w.* FROM book_word bw INNER JOIN word w ON w.id = bw.word_id " +
            "LEFT JOIN study_state s ON s.word_id = bw.word_id " +
            "WHERE bw.book_id = :bookId AND bw.position > :cursor AND s.word_id IS NULL " +
            "AND (:rangeStart IS NULL OR (bw.position >= :rangeStart AND bw.position <= :rangeEnd)) " +
            "ORDER BY bw.position ASC LIMIT :limit"
    )
    suspend fun getNextNewWords(
        bookId: Long,
        cursor: Int,
        rangeStart: Int?,
        rangeEnd: Int?,
        limit: Int,
    ): List<WordEntity>

    @Query(
        "SELECT COUNT(*) FROM book_word bw LEFT JOIN study_state s ON s.word_id = bw.word_id " +
            "WHERE bw.book_id = :bookId AND bw.position > :cursor AND s.word_id IS NULL " +
            "AND (:rangeStart IS NULL OR (bw.position >= :rangeStart AND bw.position <= :rangeEnd))"
    )
    suspend fun countNextNewWords(bookId: Long, cursor: Int, rangeStart: Int?, rangeEnd: Int?): Int
}
