package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReviewLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ReviewLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<ReviewLogEntity>)

    @Query("SELECT * FROM review_log ORDER BY id ASC")
    suspend fun getAll(): List<ReviewLogEntity>

    @Query("SELECT COUNT(*) FROM review_log")
    suspend fun count(): Int

    @Query("DELETE FROM review_log")
    suspend fun clear()

    /** 错词聚合：最近 30 天内 rating=1（AGAIN），按错误次数降序、最近错误时间降序。 */
    @Query(
        "SELECT word_id AS wordId, COUNT(*) AS wrongCount, MAX(reviewed_at) AS lastWrongAt " +
            "FROM review_log WHERE rating = 1 AND reviewed_at >= :cutoff " +
            "GROUP BY word_id ORDER BY wrongCount DESC, lastWrongAt DESC"
    )
    fun observeWrongCounts(cutoff: Long): Flow<List<WrongCountRow>>

    @Query(
        "SELECT word_id AS wordId, COUNT(*) AS wrongCount, MAX(reviewed_at) AS lastWrongAt " +
            "FROM review_log WHERE rating = 1 AND reviewed_at >= :cutoff " +
            "GROUP BY word_id ORDER BY wrongCount DESC, lastWrongAt DESC"
    )
    suspend fun getWrongCounts(cutoff: Long): List<WrongCountRow>
}
