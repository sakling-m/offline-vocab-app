package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookWordItem
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportPreview
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.CustomBookImportResult
import com.personal.offlinevocab.core.model.UnitRange
import kotlinx.coroutines.flow.Flow

/**
 * 词书/计划/自定义导入仓库（A04 实现；A07/A08/A14 消费）。
 * 生词本虚拟词书（code = NOTEBOOK_BOOK_CODE）由实现保证始终存在，并随生词本增删同步 book_word。
 */
interface BookRepository {
    /**
     * 观察全部词书及各自计划统计。
     * 顺序：内置 8 本（book.id 升序）→ 自定义词书（createdAt/id 升序）→ 生词本虚拟词书（最后）。
     */
    fun observeBooks(): Flow<List<BookPlan>>

    /** 观察当前词书（setting.active_book_id）；未选书或词书不存在时发射 null。 */
    fun observeActiveBook(): Flow<BookPlan?>

    /** 观察单本词书计划；不存在发射 null。 */
    fun observeBookPlan(bookId: Long): Flow<BookPlan?>

    suspend fun getBook(bookId: Long): Book?

    suspend fun getBookByCode(code: String): Book?

    suspend fun getActiveBookPlan(): BookPlan?

    /** 设置当前词书（写 setting.active_book_id）；bookId 不存在时抛 IllegalArgumentException。 */
    suspend fun setActiveBook(bookId: Long)

    suspend fun getUnitRange(bookId: Long): UnitRange?

    /** 设置/清除词书单元范围；非空范围必须落在 1..book.total 内，否则抛 IllegalArgumentException。 */
    suspend fun setUnitRange(bookId: Long, range: UnitRange?)

    /**
     * 重置词书学习进度：cursor 归 0、清空 startedAt、清除 unitRange；仅删除“只属于该词书”的单词的
     * study_state（使它们重新成为新词；同时属于其它词书的共有词保留学习状态，蓝图 F6）；review_log 历史保留。
     */
    suspend fun resetBookProgress(bookId: Long)

    /**
     * 自定义词书导入预览（不写库）：按 spelling 大小写不敏感去重、统计 ECDICT 命中与未收录词数。
     * 无效条目定义：spelling 去空白后为空，或 translation 去空白后为空。
     */
    suspend fun previewCustomBook(entries: List<CustomBookEntry>): CustomBookImportPreview

    /**
     * 导入自定义词书（上限 5000 个有效唯一词，超出时抛 IllegalArgumentException）。
     * - ECDICT 已收录词：复用原 word.id，不修改内置 word 行；
     * - ECDICT 未收录词：新建 word 行（source=IMPORT，translation=导入释义，spelling 原样去首尾空白）；
     * - spelling 大小写不敏感去重；book_word.position 从 1 连续递增；
     * - 同名自定义词书（title 完全一致，trim 后）已存在：replaceExisting=false 时不写入并返回 skippedExisting=true；
     *   replaceExisting=true 时以新内容替换旧书词表（旧书 id 可复用或重建，旧 book_progress 清空）。
     * 整个过程在单个事务内完成。
     */
    suspend fun importCustomBook(request: CustomBookImportRequest): CustomBookImportResult

    /**
     * 删除自定义词书（仅 source=IMPORT/BBDC_EXPORT；内置/生词本词书抛 IllegalArgumentException）。
     * 同时删除其 book_word、book_progress 与 unitRange；之后若它是当前词书，active_book_id 清空。
     * 不删除 word 行、学习记录与生词本条目。
     */
    suspend fun deleteCustomBook(bookId: Long)

    /** 观察词书词表（按 position 升序）；range 非空时只包含该闭区间。 */
    fun observeBookWords(bookId: Long, range: UnitRange? = null): Flow<List<BookWordItem>>

    /** 分页读取词书词表（按 position 升序）。 */
    suspend fun getBookWords(
        bookId: Long,
        range: UnitRange? = null,
        limit: Int = Int.MAX_VALUE,
        offset: Int = 0,
    ): List<BookWordItem>

    /** 获取生词本虚拟词书（不存在则创建系统 book 行）；total 始终等于当前生词本条目数。 */
    suspend fun getNotebookBook(): Book
}
