package com.personal.offlinevocab.feature.lookup.ui

/**
 * A11c 点词浮层与跨 App 划词入口的语义/测试标签。
 * 查词页与结果卡片沿用 A11b [LookupTags] 的标签（浮层和跨 App 页面内部渲染的都是同一个 LookupRoute）。
 */
object LookupEntryTags {
    const val CLICKABLE_TEXT = "lookup_entry_clickable_text"
    const val OVERLAY_ROOT = "lookup_entry_overlay_root"
    const val OVERLAY_SCRIM = "lookup_entry_overlay_scrim"
    const val OVERLAY_PANEL = "lookup_entry_overlay_panel"
    const val PROCESS_TEXT_SCREEN = "lookup_process_text_screen"
    const val PROCESS_TEXT_ERROR = "lookup_process_text_error"
    const val PROCESS_TEXT_CLOSE = "lookup_process_text_close"
}
