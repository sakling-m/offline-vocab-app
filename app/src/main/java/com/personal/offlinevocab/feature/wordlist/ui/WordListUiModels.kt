package com.personal.offlinevocab.feature.wordlist.ui

import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.feature.wordlist.domain.ListenPhase
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder
import com.personal.offlinevocab.feature.wordlist.domain.SpellRecord
import com.personal.offlinevocab.feature.wordlist.domain.SpellStats

/** 词表页/筛选页通用加载阶段。 */
enum class WordListLoadMode {
    LOADING,
    CONTENT,
    EMPTY,
    ERROR,
}

/** 浏览模式 UI 状态（A13）。 */
data class BrowseUiState(
    val scope: WordListScope,
    val loadMode: WordListLoadMode = WordListLoadMode.LOADING,
    val rows: List<WordListItem> = emptyList(),
    val totalCount: Int = 0,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val showEnglishDefinition: Boolean = false,
    val submitting: Boolean = false,
    val notice: String? = null,
    val errorMessage: String? = null,
) {
    val loadedCount: Int get() = rows.size
}

/** 筛选模式 UI 状态（A13）。 */
data class FilterUiState(
    val scope: WordListScope,
    val filter: WordFilter = WordFilter.ALL,
    val loadMode: WordListLoadMode = WordListLoadMode.LOADING,
    val rows: List<WordListItem> = emptyList(),
    val totalCount: Int = 0,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val showEnglishDefinition: Boolean = false,
    /** 词书范围下，词书计划当前配置的单元范围（null = 未设置/整本）。 */
    val bookUnitRange: UnitRange? = null,
    /** 是否启用词书单元范围筛选（仅词书范围有效；默认关闭 = 整本书）。 */
    val useUnitRange: Boolean = false,
    val errorMessage: String? = null,
) {
    val loadedCount: Int get() = rows.size
}

/** 听音模式 UI 状态（A13）。 */
data class ListenUiState(
    val scope: WordListScope,
    val loadMode: WordListLoadMode = WordListLoadMode.LOADING,
    val phase: ListenPhase = ListenPhase.IDLE,
    val currentWord: Word? = null,
    /** 当前词在本次播放序列中的位置（1-based；无词为 0）。 */
    val position: Int = 0,
    val total: Int = 0,
    val round: Int = 1,
    val playOrder: PlayOrder = PlayOrder.SEQUENTIAL,
    val intervalSeconds: Int = 2,
    val keepScreenOn: Boolean = true,
    val showEnglishDefinition: Boolean = false,
    val ttsReady: Boolean = false,
    val ttsStatus: TtsStatus = TtsStatus.INITIALIZING,
    val degradedMessage: String? = null,
    val notice: String? = null,
    val errorMessage: String? = null,
) {
    val hasWords: Boolean get() = total > 0
    val canControlPlayback: Boolean get() = loadMode == WordListLoadMode.CONTENT && ttsReady && total > 0
}

/** 拼写练习阶段。 */
enum class SpellPhase {
    LOADING,
    EMPTY,
    ERROR,
    PRACTICE,
    RESULT,
}

/** 拼写练习 UI 状态（A13；只做练习，不写学习状态/复习日志）。 */
data class SpellUiState(
    val scope: WordListScope,
    val phase: SpellPhase = SpellPhase.LOADING,
    val total: Int = 0,
    val index: Int = 0,
    val currentWord: Word? = null,
    val input: String = "",
    val verdict: SpellVerdict? = null,
    val records: List<SpellRecord> = emptyList(),
    val stats: SpellStats = SpellStats(0, 0, 0, 0, 0),
    val randomOrder: Boolean = false,
    val errorMessage: String? = null,
) {
    val isLastWord: Boolean get() = total > 0 && index >= total - 1
}
