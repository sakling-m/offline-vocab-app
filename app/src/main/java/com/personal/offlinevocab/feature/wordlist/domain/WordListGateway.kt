package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.core.repository.WordRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * 词表数据入口（A13 四模式共用）：把 [WordListSelection] 经 [WordListQueryFactory] 转为
 * [com.personal.offlinevocab.core.model.WordListQuery]，只在注入的 [ioDispatcher] 上访问 [WordRepository]。
 *
 * 分页口径：
 * - 主查询（`filter = ALL` 或范围自身基础筛选，如生词本/错词）直接使用仓库的
 *   `countWordList` / `getWordList(query, limit, offset)`；
 * - 需要复合交集（生词本/错词 与 状态筛选）时，先取仓库结果（`limit = Int.MAX_VALUE`）再用
 *   [WordListQueryFactory.secondaryPredicate] 过滤，再在内存中按 `offset/limit` 切片；
 * - 所有方法返回的词条顺序与仓库 `observeWordList` 一致，保证四模式共用同一份数据。
 */
class WordListGateway(
    private val wordRepository: WordRepository,
    private val ioDispatcher: CoroutineDispatcher,
) {

    /** 统计当前选择下（含二次交集谓词）的单词总数。 */
    suspend fun count(selection: WordListSelection): Int = withContext(ioDispatcher) {
        val predicate = WordListQueryFactory.secondaryPredicate(selection)
        val query = WordListQueryFactory.queryFor(selection)
        if (predicate == null) {
            wordRepository.countWordList(query)
        } else {
            wordRepository.getWordList(query, limit = Int.MAX_VALUE, offset = 0).count(predicate)
        }
    }

    /** 分页读取；`limit <= 0` 返回空列表（与仓库口径一致）。 */
    suspend fun page(selection: WordListSelection, limit: Int, offset: Int): List<WordListItem> =
        withContext(ioDispatcher) {
            if (limit <= 0) return@withContext emptyList()
            val predicate = WordListQueryFactory.secondaryPredicate(selection)
            val query = WordListQueryFactory.queryFor(selection)
            if (predicate == null) {
                wordRepository.getWordList(query, limit = limit, offset = offset)
            } else {
                wordRepository.getWordList(query, limit = Int.MAX_VALUE, offset = 0)
                    .filter(predicate)
                    .drop(offset)
                    .take(limit)
            }
        }

    /** 读取当前选择下的全部词条（听音/拼写模式与复合条件使用）。 */
    suspend fun all(selection: WordListSelection): List<WordListItem> = withContext(ioDispatcher) {
        val predicate = WordListQueryFactory.secondaryPredicate(selection)
        val query = WordListQueryFactory.queryFor(selection)
        val all = wordRepository.getWordList(query, limit = Int.MAX_VALUE, offset = 0)
        if (predicate == null) all else all.filter(predicate)
    }

    /** 便于测试/调试：是否为需要二次交集过滤的复合选择。 */
    fun needsSecondaryFilter(selection: WordListSelection): Boolean = when (selection.scope) {
        is WordListScope.Notebook -> WordListQueryFactory.secondaryPredicate(selection) != null
        is WordListScope.WrongWords -> WordListQueryFactory.secondaryPredicate(selection) != null
        else -> false
    }

    companion object {
        /** 默认分页大小（浏览/筛选模式按滚动加载）。 */
        const val DEFAULT_PAGE_SIZE: Int = 50
    }
}
