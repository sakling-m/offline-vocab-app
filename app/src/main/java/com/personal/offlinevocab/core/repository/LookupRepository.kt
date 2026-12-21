package com.personal.offlinevocab.core.repository

import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictHit
import com.personal.offlinevocab.core.model.DictImportResult
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import kotlinx.coroutines.flow.Flow

/**
 * 查词中心数据仓库（A04/A11 实现；A11b/A12/A14b 消费）。
 * 本地查词全部操作不依赖网络；扩展词典内容只来自用户导入。
 */
interface LookupRepository {
    /** 已导入扩展词典列表（含 entryCount），按 sortOrder 升序、id 升序。 */
    fun observeDictSources(): Flow<List<DictSource>>

    suspend fun getDictSource(sourceId: Long): DictSource?

    /** 按标题查重（精确匹配，区分大小写按原文比较；用于重复导入提示）。 */
    suspend fun findDictSourceByTitle(title: String): DictSource?

    /**
     * 导入一部扩展词典（单个事务）：
     * - title 去首尾空白后不能为空，否则抛 IllegalArgumentException；
     * - 同名（title 相同）已存在时：SKIP 返回 imported=false, skipped=true（sourceId=已存在 id），不写任何数据；
     *   OVERWRITE 删除旧词典（级联旧词条）后按新内容写入；
     * - 新词典 sort_order 取当前最大值 + 1；enabled=true；created_at=now；
     * - entries 按传入顺序写入；每条计算 headword_lc = headword.trim().lowercase()；
     *   aliases 以非空字符串列表保存（实现可序列化为单列文本，读取时还原）。
     */
    suspend fun importDictSource(
        meta: DictSourceMeta,
        entries: List<DictEntryDraft>,
        onDuplicateTitle: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
    ): DictImportResult

    suspend fun setDictSourceEnabled(sourceId: Long, enabled: Boolean)

    /** 按给定 id 顺序重排 sort_order（0 开始）；未包含的词典保留在末尾并保持相对顺序。 */
    suspend fun reorderDictSources(orderedIds: List<Long>)

    /** 删除扩展词典（级联删除其全部词条）。 */
    suspend fun deleteDictSource(sourceId: Long)

    /**
     * 查询扩展词典：仅 enabled=true 的词典，按 sortOrder 升序、id 升序返回。
     * 匹配规则（大小写不敏感）：entry.headword_lc == queryLc，或 aliases 中任一项 lowercase == queryLc。
     * 一部词典最多返回一条命中（其 headword_lc 精确命中优先于 aliases 命中）。
     * queryLc 由调用方规范化后传入（trim + lowercase）。
     */
    suspend fun queryExtensionDicts(queryLc: String): List<DictHit>

    /** 扩展词典前缀建议：enabled 词典内 headword_lc 以 prefixLc 开头的去重 headword，按长度/字母序，取前 limit 个。 */
    suspend fun queryExtensionPrefix(prefixLc: String, limit: Int = 10): List<String>

    /**
     * 查词历史：按 lookedAt 倒序，返回最近 limit 条。
     * 同一 query 重复记录时只保留最新一条（去重，大小写不敏感按原样 query 存储）。
     */
    fun observeHistory(limit: Int = 100): Flow<List<LookupHistoryItem>>

    /** 记录一次查词历史（trim 后为空忽略；写入或更新 lookedAt=now）。 */
    suspend fun recordLookup(query: String)

    suspend fun deleteHistory(query: String)

    suspend fun clearHistory()

    /** 查词收藏列表，按 addedAt 倒序。 */
    fun observeFavorites(): Flow<List<LookupFavorite>>

    /** 加入收藏（query 已存在则幂等返回 false；空/纯空白忽略返回 false）。 */
    suspend fun addFavorite(query: String): Boolean

    suspend fun removeFavorite(query: String): Boolean

    /** 切换收藏；返回切换后是否已收藏。 */
    suspend fun toggleFavorite(query: String): Boolean

    fun observeIsFavorite(query: String): Flow<Boolean>

    /** 读取在线查词缓存；无缓存返回 null。 */
    suspend fun getOnlineCache(queryLc: String): OnlineCacheEntry?

    /** 写入/覆盖在线查词缓存。 */
    suspend fun putOnlineCache(entry: OnlineCacheEntry)

    /** 一键清空在线查词缓存。 */
    suspend fun clearOnlineCache()
}
