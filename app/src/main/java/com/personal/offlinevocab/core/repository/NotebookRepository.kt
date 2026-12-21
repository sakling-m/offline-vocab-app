package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.NoteWithWord
import com.personal.offlinevocab.core.model.NotebookEntry
import com.personal.offlinevocab.core.model.WrongWordItem
import kotlinx.coroutines.flow.Flow

/**
 * 生词本、笔记、错词仓库（A04 实现；A10/A11/A13 消费）。
 * 生词本增删必须同步生词本虚拟词书的 book_word 与 book.total（见 v2.2 §6 ④）。
 */
interface NotebookRepository {
    /** 生词本列表，按 addedAt 倒序（最近加入在前）。 */
    fun observeNotebook(): Flow<List<NotebookEntry>>

    fun observeNotebookCount(): Flow<Int>

    fun observeIsInNotebook(wordId: Long): Flow<Boolean>

    suspend fun isInNotebook(wordId: Long): Boolean

    /** 加入生词本；word 不存在时返回 false 且不写入；已存在时幂等返回 false。返回 true 表示本次新增。 */
    suspend fun addToNotebook(wordId: Long): Boolean

    /** 移出生词本；返回 true 表示本次确实移除。 */
    suspend fun removeFromNotebook(wordId: Long): Boolean

    /** 切换生词本状态；返回切换后是否在生词本中。 */
    suspend fun toggleNotebook(wordId: Long): Boolean

    /** 某词的笔记列表，按 createdAt 降序（最新在前）。 */
    fun observeNotes(wordId: Long): Flow<List<Note>>

    /** 全部笔记列表，按 updatedAt 降序（A10 笔记列表）。 */
    fun observeAllNotes(): Flow<List<NoteWithWord>>

    /** 新增笔记（内容 trim；空内容抛 IllegalArgumentException）；返回新 note id。 */
    suspend fun addNote(wordId: Long, content: String): Long

    /** 更新笔记内容与 updatedAt；noteId 不存在返回 false。 */
    suspend fun updateNote(noteId: Long, content: String): Boolean

    suspend fun deleteNote(noteId: Long): Boolean

    /**
     * 错词列表（蓝图 F7）：最近 30 天内 review_log 中 rating=AGAIN(1) 的单词
     * （LEARN/REVIEW/REVIEW_VERIFY 均计入），按 wrongCount 降序、lastWrongAt 降序。
     */
    fun observeWrongWords(): Flow<List<WrongWordItem>>
}
