package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListItem
import kotlinx.coroutines.flow.Flow

/**
 * 单词只读数据仓库（A04 实现；A07/A10/A11/A13 消费）。
 * 只返回领域模型，不暴露 Room Entity / DAO。
 */
interface WordRepository {
    suspend fun getWord(wordId: Long): Word?

    /** 批量取词；返回顺序与 ids 一致，不存在的 id 跳过。 */
    suspend fun getWordsByIds(wordIds: List<Long>): List<Word>

    /** 按拼写精确查词（大小写不敏感，即 word.spelling UNIQUE COLLATE NOCASE）。 */
    suspend fun findWordBySpelling(spelling: String): Word?

    /**
     * 词形还原查询：按 word_form.form（大小写不敏感）反查原词列表（去重）。
     * 用于查词中心「ECDICT exchange 词形还原再查」。无命中返回空列表。
     */
    suspend fun findWordsByForm(form: String): List<Word>

    /** 本词的词形变化列表。 */
    suspend fun getWordForms(wordId: Long): List<WordForm>

    /** 详情聚合；word 不存在时返回 null（不得抛异常）。 */
    suspend fun getWordDetail(wordId: Long): WordDetail?

    /** 观察详情聚合（学习状态、生词本、笔记、词书归属变化时重新发射）；word 不存在时发射 null。 */
    fun observeWordDetail(wordId: Long): Flow<WordDetail?>

    /**
     * 观察词表。
     * 排序：query.bookId 非空时按 book_word.position 升序；否则按 spelling 字母序升序。
     * filter=NOTEBOOK 取生词本词；filter=WRONG 取错词（有错误记录的词）。
     * filter=NEW 表示尚无 study_state 的词；IN_STUDY 表示 status IN (LEARNING, REVIEW, RELEARNING)；
     * LEARNING/REVIEW/RELEARNING/MASTERED 为精确状态过滤；ALL 不过滤。
     */
    fun observeWordList(query: WordListQuery): Flow<List<WordListItem>>

    /** 分页读取词表（排序/过滤语义同 observeWordList）。 */
    suspend fun getWordList(
        query: WordListQuery,
        limit: Int = 200,
        offset: Int = 0,
    ): List<WordListItem>

    /** 统计词表总数（过滤语义同 observeWordList）。 */
    suspend fun countWordList(query: WordListQuery): Int

    /**
     * 前缀检索（大小写不敏感）：spelling 以 prefix 开头，按拼写长度升序、字母序升序，取前 limit 个。
     * 用于查词中心「前缀建议 Top N」。
     */
    suspend fun searchByPrefix(prefix: String, limit: Int = 10): List<Word>

    /**
     * 拼写相近检索：与 spelling 的 Levenshtein 距离 <= maxDistance 的单词（排除完全相同拼写），
     * 按距离升序、字母序升序取前 limit 个。用于查词中心「拼写相近 Top 5」。
     */
    suspend fun searchSimilar(spelling: String, maxDistance: Int = 2, limit: Int = 5): List<Word>
}
