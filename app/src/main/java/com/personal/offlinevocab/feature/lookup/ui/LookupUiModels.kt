package com.personal.offlinevocab.feature.lookup.ui

import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.RelatedWord
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordRoot
import com.personal.offlinevocab.feature.lookup.data.TextEncoding
import com.personal.offlinevocab.feature.lookup.domain.DictionaryImportOutcomeUi
import com.personal.offlinevocab.feature.lookup.domain.DictionaryImportPreviewUi
import com.personal.offlinevocab.feature.lookup.domain.LookupCardKind
import com.personal.offlinevocab.feature.lookup.domain.RenderedDefinition

// ---------- 查词页 ----------

/** 结果卡片 UI 模型（由 domain [com.personal.offlinevocab.feature.lookup.domain.LookupCard] + 生词本状态映射）。 */
data class LookupCardUi(
    val key: String,
    val kind: LookupCardKind,
    val sourceTitle: String,
    val sourceDetail: String?,
    val headword: String,
    val phonetic: String?,
    val partOfSpeech: String?,
    val translationLines: List<String>,
    val englishDefinition: String?,
    val definition: RenderedDefinition?,
    val matchedAlias: String?,
    val entryAliases: List<String>,
    val roots: List<WordRoot>,
    val relatedWords: List<RelatedWord>,
    val forms: List<WordForm>,
    val wordId: Long?,
    val inNotebook: Boolean = false,
) {
    val isExtension: Boolean get() = kind == LookupCardKind.EXTENSION
    val supportsWordActions: Boolean get() = wordId != null
}

data class LookupSuggestionUi(
    val text: String,
    val sourceLabel: String,
)

data class LookupHistoryRowUi(
    val query: String,
    val timeLabel: String,
)

data class LookupFavoriteRowUi(
    val query: String,
    val timeLabel: String,
)

/** 查词页完整 UI 状态。 */
data class LookupUiState(
    val queryInput: String = "",
    val searchedQuery: String? = null,
    val hasSearched: Boolean = false,
    /** 输入校验失败提示（空/过长/非单词）。 */
    val queryError: String? = null,
    val searching: Boolean = false,
    /** 查询执行异常提示。 */
    val resultError: String? = null,
    val cards: List<LookupCardUi> = emptyList(),
    val prefixSuggestions: List<LookupSuggestionUi> = emptyList(),
    val similarWords: List<LookupSuggestionUi> = emptyList(),
    val history: List<LookupHistoryRowUi> = emptyList(),
    val favorites: List<LookupFavoriteRowUi> = emptyList(),
    val isFavorite: Boolean = false,
    val ttsStatus: TtsStatus = TtsStatus.INITIALIZING,
    val notice: String? = null,
    val confirmingClearHistory: Boolean = false,
    val noteEditorCardKey: String? = null,
    val noteDraft: String = "",
    val noteError: String? = null,
) {
    val ttsReady: Boolean get() = ttsStatus == TtsStatus.READY
    val ttsUnavailable: Boolean get() = ttsStatus == TtsStatus.UNAVAILABLE
    val showGuide: Boolean get() = !hasSearched && !searching && queryError == null
    val showNoResult: Boolean
        get() = hasSearched && !searching && queryError == null && resultError == null && cards.isEmpty()
    val hasAnySuggestion: Boolean get() = prefixSuggestions.isNotEmpty() || similarWords.isNotEmpty()
}

// ---------- 词典管理页 ----------

enum class DictionaryListMode {
    LOADING,
    CONTENT,
    EMPTY,
    ERROR,
}

data class DictionaryRowUi(
    val id: Long,
    val title: String,
    val author: String,
    val description: String,
    val copyright: String,
    val entryCount: Int,
    val enabled: Boolean,
    val sortOrder: Int,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
)

data class DictionaryManagementUiState(
    val mode: DictionaryListMode = DictionaryListMode.LOADING,
    val rows: List<DictionaryRowUi> = emptyList(),
    val totalSourceCount: Int = 0,
    val enabledSourceCount: Int = 0,
    val totalEntryCount: Int = 0,
    val pendingDelete: DictionaryRowUi? = null,
    val notice: String? = null,
    val busy: Boolean = false,
    val errorMessage: String? = null,
)

// ---------- 词典导入页 ----------

enum class DictionaryImportPhase {
    IDLE,
    LOADING,
    PREVIEW,
    IMPORTING,
    OUTCOME,
}

/** 导入页手动编码选项（对应 A11a `forcedEncoding`；AUTO 表示按 BOM/启发式自动检测）。 */
enum class LookupImportEncodingOption(val label: String, val forcedEncoding: TextEncoding?) {
    AUTO("自动", null),
    UTF_8("UTF-8", TextEncoding.UTF_8),
    UTF_16_LE("UTF-16 LE", TextEncoding.UTF_16_LE),
    UTF_16_BE("UTF-16 BE", TextEncoding.UTF_16_BE);

    val testTag: String
        get() = when (this) {
            AUTO -> LookupTags.IMPORT_ENCODING_AUTO
            UTF_8 -> LookupTags.IMPORT_ENCODING_UTF8
            UTF_16_LE -> LookupTags.IMPORT_ENCODING_UTF16LE
            UTF_16_BE -> LookupTags.IMPORT_ENCODING_UTF16BE
        }

    companion object {
        fun fromForcedEncoding(encoding: TextEncoding?): LookupImportEncodingOption =
            entries.firstOrNull { it.forcedEncoding == encoding } ?: AUTO
    }
}

data class DictionaryImportUiState(
    val phase: DictionaryImportPhase = DictionaryImportPhase.IDLE,
    val documentName: String? = null,
    val forcedEncoding: TextEncoding? = null,
    val duplicatePolicy: DuplicateDictPolicy = DuplicateDictPolicy.SKIP,
    val preview: DictionaryImportPreviewUi? = null,
    val outcome: DictionaryImportOutcomeUi? = null,
    val errorMessage: String? = null,
    val hasBytes: Boolean = false,
) {
    val busy: Boolean
        get() = phase == DictionaryImportPhase.LOADING || phase == DictionaryImportPhase.IMPORTING
}
