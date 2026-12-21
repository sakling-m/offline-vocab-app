package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NotebookDao {
    @Query("SELECT * FROM notebook_item ORDER BY added_at DESC, word_id DESC")
    fun observeItems(): Flow<List<NotebookItemEntity>>

    @Query("SELECT * FROM notebook_item WHERE word_id = :wordId")
    suspend fun getItem(wordId: Long): NotebookItemEntity?

    @Query("SELECT * FROM notebook_item WHERE word_id = :wordId")
    fun observeItem(wordId: Long): Flow<NotebookItemEntity?>

    @Query("SELECT COUNT(*) FROM notebook_item")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notebook_item")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: NotebookItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<NotebookItemEntity>)

    @Query("DELETE FROM notebook_item WHERE word_id = :wordId")
    suspend fun delete(wordId: Long): Int

    @Query("SELECT * FROM notebook_item ORDER BY added_at ASC")
    suspend fun getAll(): List<NotebookItemEntity>

    @Query("DELETE FROM notebook_item")
    suspend fun clear()
}
