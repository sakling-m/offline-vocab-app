package com.personal.offlinevocab.feature.lookup.data

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.repository.LookupRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.InputStream
import java.time.ZoneId

/** 同名重复导入时按策略预判的动作（供预览/确认 UI 展示将要发生什么）。 */
enum class DuplicateImportDecision {
    /** 不存在同名词典，将作为新词典导入。 */
    IMPORT_NEW,

    /** 同名词典已存在且策略为 SKIP：将跳过，现有词典不变。 */
    SKIP_EXISTING,

    /** 同名词典已存在且策略为 OVERWRITE：将删除旧词典及词条后重新导入。 */
    OVERWRITE_EXISTING,
}

/** 纯函数：给定同名词典是否存在与重复策略，决定导入动作。 */
fun decideDuplicateImport(existing: DictSource?, policy: DuplicateDictPolicy): DuplicateImportDecision =
    when {
        existing == null -> DuplicateImportDecision.IMPORT_NEW
        policy == DuplicateDictPolicy.SKIP -> DuplicateImportDecision.SKIP_EXISTING
        else -> DuplicateImportDecision.OVERWRITE_EXISTING
    }

/** 导入被拒绝的原因及提示文案（不写入仓库）。 */
enum class ExtensionImportRejection(val message: String) {
    MISSING_TITLE("未找到词典标题（缺少 ###Title 文件头或标题为空）"),
    NO_VALID_ENTRIES("没有可导入的有效词条"),
}

/** 扩展词典导入编排的最终状态。 */
enum class ExtensionImportStatus {
    /** 已写入（新词典或 OVERWRITE 覆盖）。 */
    IMPORTED,

    /** 同名 SKIP：未写入，保留现有词典。 */
    SKIPPED_DUPLICATE,

    /** 校验未通过，未调用仓库写入。 */
    REJECTED,
}

/**
 * 导入预览：解析结果 + 同名查重 + 校验结论 + 生成时间。
 * 供 A11b 在用户确认前展示词条数/失败行/重复提示与将要执行的动作。
 */
data class ExtensionDictionaryPreview(
    val parse: LingoesParseResult,
    val duplicateOf: DictSource?,
    val rejection: ExtensionImportRejection?,
    val previewedAt: Long,
) {
    val meta: DictSourceMeta get() = parse.meta
    val title: String get() = parse.meta.title.trim()
    val entryCount: Int get() = parse.entries.size
    val failureCount: Int get() = parse.failures.size
    val hasDuplicateTitle: Boolean get() = duplicateOf != null
    val isImportable: Boolean get() = rejection == null

    /** 按给定重复策略预判导入动作（与 [ExtensionDictionaryImportService.importFromPreview] 的最终状态一致）。 */
    fun decisionFor(policy: DuplicateDictPolicy): DuplicateImportDecision =
        decideDuplicateImport(duplicateOf, policy)
}

/**
 * 导入结果编排（最终计数以 `LookupRepository.importDictSource` 返回的 [DictImportResult] 为准，
 * 与 A04 口径一致）：
 * - [IMPORTED]：sourceId/entryCount 为新写入词典的值；
 * - [SKIPPED_DUPLICATE]：sourceId 为已存在词典 id，entryCount 为该词典现有词条数，reason 为 A04 的跳过原因；
 * - [REJECTED]：sourceId=null、entryCount=0，未写入任何数据。
 */
data class ExtensionDictImportOutcome(
    val status: ExtensionImportStatus,
    val title: String,
    val sourceId: Long? = null,
    val entryCount: Int = 0,
    val duplicatePolicy: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
    /** 导入前即已存在的同名词典（无则 null；OVERWRITE 时即被替换的那部）。 */
    val duplicateOf: DictSource? = null,
    /** OVERWRITE 实际替换旧词典时，旧词典被删除前的词条数；否则 null。 */
    val replacedEntryCount: Int? = null,
    val rejection: ExtensionImportRejection? = null,
    val reason: String? = null,
    val parse: LingoesParseResult,
    val finishedAt: Long = 0L,
) {
    val imported: Boolean get() = status == ExtensionImportStatus.IMPORTED
    val skipped: Boolean get() = status == ExtensionImportStatus.SKIPPED_DUPLICATE
    val rejected: Boolean get() = status == ExtensionImportStatus.REJECTED
    val failureCount: Int get() = parse.failures.size
    val skippedLineCount: Int get() = parse.stats.skippedLineCount
}

