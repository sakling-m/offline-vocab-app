package com.personal.offlinevocab.feature.lookup.online

/** A12 在线查词附加区域的语义测试标签。 */
object OnlineLookupTags {
    const val SECTION = "online_lookup_section"
    const val ENTRY_PANEL = "online_lookup_entry_panel"
    const val QUERY_BUTTON = "online_lookup_query_button"
    const val CANCEL_BUTTON = "online_lookup_cancel_button"
    const val LOADING_PANEL = "online_lookup_loading_panel"
    const val LOADING = "online_lookup_loading"
    const val RESULT_CARD = "online_lookup_result_card"
    const val DISCLAIMER = "online_lookup_disclaimer"
    const val SOURCE = "online_lookup_source"
    const val HEADWORD = "online_lookup_headword"
    const val PHONETIC = "online_lookup_phonetic"
    const val MEANINGS = "online_lookup_meanings"
    const val FROM_CACHE = "online_lookup_from_cache"
    const val ERROR_PANEL = "online_lookup_error_panel"
    const val ERROR = "online_lookup_error"
    const val NO_ENTRY_PANEL = "online_lookup_no_entry_panel"
    const val NO_ENTRY = "online_lookup_no_entry"
    const val NOTICE = "online_lookup_notice"
    const val CLEAR_CACHE = "online_lookup_clear_cache"

    fun meaning(index: Int): String = "online_lookup_meaning_$index"
}
