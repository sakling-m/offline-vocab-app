package com.personal.offlinevocab.feature.lookup.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.lookup.domain.LocalLookupService
import com.personal.offlinevocab.feature.lookup.domain.LookupCard
import com.personal.offlinevocab.feature.lookup.domain.LookupQueryInput
import com.personal.offlinevocab.feature.lookup.domain.LookupQueryNormalizer
import com.personal.offlinevocab.feature.lookup.domain.LookupResult
import com.personal.offlinevocab.feature.lookup.domain.formatLookupTimeLabel
import com.personal.offlinevocab.feature.word.NOTE_BLANK_ERROR
import com.personal.offlinevocab.feature.word.NoteActionResult
import com.personal.offlinevocab.feature.word.WordActions
import com.personal.offlinevocab.feature.word.validateNoteContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A11b 本地查词中心 ViewModel（离线；不联网）。
 *
 * - 查询编排：委托 [LocalLookupService]（规范化 → ECDICT 精确 → ECDICT 词形还原 → 扩展词典 →
 *   无命中时的前缀建议/拼写相近）；所有仓库/查询调用在注入的 [ioDispatcher] 上执行，不在主线程/重组中执行；
 * - 历史/收藏：`LookupRepository.recordLookup` 由 [LocalLookupService] 在查询时记录；
 *   收藏使用 `toggleFavorite` / `removeFavorite` / `observeFavorites` / `observeIsFavorite`；
 * - 结果操作：加入/移出生词本、写笔记复用 A10 [WordActions]（仅 Repository 接口）与 [validateNoteContent]；
 *   发音使用注入 [SpeechPlayer]（可用性只看 `status == READY`，语速读 [SettingsRepository] 设置）；
 * - 时间文案按注入 [AppClock] 的时区与当前时刻格式化；
 * - 扩展词典词条未收录于内置 ECDICT 词表（无 wordId），因此不支持加入生词本/写笔记（UI 明确提示）；
 *   发音、历史、收藏仍可用。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LookupViewModel(
    private val wordRepository: WordRepository,
    private val lookupRepository: LookupRepository,
    private val notebookRepository: NotebookRepository,
    studyRepository: StudyRepository,
    private val settingsRepository: SettingsRepository,
    private val speechPlayer: SpeechPlayer,
    private val clock: AppClock = SystemAppClock(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialQuery: String? = null,
) : ViewModel() {

    private val actions = WordActions(notebookRepository, studyRepository)
    private val lookupService = LocalLookupService(wordRepository, lookupRepository)

    private val _ui = MutableStateFlow(LookupUiState(ttsStatus = speechPlayer.status.value))
    val state: StateFlow<LookupUiState> = _ui.asStateFlow()

    private val searchedQueryFlow = MutableStateFlow<String?>(null)
    private var currentCards: List<LookupCard> = emptyList()
    private var notebookIds: Set<Long> = emptySet()
    private var favoriteQueries: Set<String> = emptySet()
    private var searchSequence: Long = 0L
    private var actionInFlight: Boolean = false

    init {
        viewModelScope.launch {
            speechPlayer.status.collect { status ->
                _ui.update { it.copy(ttsStatus = status) }
            }
        }
        viewModelScope.launch {
            settingsRepository.observeSettings()
                .catch { /* 设置读取失败不影响查词 */ }
                .collect { settings -> speechPlayer.setRate(settings.speechRate) }
        }
        viewModelScope.launch {
            lookupRepository.observeHistory(HISTORY_LIMIT)
                .catch { }
                .collect { items ->
                    _ui.update { state ->
                        state.copy(history = mapHistory(items, clock.now(), clock.zoneId()))
                    }
                }
        }
        viewModelScope.launch {
            lookupRepository.observeFavorites()
                .catch { }
                .collect { items ->
                    favoriteQueries = items.map { it.query }.toSet()
                    _ui.update { state ->
                        val mapped = mapFavorites(items, clock.now(), clock.zoneId())
                        state.copy(
                            favorites = mapped,
                            isFavorite = state.searchedQuery != null && state.searchedQuery in favoriteQueries,
                        )
                    }
                }
        }
        viewModelScope.launch {
            searchedQueryFlow.flatMapLatest { query ->
                if (query.isNullOrBlank()) {
                    flowOf(false)
                } else {
                    lookupRepository.observeIsFavorite(query).catch { emit(false) }
                }
            }.collect { favorite ->
                _ui.update { it.copy(isFavorite = favorite) }
            }
        }
        viewModelScope.launch {
            notebookRepository.observeNotebook()
                .catch { }
                .collect { entries ->
                    notebookIds = entries.map { it.word.id }.toSet()
                    rebuildCards()
                }
        }
        if (!initialQuery.isNullOrBlank()) {
            submitQuery(initialQuery)
        }
    }

    private fun mapHistory(items: List<LookupHistoryItem>, nowMs: Long, zone: java.time.ZoneId): List<LookupHistoryRowUi> =
        items.map { item ->
            LookupHistoryRowUi(item.query, formatLookupTimeLabel(item.lookedAt, nowMs, zone))
        }

    private fun mapFavorites(items: List<LookupFavorite>, nowMs: Long, zone: java.time.ZoneId): List<LookupFavoriteRowUi> =
        items.map { item ->
            LookupFavoriteRowUi(item.query, formatLookupTimeLabel(item.addedAt, nowMs, zone))
        }

    // ---------- 查询 ----------

    fun onQueryChange(value: String) {
        _ui.update { it.copy(queryInput = value, queryError = null) }
    }

    fun onSearch() {
        submitQuery(_ui.value.queryInput)
    }

    /** 点击历史/收藏/建议/结果词条统一触发一次新查询。 */
    fun onQueryClick(query: String) {
        _ui.update { it.copy(queryInput = query) }
        submitQuery(query)
    }

    fun submitQuery(raw: String) {
        when (val input = LookupQueryNormalizer.parse(raw)) {
            is LookupQueryInput.Invalid -> {
                searchSequence++
                currentCards = emptyList()
                searchedQueryFlow.value = null
                _ui.update {
                    it.copy(
                        queryInput = raw.trim(),
                        searchedQuery = null,
                        hasSearched = false,
                        searching = false,
                        queryError = input.message,
                        resultError = null,
                        cards = emptyList(),
                        prefixSuggestions = emptyList(),
                        similarWords = emptyList(),
                        isFavorite = false,
                        notice = null,
                        confirmingClearHistory = false,
                        noteEditorCardKey = null,
                        noteDraft = "",
                        noteError = null,
                    )
                }
            }

            is LookupQueryInput.Valid -> {
                val normalized = input.normalized
                val sequence = ++searchSequence
                _ui.update {
                    it.copy(
                        queryInput = normalized,
                        searching = true,
                        hasSearched = false,
                        queryError = null,
                        resultError = null,
                        cards = emptyList(),
                        prefixSuggestions = emptyList(),
                        similarWords = emptyList(),
                        notice = null,
                        confirmingClearHistory = false,
                        noteEditorCardKey = null,
                        noteDraft = "",
                        noteError = null,
                    )
                }
                viewModelScope.launch {
                    try {
                        val result: LookupResult = withContext(ioDispatcher) {
                            lookupService.lookupNormalized(normalized)
                        }
                        if (sequence != searchSequence) return@launch
                        currentCards = result.cards
                        searchedQueryFlow.value = normalized
                        _ui.update { state ->
                            state.copy(
                                queryInput = normalized,
                                searching = false,
                                hasSearched = true,
                                searchedQuery = normalized,
                                resultError = null,
                                cards = buildCards(result.cards, notebookIds),
                                prefixSuggestions = result.prefixSuggestions.map { LookupSuggestionUi(it.text, it.sourceLabel) },
                                similarWords = result.similarWords.map { LookupSuggestionUi(it.text, it.sourceLabel) },
                                isFavorite = normalized in favoriteQueries,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (sequence != searchSequence) return@launch
                        currentCards = emptyList()
                        searchedQueryFlow.value = null
                        _ui.update { state ->
                            state.copy(
                                searching = false,
                                hasSearched = true,
                                searchedQuery = normalized,
                                cards = emptyList(),
                                prefixSuggestions = emptyList(),
                                similarWords = emptyList(),
                                resultError = "查询失败：${e.message ?: "未知错误"}",
                            )
                        }
                    }
                }
            }
        }
    }

    private fun buildCards(cards: List<LookupCard>, inNotebookIds: Set<Long>): List<LookupCardUi> =
        cards.map { card ->
            LookupCardUi(
                key = card.key,
                kind = card.kind,
                sourceTitle = card.sourceTitle,
                sourceDetail = card.sourceDetail,
                headword = card.headword,
                phonetic = card.phonetic,
                partOfSpeech = card.partOfSpeech,
                translationLines = card.translationLines,
                englishDefinition = card.englishDefinition,
                definition = card.definition,
                matchedAlias = card.matchedAlias,
                entryAliases = card.entryAliases,
                roots = card.roots,
                relatedWords = card.relatedWords,
                forms = card.forms,
                wordId = card.wordId,
                inNotebook = card.wordId != null && card.wordId in inNotebookIds,
            )
        }

    private fun rebuildCards() {
        val cards = currentCards
        _ui.update { state ->
            state.copy(cards = buildCards(cards, notebookIds))
        }
    }

    // ---------- 收藏 / 历史 ----------

    fun onToggleFavorite() {
        val query = _ui.value.searchedQuery ?: return
        runAction {
            val nowFavorite = withContext(ioDispatcher) { lookupRepository.toggleFavorite(query) }
            _ui.update { state ->
                state.copy(
                    isFavorite = nowFavorite,
                    notice = if (nowFavorite) "已收藏「$query」" else "已取消收藏「$query」",
                )
            }
        }
    }

    fun onRemoveFavorite(query: String) {
        runAction {
            val removed = withContext(ioDispatcher) { lookupRepository.removeFavorite(query) }
            if (removed) {
                _ui.update { state ->
                    state.copy(
                        notice = "已取消收藏「$query」",
                        isFavorite = if (state.searchedQuery == query) false else state.isFavorite,
                    )
                }
            }
        }
    }

    fun onDeleteHistory(query: String) {
        runAction {
            withContext(ioDispatcher) { lookupRepository.deleteHistory(query) }
            _ui.update { it.copy(notice = "已删除历史「$query」") }
        }
    }

    fun onRequestClearHistory() {
        if (actionInFlight) return
        if (_ui.value.history.isEmpty()) return
        _ui.update { it.copy(confirmingClearHistory = true, notice = null) }
    }

    fun onCancelClearHistory() {
        _ui.update { it.copy(confirmingClearHistory = false) }
    }

    fun onConfirmClearHistory() {
        runAction {
            withContext(ioDispatcher) { lookupRepository.clearHistory() }
            _ui.update { it.copy(confirmingClearHistory = false, notice = "已清空查词历史") }
        }
    }

    // ---------- 结果操作：生词本 / 笔记 / 发音 ----------

    fun onToggleNotebook(cardKey: String) {
        val card = _ui.value.cards.firstOrNull { it.key == cardKey } ?: return
        val wordId = card.wordId ?: return
        runAction {
            val inNotebook = withContext(ioDispatcher) { actions.toggleNotebook(wordId) }
            _ui.update { state ->
                state.copy(
                    notice = if (inNotebook) {
                        "已加入生词本「${card.headword}」"
                    } else {
                        "已移出生词本「${card.headword}」"
                    },
                )
            }
        }
    }

    fun onOpenNoteEditor(cardKey: String) {
        val card = _ui.value.cards.firstOrNull { it.key == cardKey } ?: return
        if (card.wordId == null) return
        _ui.update {
            it.copy(noteEditorCardKey = cardKey, noteDraft = "", noteError = null, notice = null)
        }
    }

    fun onNoteDraftChange(value: String) {
        _ui.update { it.copy(noteDraft = value, noteError = null) }
    }

    fun onCancelNoteEditor() {
        _ui.update { it.copy(noteEditorCardKey = null, noteDraft = "", noteError = null) }
    }

    fun onSaveNote(cardKey: String) {
        val card = _ui.value.cards.firstOrNull { it.key == cardKey } ?: return
        val wordId = card.wordId ?: return
        val draft = _ui.value.noteDraft
        val validationError = validateNoteContent(draft)
        if (validationError != null) {
            _ui.update { it.copy(noteError = validationError) }
            return
        }
        runAction {
            when (val result = withContext(ioDispatcher) { actions.addNote(wordId, draft) }) {
                is NoteActionResult.Saved -> _ui.update {
                    it.copy(
                        noteEditorCardKey = null,
                        noteDraft = "",
                        noteError = null,
                        notice = "笔记已保存（${card.headword}）",
                    )
                }

                NoteActionResult.BlankContent -> _ui.update { it.copy(noteError = NOTE_BLANK_ERROR) }

                NoteActionResult.NotFound -> _ui.update { it.copy(noteError = "保存失败：单词不存在") }
            }
        }
    }

    fun onSpeak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (_ui.value.ttsStatus != TtsStatus.READY) {
            _ui.update { it.copy(notice = "当前设备 TTS 不可用，无法发音") }
            return
        }
        val started = speechPlayer.speak(trimmed, interrupt = true)
        if (!started) {
            _ui.update { it.copy(notice = "发音失败，请稍后重试") }
        }
    }

    fun onLeave() {
        speechPlayer.stop()
    }

    override fun onCleared() {
        speechPlayer.stop()
        super.onCleared()
    }

    private fun runAction(block: suspend () -> Unit) {
        if (actionInFlight) return
        actionInFlight = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "操作失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
            }
        }
    }

    companion object {
        const val HISTORY_LIMIT: Int = 50
    }
}