/** 词典管理摘要快照（某一时刻的列表与统计，snapshotAt 来自注入的 AppClock）。 */
data class DictionaryManagementSnapshot(
    val sources: List<DictSource>,
    val totalSourceCount: Int,
    val enabledSourceCount: Int,
    val totalEntryCount: Int,
    val snapshotAt: Long,
)

private object DefaultSystemAppClock : AppClock {
    override fun now(): Long = System.currentTimeMillis()
    override fun zoneId(): ZoneId = ZoneId.systemDefault()
}

/**
 * 扩展词典解析与词典管理数据服务（A11a；供 A11b/A12/A15 复用）。
 *
 * 仅依赖 [LookupRepository] 接口与可注入 [AppClock]；所有写入（导入/启用禁用/排序/删除）
 * 均通过 [LookupRepository] 完成，不直接访问 DAO/Entity。
 * 所有挂起方法可能访问数据库或读取输入流，调用方应放在 IO 调度器执行。
 */
class ExtensionDictionaryImportService(
    private val lookupRepository: LookupRepository,
    private val clock: AppClock = DefaultSystemAppClock,
) {
    // ---- 查询/预览 ----

    /** 已导入词典列表（透传仓库 Flow，按 sortOrder、id 升序）。 */
    fun observeSources(): Flow<List<DictSource>> = lookupRepository.observeDictSources()

    suspend fun getSource(sourceId: Long): DictSource? = lookupRepository.getDictSource(sourceId)

    /** 按标题查重（trim 后精确匹配，与 A04 `findDictSourceByTitle` 一致）。 */
    suspend fun findDuplicateByTitle(title: String): DictSource? =
        lookupRepository.findDictSourceByTitle(title)

    /** 解码并解析字节，再查重/校验生成预览。 */
    suspend fun preview(bytes: ByteArray, forcedEncoding: TextEncoding? = null): ExtensionDictionaryPreview =
        buildPreview(LingoesTxtParser.parse(bytes, forcedEncoding))

    /** 从输入流读取全部字节后预览（SAF/文件读取入口；调用方负责关闭流并在 IO 线程执行）。 */
    suspend fun preview(input: InputStream, forcedEncoding: TextEncoding? = null): ExtensionDictionaryPreview =
        buildPreview(LingoesTxtParser.parse(input.readBytes(), forcedEncoding))

    /** 从已解码文本预览。 */
    suspend fun previewDecoded(decoded: DecodedText): ExtensionDictionaryPreview =
        buildPreview(LingoesTxtParser.parse(decoded))

    /** 从已解码纯文本预览。 */
    suspend fun previewText(text: String): ExtensionDictionaryPreview =
        buildPreview(LingoesTxtParser.parseText(text))

    // ---- 导入编排 ----

    /**
     * 按预览结果执行导入。校验未通过（缺标题/无有效词条）时直接返回 REJECTED，不触碰仓库。
     * 同名重复由 `LookupRepository.importDictSource` 在事务内按 [duplicatePolicy] 处理。
     */
    suspend fun importFromPreview(
        preview: ExtensionDictionaryPreview,
        duplicatePolicy: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
    ): ExtensionDictImportOutcome {
        val parse = preview.parse
        val title = parse.meta.title.trim()
        val rejection = preview.rejection ?: rejectionFor(parse)
        if (rejection != null) {
            return ExtensionDictImportOutcome(
                status = ExtensionImportStatus.REJECTED,
                title = title,
                duplicatePolicy = duplicatePolicy,
                duplicateOf = preview.duplicateOf,
                rejection = rejection,
                reason = rejection.message,
                parse = parse,
                finishedAt = clock.now(),
            )
        }
        // 以导入前的最新一次查重为准确认被替换/被跳过的旧词典（A04 在事务内做最终裁决）。
        val existing = lookupRepository.findDictSourceByTitle(title)
        val result = lookupRepository.importDictSource(parse.meta, parse.entries, duplicatePolicy)
        val status = when {
            result.imported -> ExtensionImportStatus.IMPORTED
            result.skipped -> ExtensionImportStatus.SKIPPED_DUPLICATE
            else -> ExtensionImportStatus.REJECTED
        }
        val rejectedByRepository = status == ExtensionImportStatus.REJECTED
        return ExtensionDictImportOutcome(
            status = status,
            title = title,
            sourceId = result.sourceId,
            entryCount = result.entryCount,
            duplicatePolicy = duplicatePolicy,
            duplicateOf = existing,
            replacedEntryCount = if (
                status == ExtensionImportStatus.IMPORTED &&
                duplicatePolicy == DuplicateDictPolicy.OVERWRITE
            ) {
                existing?.entryCount
            } else {
                null
            },
            rejection = if (rejectedByRepository) rejectionFor(parse) else null,
            reason = result.reason ?: if (rejectedByRepository) "导入未写入" else null,
            parse = parse,
            finishedAt = clock.now(),
        )
    }

    /** 字节 → 预览 → 导入 的一步式便捷入口。 */
    suspend fun importBytes(
        bytes: ByteArray,
        duplicatePolicy: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
        forcedEncoding: TextEncoding? = null,
    ): ExtensionDictImportOutcome = importFromPreview(preview(bytes, forcedEncoding), duplicatePolicy)

    /** 文本 → 预览 → 导入 的一步式便捷入口。 */
    suspend fun importText(
        text: String,
        duplicatePolicy: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
    ): ExtensionDictImportOutcome = importFromPreview(previewText(text), duplicatePolicy)

    // ---- 词典管理（透传/编排 LookupRepository，不重复实现 SQL） ----

    suspend fun setEnabled(sourceId: Long, enabled: Boolean) {
        lookupRepository.setDictSourceEnabled(sourceId, enabled)
    }

    suspend fun reorder(orderedIds: List<Long>) {
        lookupRepository.reorderDictSources(orderedIds)
    }

    /** 上移一部词典（与上一部交换顺序）；不存在或已在首位返回 false 且不写入。 */
    suspend fun moveUp(sourceId: Long): Boolean = move(sourceId, -1)

    /** 下移一部词典（与下一部交换顺序）；不存在或已在末位返回 false 且不写入。 */
    suspend fun moveDown(sourceId: Long): Boolean = move(sourceId, +1)

    suspend fun delete(sourceId: Long) {
        lookupRepository.deleteDictSource(sourceId)
    }

    /** 当前词典管理摘要快照（读取一次列表 Flow 首帧，时间戳来自注入时钟）。 */
    suspend fun managementSnapshot(): DictionaryManagementSnapshot {
        val sources = lookupRepository.observeDictSources().first()
        return DictionaryManagementSnapshot(
            sources = sources,
            totalSourceCount = sources.size,
            enabledSourceCount = sources.count { it.enabled },
            totalEntryCount = sources.sumOf { it.entryCount },
            snapshotAt = clock.now(),
        )
    }

    private suspend fun move(sourceId: Long, delta: Int): Boolean {
        val current = lookupRepository.observeDictSources().first()
        val index = current.indexOfFirst { it.id == sourceId }
        if (index < 0) return false
        val target = index + delta
        if (target !in current.indices) return false
        val ids = current.map { it.id }.toMutableList()
        val moved = ids.removeAt(index)
        ids.add(target, moved)
        lookupRepository.reorderDictSources(ids)
        return true
    }

    private suspend fun buildPreview(parse: LingoesParseResult): ExtensionDictionaryPreview {
        val title = parse.meta.title.trim()
        val existing = if (title.isEmpty()) null else lookupRepository.findDictSourceByTitle(title)
        return ExtensionDictionaryPreview(
            parse = parse,
            duplicateOf = existing,
            rejection = rejectionFor(parse),
            previewedAt = clock.now(),
        )
    }

    private fun rejectionFor(parse: LingoesParseResult): ExtensionImportRejection? = when {
        parse.meta.title.trim().isEmpty() -> ExtensionImportRejection.MISSING_TITLE
        parse.entries.isEmpty() -> ExtensionImportRejection.NO_VALID_ENTRIES
        else -> null
    }
}
