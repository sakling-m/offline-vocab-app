package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.feature.lookup.data.DuplicateImportDecision
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictImportOutcome
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryPreview
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportStatus
import com.personal.offlinevocab.feature.lookup.data.LingoesParseFailure
import com.personal.offlinevocab.feature.lookup.data.LingoesParseStats
import com.personal.offlinevocab.feature.word.formatDateTime
import java.time.ZoneId

/**
 * 词典导入预览/结果 → UI 展示模型的纯 Kotlin 映射（A11b domain；可纯 JVM 单测）。
 * 依赖 A11a `feature.lookup.data` 的公开结果类型，只做展示映射，不改写解析/存储数据。
 */

/** 失败行展示模型（对应 A11a [LingoesParseFailure]）。 */
data class DictionaryImportFailureUi(
    val lineNumber: Int,
    val codeLabel: String,
    val reason: String,
    val linePreview: String,
    val lineLength: Int,
) {
    /** 单行摘要：`第N行 · 原因码 · 原因 · 行摘要（长度 L）`。 */
    val summary: String
        get() = "第${lineNumber}行 · $codeLabel · $reason · $linePreview（长度 $lineLength）"
}

/** 解析统计展示模型（对应 A11a [LingoesParseStats]）。 */
data class DictionaryImportStatsUi(
    val totalLines: Int,
    val headerLineCount: Int,
    val bodyLineCount: Int,
    val parsedEntryCount: Int,
    val failureCount: Int,
    val skippedLineCount: Int,
    val aliasCount: Int,
    val entriesWithAliases: Int,
    val duplicateHeadwordCount: Int,
    val markupSupportedTagCount: Int,
    val markupUnsupportedTagCount: Int,
    val markupMalformedTagCount: Int,
    val markupUnbalancedTagCount: Int,
    val markupUnsupportedTagsLabel: String,
) {
    /** 逐行统计摘要（UI 直接逐行展示）。 */
    val displayLines: List<String>
        get() = buildList {
            add("总行数：$totalLines（文件头 $headerLineCount / 正文 $bodyLineCount）")
            add("有效词条：$parsedEntryCount")
            add("失败行：$failureCount（跳过的非空物理行：$skippedLineCount）")
            add("候选词：$aliasCount 个（涉及 $entriesWithAliases 条词条）")
            add("重复词头：$duplicateHeadwordCount")
            add(
                "标记：受支持 $markupSupportedTagCount / 未支持 $markupUnsupportedTagCount / " +
                    "畸形 $markupMalformedTagCount / 不配对 $markupUnbalancedTagCount",
            )
            if (markupUnsupportedTagsLabel.isNotEmpty()) {
                add("未支持标记：$markupUnsupportedTagsLabel")
            }
        }
}

/** 导入预览展示模型。 */
data class DictionaryImportPreviewUi(
    val title: String,
    val description: String,
    val author: String,
    val email: String,
    val website: String,
    val copyright: String,
    val entryCount: Int,
    val failureCount: Int,
    val failures: List<DictionaryImportFailureUi>,
    val stats: DictionaryImportStatsUi,
    val encodingLabel: String,
    val hadBom: Boolean,
    val malformedByteCount: Int,
    val hasDecodingInfo: Boolean,
    val duplicateTitle: String?,
    val duplicateEntryCount: Int?,
    val duplicateCopyright: String?,
    val rejectionMessage: String?,
    val importable: Boolean,
    val decisionSkipLabel: String,
    val decisionOverwriteLabel: String,
    val previewedAtLabel: String,
) {
    val hasDuplicateTitle: Boolean get() = duplicateTitle != null
    val hadMalformedBytes: Boolean get() = malformedByteCount > 0

    /** 按当前所选重复策略给出「将要执行的动作」文案（来自 `preview.decisionFor(...)` 的映射）。 */
    fun decisionLabel(policy: DuplicateDictPolicy): String =
        if (policy == DuplicateDictPolicy.OVERWRITE) decisionOverwriteLabel else decisionSkipLabel
}

/** 导入结果展示模型。 */
data class DictionaryImportOutcomeUi(
    val status: ExtensionImportStatus,
    val title: String,
    val statusLabel: String,
    val message: String,
    val entryCount: Int,
    val replacedEntryCount: Int?,
    val failureCount: Int,
    val skippedLineCount: Int,
    val reason: String?,
    val failures: List<DictionaryImportFailureUi>,
    val finishedAtLabel: String,
) {
    val imported: Boolean get() = status == ExtensionImportStatus.IMPORTED
    val skipped: Boolean get() = status == ExtensionImportStatus.SKIPPED_DUPLICATE
    val rejected: Boolean get() = status == ExtensionImportStatus.REJECTED
}

/** 重复导入决策 → 将要执行动作的中文说明（纯函数）。 */
fun describeDuplicateDecision(
    decision: DuplicateImportDecision,
    duplicateTitle: String? = null,
    duplicateEntryCount: Int? = null,
): String {
    val titlePart = duplicateTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { "《$it》" }.orEmpty()
    val countPart = duplicateEntryCount?.let { "（现有 $it 条词条）" }.orEmpty()
    return when (decision) {
        DuplicateImportDecision.IMPORT_NEW -> "将作为新词典导入"
        DuplicateImportDecision.SKIP_EXISTING -> "将跳过导入，保留现有词典$titlePart$countPart"
        DuplicateImportDecision.OVERWRITE_EXISTING ->
            "将覆盖同名旧词典$titlePart$countPart：删除旧词典及其词条后重新导入"
    }
}

