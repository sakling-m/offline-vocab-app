package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM note WHERE word_id = :wordId ORDER BY created_at DESC, id DESC")
    fun observeNotes(wordId: Long): Flow<List<NoteEntity>>

    @Query("SELECT * FROM note ORDER BY updated_at DESC, id DESC")
    fun observeAllNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM note WHERE word_id = :wordId ORDER BY created_at DESC, id DESC")
    suspend fun getNotes(wordId: Long): List<NoteEntity>

    @Query("SELECT * FROM note WHERE id = :noteId")
    suspend fun getById(noteId: Long): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: NoteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notes: List<NoteEntity>)

    @Query("UPDATE note SET content = :content, updated_at = :updatedAt WHERE id = :noteId")
    suspend fun updateContent(noteId: Long, content: String, updatedAt: Long): Int

    @Query("DELETE FROM note WHERE id = :noteId")
    suspend fun delete(noteId: Long): Int

    @Query("SELECT * FROM note ORDER BY id ASC")
    suspend fun getAll(): List<NoteEntity>

    @Query("SELECT COUNT(*) FROM note")
    suspend fun count(): Int

    @Query("DELETE FROM note")
    suspend fun clear()
}
