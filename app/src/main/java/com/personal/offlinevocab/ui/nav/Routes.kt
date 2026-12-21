package com.personal.offlinevocab.ui.nav

import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 全部导航路由常量与构造函数（A00/A01 冻结；A15 统一接入 NavHost）。
 * 底部导航只含 首页 / 词书 / 生词本 / 设置；学习与复习为全屏路由（隐藏底栏）。
 */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val LEARN = "learn"
    const val REVIEW = "review"
    const val BOOKS = "books"
    const val NOTEBOOK = "notebook"
    const val NOTES = "notes"
    const val SETTINGS = "settings"
    const val ABOUT = "about"

    // 带参数路由的 pattern 常量（NavHost 注册用）
    const val WORD_PATTERN = "word/{wordId}"
    const val BOOK_DETAIL_PATTERN = "books/{bookId}"
    const val BOOK_PLAN_PATTERN = "books/{bookId}/plan"
    const val BOOK_IMPORT = "books/import"
    const val WORD_LIST_PATTERN = "wordlist/{mode}/{scope}"
    const val LOOKUP_PATTERN = "lookup?q={query}"
    const val LOOKUP_DICTS = "lookup/dicts"

    // 参数名常量
    const val ARG_WORD_ID = "wordId"
    const val ARG_BOOK_ID = "bookId"
    const val ARG_MODE = "mode"
    const val ARG_SCOPE = "scope"
    const val ARG_QUERY = "query"

    fun word(wordId: Long): String = "word/$wordId"

    fun bookDetail(bookId: Long): String = "books/$bookId"

    fun bookPlan(bookId: Long): String = "books/$bookId/plan"

    /** 词表四模式路由；scope 决定数据范围（整本词书/全部/生词本/错词）。 */
    fun wordList(mode: WordListMode, scope: WordListScope): String =
        "wordlist/${mode.routeValue}/${scope.routeValue()}"

    fun wordListForBook(mode: WordListMode, bookId: Long): String =
        wordList(mode, WordListScope.Book(bookId))

    /**
     * 查词中心路由。query 为 null/空时打开查词页（可选自动聚焦）；
     * 非空时 URL 编码后作为可选参数 q 传入（A11c 跨 App ACTION_PROCESS_TEXT 也走此入口）。
     */
    fun lookup(query: String? = null): String {
        if (query.isNullOrBlank()) return "lookup?q="
        return "lookup?q=${encode(query.trim())}"
    }

    /** 解析 lookup?q=... 的 query 参数（解码；空返回空串）。 */
    fun decodeQuery(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return try {
            URLDecoder.decode(raw, "UTF-8")
        } catch (_: IllegalArgumentException) {
            raw
        }
    }

    /** 解析 wordlist/{mode}/{scope} 的模式；非法返回 null。 */
    fun parseWordListMode(raw: String): WordListMode? = WordListMode.fromRouteValue(raw)

    /** 解析 wordlist/{mode}/{scope} 的范围；非法返回 null。 */
    fun parseWordListScope(raw: String): WordListScope? = WordListScope.parse(raw)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
