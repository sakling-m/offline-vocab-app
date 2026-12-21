package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyStatDao {
    @Query("SELECT * FROM daily_stat WHERE day = :day")
    suspend fun getByDay(day: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stat WHERE day = :day")
    fun observeByDay(day: String): Flow<DailyStatEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stat: DailyStatEntity)

    @Query("SELECT * FROM daily_stat ORDER BY day ASC")
    suspend fun getAll(): List<DailyStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(stats: List<DailyStatEntity>)

    @Query("SELECT COUNT(*) FROM daily_stat")
    suspend fun count(): Int

    @Query("DELETE FROM daily_stat")
    suspend fun clear()
}
