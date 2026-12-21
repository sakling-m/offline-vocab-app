package com.personal.offlinevocab.feature.wordlist.ui

import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder

/**
 * A13 词表四模式语义测试标签（沿用既有 testTag 风格：snake_case 前缀 + 实体 id 后缀）。
 * 共享组件标签沿用 A06 [com.personal.offlinevocab.ui.components.VocabTestTags]、
 * A10 [com.personal.offlinevocab.feature.word.ui.WordTags] 与 A11c
 * [com.personal.offlinevocab.feature.lookup.ui.LookupEntryTags]。
 */
object WordListTags {
    // ---------- 公共 ----------
    const val SCREEN = "wordlist_screen"
    const val BACK = "wordlist_back"
    const val INVALID_ROUTE = "wordlist_invalid_route"
    const val LOADING = "wordlist_loading"
    const val ERROR = "wordlist_error"
    const val EMPTY = "wordlist_empty"
    const val NOTICE = "wordlist_notice"
    const val LOAD_MORE = "wordlist_load_more"
    const val LOADING_MORE = "wordlist_loading_more"

    fun modeTab(mode: WordListMode): String = "wordlist_mode_tab_${mode.routeValue}"

    // ---------- 浏览模式 ----------
    const val BROWSE_LIST = "wordlist_browse_list"
    const val BROWSE_COUNT = "wordlist_browse_count"

    fun browseRow(wordId: Long): String = "wordlist_browse_row_$wordId"

    fun browseLookupButton(wordId: Long): String = "wordlist_browse_lookup_$wordId"

    fun browseMasteredButton(wordId: Long): String = "wordlist_browse_mastered_$wordId"

    fun browseResumeButton(wordId: Long): String = "wordlist_browse_resume_$wordId"

    fun browseNotebookButton(wordId: Long): String = "wordlist_browse_notebook_$wordId"

    fun browseStatus(wordId: Long): String = "wordlist_browse_status_$wordId"

    fun browseWrongCount(wordId: Long): String = "wordlist_browse_wrong_count_$wordId"

    // ---------- 筛选模式 ----------
    const val FILTER_LIST = "wordlist_filter_list"
    const val FILTER_COUNT = "wordlist_filter_count"
    const val FILTER_UNIT_INFO = "wordlist_filter_unit_info"
    const val UNIT_RANGE_ALL = "wordlist_unit_range_all"
    const val UNIT_RANGE_BOOK = "wordlist_unit_range_book"

    fun filterChip(filter: WordFilter): String = "wordlist_filter_chip_${filter.name.lowercase()}"

    fun filterRow(wordId: Long): String = "wordlist_filter_row_$wordId"

    // ---------- 听音模式 ----------
    const val LISTEN_CURRENT_WORD = "wordlist_listen_current_word"
    const val LISTEN_POSITION = "wordlist_listen_position"
    const val LISTEN_PHASE = "wordlist_listen_phase"
    const val LISTEN_TTS_NOTICE = "wordlist_listen_tts_notice"
    const val LISTEN_PLAY_PAUSE = "wordlist_listen_play_pause"
    const val LISTEN_PREV = "wordlist_listen_prev"
    const val LISTEN_NEXT = "wordlist_listen_next"
    const val LISTEN_STOP = "wordlist_listen_stop"
    const val LISTEN_KEEP_SCREEN_ON = "wordlist_listen_keep_screen_on"

    fun listenInterval(seconds: Int): String = "wordlist_listen_interval_$seconds"

    fun listenOrder(order: PlayOrder): String = "wordlist_listen_order_${order.name.lowercase()}"

    // ---------- 拼写模式 ----------
    const val SPELL_PRACTICE = "wordlist_spell_practice"
    const val SPELL_PROGRESS = "wordlist_spell_progress"
    const val SPELL_SCORE = "wordlist_spell_score"
    const val SPELL_NEXT = "wordlist_spell_next"
    const val SPELL_RANDOM_TOGGLE = "wordlist_spell_random_toggle"
    const val SPELL_RESULT = "wordlist_spell_result"
    const val SPELL_STATS = "wordlist_spell_stats"
    const val SPELL_RESTART = "wordlist_spell_restart"
    const val SPELL_BACK = "wordlist_spell_back"

    fun spellResultRow(wordId: Long): String = "wordlist_spell_result_row_$wordId"
}
