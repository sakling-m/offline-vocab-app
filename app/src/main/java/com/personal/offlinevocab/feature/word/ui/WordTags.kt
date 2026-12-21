package com.personal.offlinevocab.feature.word.ui

/**
 * A10 详情/生词本/笔记/错词页面语义测试标签。
 * 共享组件继续使用 A06 [com.personal.offlinevocab.ui.components.VocabTestTags]（WORD_CARD /
 * MEANING_LIST / PROGRESS_DOTS / SPEAKER_BUTTON / EMPTY_STATE 等）。
 */
object WordTags {
    // ---------- 公共 ----------
    const val NOTICE = "word_notice"

    // ---------- 单词详情页 ----------
    const val SCREEN = "word_detail_screen"
    const val LOADING = "word_detail_loading"
    const val BACK_BUTTON = "word_detail_back"
    const val MEANING_SECTION = "word_meaning_section"
    const val ENGLISH_DEFINITION = "word_english_definition"
    const val STATUS_SECTION = "word_status_section"
    const val STATUS_LABEL = "word_status_label"
    const val MASTERED_BY = "word_mastered_by"
    const val DOT_LEVEL = "word_dot_level"
    const val ACTIONS_BAR = "word_actions_bar"
    const val NOTEBOOK_TOGGLE = "word_notebook_toggle"
    const val MASTERED_ACTION = "word_mastered_action"
    const val RESUME_ACTION = "word_resume_action"
    const val FORMS_SECTION = "word_forms_section"
    const val LEMMAS_ROW = "word_lemmas_row"
    const val ROOTS_SECTION = "word_roots_section"
    const val RELATED_SECTION = "word_related_section"
    const val BOOKS_SECTION = "word_books_section"
    const val NOTES_SECTION = "word_notes_section"
    const val NOTES_EMPTY = "word_notes_empty"
    const val NOTE_INPUT = "word_note_input"
    const val NOTE_SAVE = "word_note_save"
    const val NOTE_CANCEL = "word_note_cancel"
    const val NOTE_ERROR = "word_note_error"

    fun note(id: Long): String = "word_note_$id"

    fun noteEdit(id: Long): String = "word_note_edit_$id"

    fun noteDelete(id: Long): String = "word_note_delete_$id"

    fun relatedWord(id: Long): String = "word_related_$id"

    fun bookLabel(code: String): String = "word_book_$code"

    // ---------- 生词本 / 错词页（Routes.NOTEBOOK） ----------
    const val NOTEBOOK_SCREEN = "notebook_screen"
    const val NOTEBOOK_TAB_NOTEBOOK = "notebook_tab_notebook"
    const val NOTEBOOK_TAB_WRONG = "notebook_tab_wrong"
    const val NOTEBOOK_OPEN_NOTES = "notebook_open_notes"
    const val NOTEBOOK_LOADING = "notebook_loading"
    const val NOTEBOOK_COUNT = "notebook_count"
    const val WRONG_COUNT = "wrong_count"

    fun notebookRow(wordId: Long): String = "notebook_row_$wordId"

    fun notebookRowRemove(wordId: Long): String = "notebook_row_remove_$wordId"

    fun notebookRowStatus(wordId: Long): String = "notebook_row_status_$wordId"

    fun wrongRow(wordId: Long): String = "wrong_row_$wordId"

    fun wrongRowToggle(wordId: Long): String = "wrong_row_toggle_$wordId"

    fun wrongRowWrongCount(wordId: Long): String = "wrong_row_wrong_count_$wordId"

    fun wrongRowLastWrong(wordId: Long): String = "wrong_row_last_wrong_$wordId"

    fun wrongRowStatus(wordId: Long): String = "wrong_row_status_$wordId"

    // ---------- 笔记列表页（Routes.NOTES） ----------
    const val NOTES_SCREEN = "notes_screen"
    const val NOTES_BACK = "notes_back"
    const val NOTES_LOADING = "notes_loading"

    fun noteRow(noteId: Long): String = "notes_row_$noteId"

    fun noteRowWord(noteId: Long): String = "notes_row_word_$noteId"

    fun noteRowEdit(noteId: Long): String = "notes_row_edit_$noteId"

    fun noteRowDelete(noteId: Long): String = "notes_row_delete_$noteId"
}
