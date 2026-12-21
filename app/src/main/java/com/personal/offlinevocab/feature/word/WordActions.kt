package com.personal.offlinevocab.feature.word

import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.StudyRepository

/** 笔记写入校验错误文案（空内容）。 */
const val NOTE_BLANK_ERROR: String = "笔记内容不能为空"

/**
 * 笔记新增/更新结果（[WordActions] 公开返回类型）：
 * - [Saved]：成功落库（新增返回新 note id，更新返回原 note id）；
 * - [BlankContent]：内容去空白后为空，未调用仓库、未写库；
 * - [NotFound]：更新目标笔记不存在（仓库返回 false）。
 */
sealed interface NoteActionResult {
    data class Saved(val noteId: Long) : NoteActionResult
    data object BlankContent : NoteActionResult
    data object NotFound : NoteActionResult
}

/** 纯函数：校验笔记内容；空白返回错误文案，合法返回 null。 */
fun validateNoteContent(raw: String): String? =
    if (raw.trim().isEmpty()) NOTE_BLANK_ERROR else null

/**
 * A10 共享单词动作（公开，供详情页、生词本/笔记/错词页以及 A11 查词、A13 词表复用）。
 *
 * 仅依赖 [NotebookRepository] / [StudyRepository] 接口：不接触 DAO / Room Entity、不拼 SQL、
 * 不绕过 Scheduler；生词本增删由 A04 仓库自动同步生词本虚拟词书（`book_word` / `book.total`）。
 *
 * 行为口径：
 * - [addNote] / [updateNote] 先做空内容校验（[validateNoteContent]），空白直接返回
 *   [NoteActionResult.BlankContent]，不会触发仓库的 `IllegalArgumentException`；
 * - [toggleNotebook] 返回切换后是否在生词本中（true=已加入，false=已移出或单词不存在）；
 * - [markMastered] 任何时刻可用（已 MASTERED 幂等）；[resumeLearning] 仅对 MASTERED 生效，否则返回 null。
 */
class WordActions(
    private val notebookRepository: NotebookRepository,
    private val studyRepository: StudyRepository,
) {
    suspend fun isInNotebook(wordId: Long): Boolean = notebookRepository.isInNotebook(wordId)

    /** 加入生词本；返回 true 表示本次新增（已存在 / 单词不存在返回 false）。 */
    suspend fun addToNotebook(wordId: Long): Boolean = notebookRepository.addToNotebook(wordId)

    /** 移出生词本；返回 true 表示本次确实移除。 */
    suspend fun removeFromNotebook(wordId: Long): Boolean = notebookRepository.removeFromNotebook(wordId)

    /** 切换生词本状态；返回切换后是否在生词本中。 */
    suspend fun toggleNotebook(wordId: Long): Boolean = notebookRepository.toggleNotebook(wordId)

    /** 新增笔记；内容去空白后写入（仓库负责 trim 与时间戳）。 */
    suspend fun addNote(wordId: Long, content: String): NoteActionResult {
        if (validateNoteContent(content) != null) return NoteActionResult.BlankContent
        val id = notebookRepository.addNote(wordId, content)
        return NoteActionResult.Saved(id)
    }

    /** 更新笔记内容；空内容返回 [NoteActionResult.BlankContent]，笔记不存在返回 [NoteActionResult.NotFound]。 */
    suspend fun updateNote(noteId: Long, content: String): NoteActionResult {
        if (validateNoteContent(content) != null) return NoteActionResult.BlankContent
        return if (notebookRepository.updateNote(noteId, content)) {
            NoteActionResult.Saved(noteId)
        } else {
            NoteActionResult.NotFound
        }
    }

    /** 删除笔记；返回 true 表示确实删除。 */
    suspend fun deleteNote(noteId: Long): Boolean = notebookRepository.deleteNote(noteId)

    /** 标熟（MANUAL；无学习记录时新建 MASTERED 行；已 MASTERED 幂等）。 */
    suspend fun markMastered(wordId: Long): StudyState = studyRepository.markMastered(wordId)

    /** 恢复学习（仅 MASTERED 生效：REVIEW / dueAt=now / 清空 mastered 字段；否则返回 null）。 */
    suspend fun resumeLearning(wordId: Long): StudyState? = studyRepository.resumeLearning(wordId)
}
