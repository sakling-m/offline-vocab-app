package com.personal.offlinevocab.feature.learn.ui

/**
 * A08 学习页语义测试标签（共享组件继续使用 A06 [com.personal.offlinevocab.ui.components.VocabTestTags]）。
 */
object LearnTags {
    const val SCREEN = "learn_screen"
    const val EXIT_BUTTON = "learn_exit_button"
    const val GROUP_INFO = "learn_group_info"
    const val LISTEN_PROMPT = "learn_listen_prompt"
    const val OPTION_LIST = "learn_option_list"
    const val OPTIONS_PROMPT = "learn_options_prompt"
    const val FEEDBACK = "learn_feedback"
    const val FEEDBACK_MESSAGE = "learn_feedback_message"
    const val CONTINUE_BUTTON = "learn_continue_button"
    const val COMMITTING = "learn_committing"
    const val SUMMARY = "learn_summary"
    const val SUMMARY_STATS = "learn_summary_stats"
    const val SUMMARY_NEXT_HINT = "learn_summary_next_hint"
    const val NEXT_GROUP_BUTTON = "learn_next_group_button"
    const val FINISH_BUTTON = "learn_finish_button"
    const val EXIT_DIALOG = "learn_exit_dialog"
    const val EXIT_CONFIRM = "learn_exit_confirm"
    const val EXIT_CANCEL = "learn_exit_cancel"

    fun option(optionId: String): String = "learn_option_$optionId"

    fun summaryWord(wordId: Long): String = "learn_summary_word_$wordId"
}
