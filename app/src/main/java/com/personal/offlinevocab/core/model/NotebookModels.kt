package com.personal.offlinevocab.core.model

/** 单词笔记（note 表行）。 */
data class Note(
    val id: Long,
    val wordId: Long,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** 全部笔记列表行（A10 笔记列表）。 */
data class NoteWithWord(
    val note: Note,
    val word: Word,
)

/** 生词本条目（notebook_item 与 word 聚合）。 */
data class NotebookEntry(
    val word: Word,
    val addedAt: Long,
    val studyState: StudyState? = null,
)

/**
 * 错词条目（A10 错词列表，蓝图 F7）。
 * 统计窗口：最近 30 天内 review_log.rating=AGAIN(1) 的记录（含验证卡答错）。
 * wrongCount：窗口内 AGAIN 次数；lastWrongAt：窗口内最近一次 AGAIN 时间（epoch 毫秒）。
 * 排序：wrongCount 降序、lastWrongAt 降序。
 */
data class WrongWordItem(
    val word: Word,
    val wrongCount: Int,
    val lastWrongAt: Long,
    val studyState: StudyState? = null,
)
