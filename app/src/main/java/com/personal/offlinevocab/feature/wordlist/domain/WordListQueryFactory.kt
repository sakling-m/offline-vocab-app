package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.model.WordListItem

/**
 * 词表选择（A13）：范围 [scope] + 筛选条件 [filter] + 单元范围 [unitRange]。
 * 四模式（浏览/听音/筛选/拼写）都通过本类型经 [WordListQueryFactory] 生成同一套 [WordListQuery]，
 * 不直接接触 DAO / Room Entity，也不各自拼查询条件。
 */
data class WordListSelection(
    val scope: WordListScope,
    val filter: WordFilter = WordFilter.ALL,
    val unitRange: UnitRange? = null,
)

/**
 * 词表查询口径（纯 Kotlin，便于 JVM 单测）：
 *
 * - [WordListScope.All]：`WordListQuery(bookId = null, filter = selection.filter)`（按拼写字母序）；
 * - `WordListScope.Book(bookId)`：`WordListQuery(bookId = bookId, filter = selection.filter, unitRange = selection.unitRange)`
 *   （按 `book_word.position` 升序；单元范围只对词书范围生效）；
 * - [WordListScope.Notebook]：基础集合为生词本（`filter=ALL` 时映射为 [WordFilter.NOTEBOOK]）；
 *   其余筛选条件交给仓库按状态过滤，再用 [secondaryPredicate] 取「生词本 ∩ 条件」交集；
 * - [WordListScope.WrongWords]：基础集合为错词（`filter=ALL` 时映射为 [WordFilter.WRONG]）；
 *   其余筛选条件交给仓库按状态过滤，再用 [secondaryPredicate] 取「错词 ∩ 条件」交集。
 *
 * 说明：A01 冻结的 [WordListQuery] 只有一个 filter 字段，无法表达「生词本/错词 与 状态筛选」的复合条件；
 * 因此复合条件采用「仓库主过滤 + 基于 [WordListItem] 字段的纯交集谓词」实现，不修改公共契约。
 * 非词书范围的 `unitRange` 被忽略（position 仅属于词书）。
 */
object WordListQueryFactory {

    /** 四种模式进入词表时的初始选择：统一 `filter = ALL`（生词本/错词范围由 scope 自身决定基础集合）。 */
    fun selectionFor(scope: WordListScope, filter: WordFilter = WordFilter.ALL, unitRange: UnitRange? = null): WordListSelection =
        WordListSelection(scope = scope, filter = filter, unitRange = unitRange)

    /**
     * 模式入口的统一选择入口：浏览/听音/筛选/拼写对同一 scope 使用同一 Selection 语义
     * （筛选模式在此基础上再切换 filter / unitRange）。
     */
    fun selectionFor(mode: WordListMode, scope: WordListScope): WordListSelection = selectionFor(scope)

    /** 生成传递给 [com.personal.offlinevocab.core.repository.WordRepository] 的查询。 */
    fun queryFor(selection: WordListSelection): WordListQuery =
        when (val scope = selection.scope) {
            is WordListScope.All -> WordListQuery(
                bookId = null,
                filter = selection.filter,
                unitRange = null,
            )
            is WordListScope.Book -> WordListQuery(
                bookId = scope.bookId,
                filter = selection.filter,
                unitRange = selection.unitRange,
            )
            is WordListScope.Notebook -> WordListQuery(
                bookId = null,
                filter = if (selection.filter == WordFilter.ALL) WordFilter.NOTEBOOK else selection.filter,
                unitRange = null,
            )
            is WordListScope.WrongWords -> WordListQuery(
                bookId = null,
                filter = if (selection.filter == WordFilter.ALL) WordFilter.WRONG else selection.filter,
                unitRange = null,
            )
        }

    /**
     * 复合条件（生词本/错词 与 非自身基础筛选）的纯交集谓词；不需要二次过滤时返回 null。
     * 谓词只读取仓库已返回的 [WordListItem] 字段（inNotebook / wrongCount），不复制仓库状态查询。
     */
    fun secondaryPredicate(selection: WordListSelection): ((WordListItem) -> Boolean)? =
        when (selection.scope) {
            is WordListScope.Notebook -> when (selection.filter) {
                WordFilter.ALL, WordFilter.NOTEBOOK -> null
                else -> { item -> item.inNotebook }
            }
            is WordListScope.WrongWords -> when (selection.filter) {
                WordFilter.ALL, WordFilter.WRONG -> null
                else -> { item -> item.wrongCount > 0 }
            }
            else -> null
        }

    /** 对仓库返回的列表应用二次交集谓词（无谓词时原样返回）。 */
    fun applySecondary(items: List<WordListItem>, selection: WordListSelection): List<WordListItem> {
        val predicate = secondaryPredicate(selection) ?: return items
        return items.filter(predicate)
    }
}