fun mapImportFailure(failure: LingoesParseFailure): DictionaryImportFailureUi =
    DictionaryImportFailureUi(
        lineNumber = failure.lineNumber,
        codeLabel = failure.code.label,
        reason = failure.reason,
        linePreview = failure.linePreview,
        lineLength = failure.lineLength,
    )

fun mapImportStats(stats: LingoesParseStats): DictionaryImportStatsUi {
    val markup = stats.markup
    val unsupportedLabel = markup.unsupportedTags.entries
        .joinToString(", ") { (tag, count) -> "$tag×$count" }
    return DictionaryImportStatsUi(
        totalLines = stats.totalLines,
        headerLineCount = stats.headerLineCount,
        bodyLineCount = stats.bodyLineCount,
        parsedEntryCount = stats.parsedEntryCount,
        failureCount = stats.failureCount,
        skippedLineCount = stats.skippedLineCount,
        aliasCount = stats.aliasCount,
        entriesWithAliases = stats.entriesWithAliases,
        duplicateHeadwordCount = stats.duplicateHeadwordCount,
        markupSupportedTagCount = markup.supportedTagCount,
        markupUnsupportedTagCount = markup.unsupportedTagCount,
        markupMalformedTagCount = markup.malformedTagCount,
        markupUnbalancedTagCount = markup.unbalancedTagCount,
        markupUnsupportedTagsLabel = unsupportedLabel,
    )
}

/** A11a 预览 → UI 展示模型（按注入时区格式化 previewedAt；HTML 版权/描述降级为可读纯文本）。 */
fun mapDictionaryImportPreview(
    preview: ExtensionDictionaryPreview,
    zoneId: ZoneId,
): DictionaryImportPreviewUi {
    val parse = preview.parse
    val meta = parse.meta
    val duplicate = preview.duplicateOf
    val duplicateTitle = duplicate?.title?.trim()?.takeIf { it.isNotEmpty() }
    val duplicateCount = duplicate?.entryCount
    val decoding = parse.decoding
    return DictionaryImportPreviewUi(
        title = preview.title,
        description = DefinitionMarkupRenderer.toPlainText(meta.description).trim(),
        author = meta.author.trim(),
        email = meta.email.trim(),
        website = meta.website.trim(),
        copyright = DefinitionMarkupRenderer.toPlainText(meta.copyright).trim(),
        entryCount = preview.entryCount,
        failureCount = preview.failureCount,
        failures = parse.failures.map(::mapImportFailure),
        stats = mapImportStats(parse.stats),
        encodingLabel = decoding?.encoding?.displayName ?: "未检测（文本预览）",
        hadBom = decoding?.hadBom == true,
        malformedByteCount = decoding?.malformedByteCount ?: 0,
        hasDecodingInfo = decoding != null,
        duplicateTitle = duplicateTitle,
        duplicateEntryCount = duplicateCount,
        duplicateCopyright = duplicate?.copyright?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { DefinitionMarkupRenderer.toPlainText(it).trim() }
            ?.takeIf { it.isNotEmpty() },
        rejectionMessage = preview.rejection?.message,
        importable = preview.isImportable,
        decisionSkipLabel = describeDuplicateDecision(
            preview.decisionFor(DuplicateDictPolicy.SKIP),
            duplicateTitle,
            duplicateCount,
        ),
        decisionOverwriteLabel = describeDuplicateDecision(
            preview.decisionFor(DuplicateDictPolicy.OVERWRITE),
            duplicateTitle,
            duplicateCount,
        ),
        previewedAtLabel = formatDateTime(preview.previewedAt, zoneId),
    )
}

/** A11a 导入结果 → UI 展示模型。 */
fun mapDictionaryImportOutcome(
    outcome: ExtensionDictImportOutcome,
    zoneId: ZoneId,
): DictionaryImportOutcomeUi {
    val statusLabel = when (outcome.status) {
        ExtensionImportStatus.IMPORTED -> "导入成功"
        ExtensionImportStatus.SKIPPED_DUPLICATE -> "已跳过（同名）"
        ExtensionImportStatus.REJECTED -> "未导入（已拒绝）"
    }
    val message = when (outcome.status) {
        ExtensionImportStatus.IMPORTED -> buildString {
            val replaced = outcome.replacedEntryCount
            if (replaced != null) {
                append("已覆盖导入《${outcome.title}》：写入 ${outcome.entryCount} 条词条，替换旧词典 $replaced 条词条")
            } else {
                append("已导入《${outcome.title}》：共 ${outcome.entryCount} 条词条")
            }
            if (outcome.failureCount > 0) {
                append("；跳过 ${outcome.failureCount} 行无法解析的内容")
            }
        }
        ExtensionImportStatus.SKIPPED_DUPLICATE -> buildString {
            append("已跳过同名《${outcome.title}》：保留现有词典（${outcome.entryCount} 条词条）")
            val reason = outcome.reason?.trim().orEmpty()
            if (reason.isNotEmpty()) append("；$reason")
        }
        ExtensionImportStatus.REJECTED -> outcome.rejection?.message
            ?: outcome.reason?.trim()?.takeIf { it.isNotEmpty() }
            ?: "导入未写入"
    }
    return DictionaryImportOutcomeUi(
        status = outcome.status,
        title = outcome.title,
        statusLabel = statusLabel,
        message = message,
        entryCount = outcome.entryCount,
        replacedEntryCount = outcome.replacedEntryCount,
        failureCount = outcome.failureCount,
        skippedLineCount = outcome.skippedLineCount,
        reason = outcome.reason,
        failures = outcome.parse.failures.map(::mapImportFailure),
        finishedAtLabel = formatDateTime(outcome.finishedAt, zoneId),
    )
}
