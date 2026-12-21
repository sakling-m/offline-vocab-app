package com.personal.offlinevocab.feature.word.ui

import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.model.WrongWordItem

/** 单词详情页阶段。 */
enum class WordDetailMode {
    /** 正在观察详情。 */
    LOADING,

    /** 详情已加载（缺失的可选字段按空省略）。 */
    CONTENT,

    /** word 不存在（仓库发射 null）或已从词库移除。 */
    NOT_FOUND,

    /** 读取详情失败（可重试）。 */
    ERROR,
}

/** 列表页通用阶段（生词本 / 错词 / 笔记）。 */
enum class WordListScreenMode {
    LOADING,
    CONTENT,
    EMPTY,
    ERROR,
}

/** 详情页笔记行（已格式化时间）。 */
data class NoteRowUi(
    val note: Note,
    val updatedAtLabel: String,
    val edited: Boolean,
)

/** 单词详情页完整 UI 状态。 */
data class WordDetailUiState(
    val wordId: Long = 0L,
    val mode: WordDetailMode = WordDetailMode.LOADING,
    val detail: WordDetail? = null,
    val notes: List<NoteRowUi> = emptyList(),
    /** 与 detail.bookCodes 一一对应的词书展示名。 */
    val bookLabels: List<String> = emptyList(),
    val dotLevel: Int = 0,
    val ttsReady: Boolean = false,
    val autoPronounce: Boolean = true,
    val showEnglishDefinition: Boolean = false,
    val noteDraft: String = "",
    val editingNoteId: Long? = null,
    val noteError: String? = null,
    val notice: String? = null,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val word: Word? get() = detail?.word
    val studyState: StudyState? get() = detail?.studyState
    val inNotebook: Boolean get() = detail?.inNotebook == true
    val isMastered: Boolean get() = studyState?.isMastered == true
}

/** 生词本 / 错词页标签页（Routes.NOTEBOOK 合并两页：生词本列表 + 错词列表）。 */
enum class NotebookTab {
    NOTEBOOK,
    WRONG_WORDS,
}

/** 生词本列表行。 */
data class NotebookRowUi(
    val word: Word,
    val addedAt: Long,
    val addedAtLabel: String,
    val studyState: StudyState?,
    val dotLevel: Int,
    val statusLabel: String,
)

/** 错词列表行（最近 30 天 AGAIN 日志聚合，排序由 A04 仓库给出）。 */
data class WrongWordRowUi(
    val item: WrongWordItem,
    val dotLevel: Int,
    val statusLabel: String,
    val wrongCountLabel: String,
    val lastWrongLabel: String,
    val inNotebook: Boolean,
)

/** 生词本 / 错词页 UI 状态。 */
data class NotebookUiState(
    val tab: NotebookTab = NotebookTab.NOTEBOOK,
    val notebookMode: WordListScreenMode = WordListScreenMode.LOADING,
    val notebookRows: List<NotebookRowUi> = emptyList(),
    val wrongMode: WordListScreenMode = WordListScreenMode.LOADING,
    val wrongRows: List<WrongWordRowUi> = emptyList(),
    val notice: String? = null,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
)

/** 全部笔记列表行（observeAllNotes，按 updatedAt 降序由仓库给出）。 */
data class NoteListRowUi(
    val note: Note,
    val word: Word,
    val updatedAtLabel: String,
    val edited: Boolean,
)

/** 笔记列表页 UI 状态。 */
data class NotesUiState(
    val mode: WordListScreenMode = WordListScreenMode.LOADING,
    val rows: List<NoteListRowUi> = emptyList(),
    val editingNoteId: Long? = null,
    val draft: String = "",
    val error: String? = null,
    val notice: String? = null,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
)
