package com.personal.offlinevocab.feature.review.ui

/**
 * A09 复习页语义测试标签（共享组件继续使用 A06 [com.personal.offlinevocab.ui.components.VocabTestTags]）。
 */
object ReviewTags {
    const val SCREEN = "review_screen"
    const val EXIT_BUTTON = "review_exit_button"
    const val LOADING = "review_loading"
    const val PROGRESS_HEADER = "review_progress_header"
    const val PROGRESS_TEXT = "review_progress_text"
    const val NOTICE = "review_notice"
    const val REVEAL_ANSWER = "review_reveal_answer"
    const val MARK_MASTERED = "review_mark_mastered"
    const val MARK_MASTERED_DIALOG = "review_mark_mastered_dialog"
    const val MARK_MASTERED_CONFIRM = "review_mark_mastered_confirm"
    const val MARK_MASTERED_CANCEL = "review_mark_mastered_cancel"
    const val VERIFY_FEEDBACK = "review_verify_feedback"
    const val VERIFY_CONTINUE = "review_verify_continue"
    const val SUMMARY = "review_summary"
    const val SUMMARY_STATS = "review_summary_stats"
    const val SUMMARY_SKIPPED = "review_summary_skipped"
    const val SUMMARY_NEXT_HINT = "review_summary_next_hint"
    const val START_NEW_BATCH = "review_start_new_batch"
    const val FINISH_BUTTON = "review_finish_button"
    const val EXIT_DIALOG = "review_exit_dialog"
    const val EXIT_CONFIRM = "review_exit_confirm"
    const val EXIT_CANCEL = "review_exit_cancel"
    const val MASTERED_PANEL = "review_mastered_panel"

    fun summaryWord(wordId: Long): String = "review_summary_word_$wordId"

    fun masteredWord(wordId: Long): String = "review_mastered_word_$wordId"

    fun masteredLabel(wordId: Long): String = "review_mastered_label_$wordId"

    fun resumeMastered(wordId: Long): String = "review_resume_mastered_$wordId"
}
