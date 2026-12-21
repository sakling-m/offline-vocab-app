package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.core.model.DictHit
import com.personal.offlinevocab.core.model.RelatedWord
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordRoot
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.WordRepository
import java.util.Locale

/** 结果卡片来源类型。 */
enum class LookupCardKind {
    /** ECDICT 主词典精确命中（WordRepository.findWordBySpelling）。 */
    ECDICT_EXACT,

    /** ECDICT exchange 词形还原命中（WordRepository.findWordsByForm）。 */
    ECDICT_FORM,

    /** 用户导入的扩展词典命中（LookupRepository.queryExtensionDicts）。 */
    EXTENSION,
}

/** 一张「词典卡片」（来源 + 展示数据；纯数据模型，供 UI 映射）。 */
data class LookupCard(
    val key: String,
    val kind: LookupCardKind,
    /** 来源标题：`ECDICT` 或扩展词典标题。 */
    val sourceTitle: String,
    /** 来源补充说明：如「主词典 · 精确匹配」「主词典 · 词形还原」「扩展词典」。 */
    val sourceDetail: String?,
    val headword: String,
    val phonetic: String?,
    val partOfSpeech: String?,
    val translationLines: List<String>,
    val englishDefinition: String?,
    /** 扩展词典释义渲染结果（ECDICT 卡片为 null）。 */
    val definition: RenderedDefinition?,
    /** 扩展词典命中时：若通过候选词（别名）命中，记录规范化后的查询词；主词精确命中为 null。 */
    val matchedAlias: String?,
    val entryAliases: List<String>,
    val roots: List<WordRoot>,
    val relatedWords: List<RelatedWord>,
    val forms: List<WordForm>,
    /** ECDICT 词 id（可用于加入生词本/写笔记/打开详情/发 ECDICT 词条）；扩展词典卡片为 null。 */
    val wordId: Long?,
)

/** 前缀/拼写相近建议项。 */
data class LookupSuggestion(
    val text: String,
    val sourceLabel: String,
)

/** 一次本地查词的结果（纯数据）。 */
data class LookupResult(
    val queryInput: String,
    /** 规范化后的查询串；输入非法时为空串。 */
    val normalizedQuery: String,
    val error: LookupQueryError? = null,
    val errorMessage: String? = null,
    val cards: List<LookupCard> = emptyList(),
    val prefixSuggestions: List<LookupSuggestion> = emptyList(),
    val similarWords: List<LookupSuggestion> = emptyList(),
) {
    val isValid: Boolean get() = error == null
    val hasLocalHit: Boolean get() = cards.isNotEmpty()
    val hasSuggestions: Boolean get() = prefixSuggestions.isNotEmpty() || similarWords.isNotEmpty()
}

/**
 * A11b 本地查词编排服务（纯 Kotlin，仅依赖 Repository 接口，不接触 DAO/Room Entity，不联网）。
 *
 * 查询顺序（MASTER_PLAN_v2 §7 第 3 步）：
 * 1. 规范化（[LookupQueryNormalizer]：trim / 小写 / 去首尾标点）与校验（空/过长/非单词 → 直接返回错误，不记录历史）；
 * 2. [LookupRepository.recordLookup] 记录查词历史（规范化后的查询串，位于查询时）；
 * 3. ECDICT 主词典精确：`WordRepository.findWordBySpelling(normalized)`；
 * 4. ECDICT 词形还原再查：`WordRepository.findWordsByForm(normalized)`（排除与第 3 步重复的词 id）；
 * 5. 扩展词典：`LookupRepository.queryExtensionDicts(normalized)`（仅启用词典、按 sortOrder、每词典至多一条、
 *    headword 精确优先于 aliases；禁用词典由仓库层排除）；
 * 6. 以上全部未命中时：前缀建议（`WordRepository.searchByPrefix` + `LookupRepository.queryExtensionPrefix`，
 *    合并去重、按规范化文本去重后取前 [prefixLimit] 个）与拼写相近 Top [similarLimit]（默认 5，
 *    `WordRepository.searchSimilar` 的 Levenshtein 口径）。
 *
 * ECDICT 卡片通过 `WordRepository.getWordDetail(word.id)` 附带词根/同根词/词形等 A04 可得数据。
 * 所有挂起方法应放在 IO 调度器调用（由调用方 ViewModel 负责）。
 */
