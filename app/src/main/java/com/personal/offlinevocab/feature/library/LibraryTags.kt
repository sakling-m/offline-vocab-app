package com.personal.offlinevocab.feature.library

/**
 * A07 词书/计划/导入页面的语义测试标签（仅测试与自动化使用，生产环境无副作用）。
 * 共享组件仍使用 A06 的 `VocabTestTags`。
 */
object LibraryTags {
    // 通用
    const val BACK_BUTTON = "library_back_button"
    const val MESSAGE = "library_message"
    const val DIALOG = "library_dialog"
    const val DIALOG_CONFIRM = "library_dialog_confirm"
    const val DIALOG_CANCEL = "library_dialog_cancel"

    // 选书页
    const val BOOKS_SCREEN = "library_books_screen"
    const val BOOKS_IMPORT_BUTTON = "library_books_import_button"
    const val BOOKS_IMPORT_EMPTY_BUTTON = "library_books_import_empty_button"
    const val BOOKS_EMPTY = "library_books_empty"
    const val BOOKS_CURRENT_CARD = "library_books_current_card"

    fun bookCard(bookId: Long): String = "library_book_card_$bookId"
    fun bookSetActive(bookId: Long): String = "library_book_set_active_$bookId"
    fun bookOpenPlan(bookId: Long): String = "library_book_open_plan_$bookId"
    fun bookStartLearn(bookId: Long): String = "library_book_start_learn_$bookId"
    fun bookProgress(bookId: Long): String = "library_book_progress_$bookId"

    // 词书计划页
    const val PLAN_SCREEN = "library_plan_screen"
    const val PLAN_PROGRESS_BAR = "library_plan_progress_bar"
    const val PLAN_START_LEARN = "library_plan_start_learn"
    const val PLAN_SET_ACTIVE = "library_plan_set_active"
    const val PLAN_RANGE_START = "library_plan_range_start"
    const val PLAN_RANGE_END = "library_plan_range_end"
    const val PLAN_APPLY_RANGE = "library_plan_apply_range"
    const val PLAN_CLEAR_RANGE = "library_plan_clear_range"
    const val PLAN_RANGE_ERROR = "library_plan_range_error"
    const val PLAN_RESET_PROGRESS = "library_plan_reset_progress"
    const val PLAN_DELETE_BOOK = "library_plan_delete_book"
    const val PLAN_NOT_FOUND = "library_plan_not_found"

    // 导入页
    const val IMPORT_SCREEN = "library_import_screen"
    const val IMPORT_FORMAT_HELP = "library_import_format_help"
    const val IMPORT_PICK_FILE = "library_import_pick_file"
    const val IMPORT_FILE_INFO = "library_import_file_info"
    const val IMPORT_PASTE_FIELD = "library_import_paste_field"
    const val IMPORT_NAME_FIELD = "library_import_name_field"
    const val IMPORT_BBDC_TOGGLE = "library_import_bbdc_toggle"
    const val IMPORT_PREVIEW_CARD = "library_import_preview_card"
    const val IMPORT_VALIDATION_ERROR = "library_import_validation_error"
    const val IMPORT_CONFIRM = "library_import_confirm"
    const val IMPORT_OVERWRITE = "library_import_overwrite"
    const val IMPORT_RESULT_CARD = "library_import_result_card"
    const val IMPORT_VIEW_PLAN = "library_import_view_plan"
    const val IMPORT_CONTINUE = "library_import_continue"

    fun importSource(sourceName: String): String = "library_import_source_$sourceName"
}
