package com.personal.offlinevocab.feature.home.ui

/**
 * A14a 首页仪表盘语义测试标签（沿用既有 testTag 风格：snake_case 前缀 + 实体 id 后缀）。
 * 共享组件继续使用 A06 `VocabTestTags`（EMPTY_STATE / PROGRESS_DOTS）、A10 `WordTags` 与 A13 `WordListTags`。
 */
object HomeTags {
    // ---------- 页面与阶段 ----------
    const val SCREEN = "home_screen"
    const val LOADING = "home_loading"
    const val CONTENT = "home_content"
    const val EMPTY = "home_empty"
    const val ERROR = "home_error"
    const val NOTICE = "home_notice"

    // ---------- 当前词书 ----------
    const val BOOK_SECTION = "home_book_section"
    const val BOOK_NAME = "home_book_name"
    const val BOOK_PROGRESS_BAR = "home_book_progress_bar"
    const val BOOK_PROGRESS_TEXT = "home_book_progress_text"
    const val BOOK_MASTERED = "home_book_mastered"
    const val BOOK_REMAINING = "home_book_remaining"
    const val BOOK_RANGE_NEW = "home_book_range_new"
    const val BOOK_UNIT_RANGE = "home_book_unit_range"
    const val BOOK_CURSOR = "home_book_cursor"
    const val OPEN_BOOK_PLAN = "home_open_book_plan"

    // ---------- 今日学习数字 ----------
    const val STATS_SECTION = "home_stats_section"
    const val STAT_TODAY_NEW = "home_stat_today_new"
    const val STAT_NEW_AVAILABLE = "home_stat_new_available"
    const val STAT_DUE_REVIEW = "home_stat_due_review"
    const val STAT_TODAY_REVIEWS = "home_stat_today_reviews"
    const val STAT_MASTERED = "home_stat_mastered"

    // ---------- 主操作 ----------
    const val ACTIONS_SECTION = "home_actions_section"
    const val START_LEARN = "home_start_learn"
    const val LEARN_HINT = "home_learn_hint"
    const val OPEN_REVIEW = "home_open_review"
    const val REVIEW_HINT = "home_review_hint"

    // ---------- 切换当前词书 ----------
    const val BOOK_SWITCH_SECTION = "home_book_switch_section"

    fun bookChip(bookId: Long): String = "home_book_chip_$bookId"

    // ---------- 快捷入口 ----------
    const val QUICK_SECTION = "home_quick_section"
    const val QUICK_BOOKS = "home_quick_books"
    const val QUICK_WORD_LIST = "home_quick_word_list"
    const val QUICK_NOTEBOOK = "home_quick_notebook"
    const val QUICK_LOOKUP = "home_quick_lookup"
    const val QUICK_SETTINGS = "home_quick_settings"
}
