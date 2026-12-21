package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.ui.nav.Routes

/**
 * `Routes.WORD_LIST_PATTERN = "wordlist/{mode}/{scope}"` 的参数解析/构造代理（A13）。
 * 只转发到 A01 冻结的 [Routes.parseWordListMode] / [Routes.parseWordListScope] / [Routes.wordList]，
 * 不修改 Routes；A15 注册路由时可直接用 [parseMode] / [parseScope] 解析 `Routes.ARG_MODE` / `Routes.ARG_SCOPE`。
 */
object WordListRouteArgs {

    /** 解析路径参数 `mode`（browse / listen / filter / spell）；非法返回 null。 */
    fun parseMode(raw: String?): WordListMode? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return Routes.parseWordListMode(value)
    }

    /** 解析路径参数 `scope`（all / book-{id} / notebook / wrong）；非法返回 null。 */
    fun parseScope(raw: String?): WordListScope? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return Routes.parseWordListScope(value)
    }

    /** 生成词表路由（复用 [Routes.wordList] 口径）。 */
    fun route(mode: WordListMode, scope: WordListScope): String = Routes.wordList(mode, scope)

    /** 生成词书词表路由（复用 [Routes.wordListForBook] 口径）。 */
    fun routeForBook(mode: WordListMode, bookId: Long): String = Routes.wordListForBook(mode, bookId)
}