class LocalLookupService(
    private val wordRepository: WordRepository,
    private val lookupRepository: LookupRepository,
    private val prefixLimit: Int = DEFAULT_PREFIX_LIMIT,
    private val extensionPrefixLimit: Int = DEFAULT_EXTENSION_PREFIX_LIMIT,
    private val similarLimit: Int = DEFAULT_SIMILAR_LIMIT,
    private val similarMaxDistance: Int = DEFAULT_SIMILAR_MAX_DISTANCE,
) {
    /** 原始输入 → 规范化校验 → 查询。 */
    suspend fun lookup(rawQuery: String): LookupResult =
        when (val input = LookupQueryNormalizer.parse(rawQuery)) {
            is LookupQueryInput.Invalid -> LookupResult(
                queryInput = rawQuery.trim(),
                normalizedQuery = "",
                error = input.error,
                errorMessage = input.message,
            )
            is LookupQueryInput.Valid -> lookupNormalized(input.normalized)
        }

    /** 已规范化的查询串 → 记录历史 → 按顺序本地查询。 */
    suspend fun lookupNormalized(normalized: String): LookupResult {
        lookupRepository.recordLookup(normalized)
        val cards = ArrayList<LookupCard>()

        var exactId: Long? = null
        val exact = wordRepository.findWordBySpelling(normalized)
        if (exact != null) {
            exactId = exact.id
            cards.add(
                buildEcdictCard(
                    word = exact,
                    kind = LookupCardKind.ECDICT_EXACT,
                    sourceDetail = "主词典 · 精确匹配",
                ),
            )
        }

        val forms = wordRepository.findWordsByForm(normalized)
        for (word in forms) {
            if (word.id == exactId) continue
            cards.add(
                buildEcdictCard(
                    word = word,
                    kind = LookupCardKind.ECDICT_FORM,
                    sourceDetail = "主词典 · 词形还原（词形「$normalized」）",
                ),
            )
        }

        val extensionHits = lookupRepository.queryExtensionDicts(normalized)
        for (hit in extensionHits) {
            cards.add(buildExtensionCard(hit, normalized))
        }

        if (cards.isNotEmpty()) {
            return LookupResult(
                queryInput = normalized,
                normalizedQuery = normalized,
                cards = cards,
            )
        }

        val prefix = buildPrefixSuggestions(normalized)
        val similar = if (similarLimit > 0) {
            wordRepository.searchSimilar(normalized, similarMaxDistance, similarLimit)
                .map { LookupSuggestion(text = it.spelling, sourceLabel = SOURCE_ECDICT) }
        } else {
            emptyList()
        }
        return LookupResult(
            queryInput = normalized,
            normalizedQuery = normalized,
            cards = emptyList(),
            prefixSuggestions = prefix,
            similarWords = similar,
        )
    }

    private suspend fun buildEcdictCard(word: Word, kind: LookupCardKind, sourceDetail: String): LookupCard {
        val detail = wordRepository.getWordDetail(word.id)
        val key = when (kind) {
            LookupCardKind.ECDICT_EXACT -> "ecdict_exact_${word.id}"
            LookupCardKind.ECDICT_FORM -> "ecdict_form_${word.id}"
            LookupCardKind.EXTENSION -> "ecdict_${word.id}"
        }
        return LookupCard(
            key = key,
            kind = kind,
            sourceTitle = SOURCE_ECDICT,
            sourceDetail = sourceDetail,
            headword = word.spelling,
            phonetic = word.phonetic.trim().ifEmpty { null },
            partOfSpeech = formatPartOfSpeech(word.pos),
            translationLines = word.translationLines(),
            englishDefinition = word.definition.trim().ifEmpty { null },
            definition = null,
            matchedAlias = null,
            entryAliases = emptyList(),
            roots = detail?.roots.orEmpty(),
            relatedWords = detail?.relatedWords.orEmpty(),
            forms = detail?.forms.orEmpty(),
            wordId = word.id,
        )
    }

    private fun buildExtensionCard(hit: DictHit, normalizedQuery: String): LookupCard {
        val source = hit.source
        val entry = hit.entry
        val matchedAlias = if (entry.headwordLc != normalizedQuery) normalizedQuery else null
        return LookupCard(
            key = "ext_${source.id}_${entry.id}",
            kind = LookupCardKind.EXTENSION,
            sourceTitle = source.title,
            sourceDetail = "扩展词典",
            headword = entry.headword,
            phonetic = null,
            partOfSpeech = null,
            translationLines = emptyList(),
            englishDefinition = null,
            definition = DefinitionMarkupRenderer.render(entry.definition),
            matchedAlias = matchedAlias,
            entryAliases = entry.aliases,
            roots = emptyList(),
            relatedWords = emptyList(),
            forms = emptyList(),
            wordId = null,
        )
    }

    private suspend fun buildPrefixSuggestions(normalized: String): List<LookupSuggestion> {
        if (prefixLimit <= 0) return emptyList()
        val ecdictWords = wordRepository.searchByPrefix(normalized, prefixLimit)
        val extensionWords = if (extensionPrefixLimit > 0) {
            lookupRepository.queryExtensionPrefix(normalized, extensionPrefixLimit)
        } else {
            emptyList()
        }
        if (ecdictWords.isEmpty() && extensionWords.isEmpty()) return emptyList()

        class Entry(val text: String, val labels: MutableList<String> = mutableListOf())

        val merged = LinkedHashMap<String, Entry>()
        fun add(text: String, label: String) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return
            val key = trimmed.lowercase(Locale.ROOT)
            val entry = merged.getOrPut(key) { Entry(trimmed) }
            if (label !in entry.labels) entry.labels.add(label)
        }
        ecdictWords.forEach { add(it.spelling, SOURCE_ECDICT) }
        extensionWords.forEach { add(it, SOURCE_EXTENSION) }
        return merged.values.take(prefixLimit).map { entry ->
            LookupSuggestion(text = entry.text, sourceLabel = entry.labels.joinToString(" · "))
        }
    }

    companion object {
        const val DEFAULT_PREFIX_LIMIT: Int = 8
        const val DEFAULT_EXTENSION_PREFIX_LIMIT: Int = 8
        const val DEFAULT_SIMILAR_LIMIT: Int = 5
        const val DEFAULT_SIMILAR_MAX_DISTANCE: Int = 2
        const val SOURCE_ECDICT: String = "ECDICT"
        const val SOURCE_EXTENSION: String = "扩展词典"
    }
}
