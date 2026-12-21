package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingDao {
    @Query("SELECT value FROM setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM setting ORDER BY `key` ASC")
    fun observeAll(): Flow<List<SettingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: SettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(entities: List<SettingEntity>)

    @Query("SELECT * FROM setting ORDER BY `key` ASC")
    suspend fun getAll(): List<SettingEntity>

    @Query("DELETE FROM setting WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM setting")
    suspend fun clear()
}
