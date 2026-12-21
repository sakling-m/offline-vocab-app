package com.personal.offlinevocab.feature.review.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.review.RatingSubmitResult
import com.personal.offlinevocab.feature.review.ReviewCardKind
import com.personal.offlinevocab.feature.review.ReviewEngine
import com.personal.offlinevocab.feature.review.ReviewRating
import com.personal.offlinevocab.feature.review.loadReviewDueWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 复习页 ViewModel（A09）。
 *
 * 数据流（v2.2 §5.3）：
 * 1. 进入/开始新一批时读取设置（语速、自动朗读、英文释义、dailyReviewLimit），
 *    通过 [loadReviewDueWords]（内部即 `studyRepository.getDueWords(settings.dailyReviewLimit)`）取到期词；
 *    到期边界、MASTERED 排除与排序完全由 A04 仓库负责，本类不拼接日期逻辑；
 * 2. 用 [ReviewEngine] 驱动队列：回想卡（显示答案后四档评价）→ 评价为模糊/忘记了在队尾追加拼写验证卡；
 *    每次评价立即 `applyReview` 逐词落库；验证卡只 `logReviewVerify`；标熟调用 `markMastered` 并移除该词；
 * 3. 全部完成后展示小结（[ReviewSummaryUi]）；无到期词时展示空态与已掌握单词面板；
 * 4. 已掌握单词（手动标熟/自动毕业）可点「恢复学习」调用 `resumeLearning`：该词重新到期，
 *    若当前在空态/小结则提示并可「开始复习/继续复习」重新加载到期词；
 * 5. 中途退出不回滚已评分词（逐词立即提交，蓝图 F4 口径）：[abandonSession] 只清理引擎状态并停止朗读。
 *
 * TTS：可用性只看 [SpeechPlayer.status] == [TtsStatus.READY]；语速取 settings.speechRate；
 * 回想卡展示时仅在 `autoPronounce && status == READY` 才自动朗读（验证卡不自动朗读，避免泄露拼写）。
 */
class ReviewViewModel(
    private val studyRepository: StudyRepository,
    private val bookRepository: BookRepository,
    private val settingsRepository: SettingsRepository,
    private val speechPlayer: SpeechPlayer,
    private val clock: AppClock = SystemAppClock(),
    private val wordRepository: WordRepository? = null,
) : ViewModel() {

    private val _ui = MutableStateFlow(
        ReviewUiState(ttsReady = speechPlayer.status.value == TtsStatus.READY),
    )
    val state: StateFlow<ReviewUiState> = _ui.asStateFlow()

    private var latestSettings: AppSettings = AppSettings.DEFAULTS
    private var engine: ReviewEngine? = null
    /** 同步防重入：评分、验证提交、标熟、恢复学习在挂起完成前不再接受新操作。 */
    private var actionInFlight: Boolean = false

    /** 本次会话标熟的词（当 wordRepository 为空且词不在当前词书时作为已掌握列表兜底）。 */
    private val sessionMastered = MutableStateFlow<Map<Long, MasteredWordUi>>(emptyMap())

    init {
        viewModelScope.launch {
            speechPlayer.status.collect { status ->
                _ui.update { it.copy(ttsReady = status == TtsStatus.READY) }
            }
        }
        viewModelScope.launch {
            settingsRepository.observeSettings().collect { settings ->
                latestSettings = settings
                speechPlayer.setRate(settings.speechRate)
                _ui.update {
                    it.copy(
                        autoPronounce = settings.autoPronounce,
                        showEnglishDefinition = settings.showEnglishDefinition,
                    )
                }
            }
        }
        viewModelScope.launch {
            studyRepository.observeDueCount().collect { count ->
                _ui.update { it.copy(dueCountNow = count) }
            }
        }
        viewModelScope.launch {
            studyRepository.observeTodayStat().collect { stat ->
                _ui.update {
                    it.copy(
                        todayReviewsDone = stat?.reviews ?: 0,
                        todayAgainCount = stat?.againCount ?: 0,
                    )
                }
            }
        }
        viewModelScope.launch {
            studyRepository.observeHomeOverview().collect { home ->
                _ui.update { it.copy(masteredTotalCount = home.masteredCount) }
            }
        }
        viewModelScope.launch {
            masteredFlow().collect { list ->
                _ui.update { it.copy(masteredWords = list) }
            }
        }
        loadReview()
    }

    // ---------------------------------------------------------------- 用户操作

    /** 点「显示答案」：展示释义并出现四档评价按钮。 */
    fun onRevealAnswer() {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        if (card.kind != ReviewCardKind.RECALL || card.answerRevealed) return
        val eng = engine ?: return
        if (!eng.revealAnswer()) return
        _ui.update { it.copy(card = it.card?.copy(answerRevealed = true)) }
    }

    /** 四档评价：认识=GOOD、模糊=HARD、忘记了=AGAIN、很简单=EASY；立即逐词 applyReview。 */
    fun onRate(rating: Rating) {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        if (card.kind != ReviewCardKind.RECALL || !card.answerRevealed) return
        val eng = engine ?: return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                when (val result = eng.submitRating(rating)) {
                    is RatingSubmitResult.Rated -> {
                        val outcome = result.outcome
                        if (outcome.resultState.isMastered) {
                            // 自动毕业阈值开启时 applyReview 可能将词置为 MASTERED（GRADUATED）。
                            sessionMastered.update { map ->
                                map + (outcome.wordId to MasteredWordUi(outcome.word, outcome.resultState))
                            }
                        }
                        publishNextCard(notice = null)
                    }
                    is RatingSubmitResult.SkippedMastered -> {
                        publishNextCard(notice = "「${card.word.spelling}」已掌握，已跳过")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                // 竞态：校验后、applyReview 前被外部标熟 → 仓库抛 IllegalStateException，安全跳过。
                val persisted = runCatching { studyRepository.getStudyState(card.word.id) }.getOrNull()
                if (persisted?.isMastered == true && eng.skipMasteredWord(card.word.id, persisted)) {
                    try {
                        publishNextCard(notice = "「${card.word.spelling}」已掌握，已跳过")
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (inner: Exception) {
                        actionInFlight = false
                        _ui.update { it.copy(submitting = false, notice = "提交失败：${inner.message ?: "未知错误"}") }
                    }
                } else {
                    actionInFlight = false
                    _ui.update { it.copy(submitting = false, notice = "提交失败：${e.message ?: "未知错误"}") }
                }
            } catch (e: Exception) {
                actionInFlight = false
                _ui.update { it.copy(submitting = false, notice = "提交失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
            }
        }
    }

    /** 验证卡拼写输入（受控）。 */
    fun onSpellingChange(value: String) {
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        if (card.kind != ReviewCardKind.VERIFY || card.verifyFeedback != null) return
        if (current.submitting) return
        _ui.update { it.copy(spellingInput = value) }
    }

    /** 提交验证卡拼写：SpellJudge 判定 → logReviewVerify（不改 FSRS 状态 / daily_stat），展示反馈。 */
    fun onVerifySubmit() {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        if (card.kind != ReviewCardKind.VERIFY || card.verifyFeedback != null) return
        val input = current.spellingInput
        if (input.isBlank()) return
        val eng = engine ?: return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val outcome = eng.submitVerify(input)
                val feedback = VerifyFeedbackUi(input = input, verdict = outcome.verdict, correct = outcome.correct)
                _ui.update { state ->
                    state.copy(
                        card = state.card?.copy(verifyFeedback = feedback),
                        spellingInput = input,
                        submitting = false,
                        progressReviewed = eng.reviewedCount,
                        progressTotal = eng.totalWords,
                        verifyDone = eng.verifyTotal,
                        verifyTotal = eng.totalVerifyCount,
                        notice = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(submitting = false, notice = "提交失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
            }
        }
    }

    /** 验证卡反馈后点「继续」：推进到下一张（下一张验证卡或结束）。 */
    fun onContinueAfterVerify() {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        if (card.kind != ReviewCardKind.VERIFY || card.verifyFeedback == null) return
        val eng = engine ?: return
        if (!eng.continueAfterVerify()) return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                publishNextCard(notice = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(submitting = false, notice = "加载失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
            }
        }
    }

    /** 手动点喇叭重听当前回想卡单词（仅 TTS READY 时提交给播放器；验证卡不朗读）。 */
    fun onSpeakCurrentWord() {
        if (speechPlayer.status.value != TtsStatus.READY) return
        val card = _ui.value.card ?: return
        if (card.kind != ReviewCardKind.RECALL) return
        if (card.word.spelling.isBlank()) return
        speechPlayer.speak(card.word.spelling)
    }

    /** 确认标熟当前卡片对应的单词：markMastered 并从队列（含未完成验证卡）移除。 */
    fun onMarkCurrentMastered() {
        if (actionInFlight) return
        val current = _ui.value
        if (current.mode != ReviewMode.SESSION) return
        val card = current.card ?: return
        val eng = engine ?: return
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val result = eng.markMastered(card.word.id)
                if (result == null) {
                    _ui.update { it.copy(submitting = false) }
                } else {
                    sessionMastered.update { map ->
                        map + (result.word.id to MasteredWordUi(result.word, result.state))
                    }
                    publishNextCard(notice = "已标熟「${result.word.spelling}」，已移出今日复习")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(submitting = false, notice = "标熟失败：${e.message ?: "未知错误"}") }
            } finally {
                actionInFlight = false
            }
        }
    }

    /** 已掌握单词「恢复学习」：resumeLearning → 该词重新到期（REVIEW / dueAt=now）。 */
    fun onResumeMastered(wordId: Long) {
        if (actionInFlight) return
        val item = _ui.value.masteredWords.firstOrNull { it.word.id == wordId }
        actionInFlight = true
        _ui.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                val resumed = studyRepository.resumeLearning(wordId)
                if (resumed != null) {
                    sessionMastered.update { it - wordId }
                    _ui.update { st ->
                        val summary = st.summary
                        st.copy(
                            notice = "已恢复学习：「${item?.word?.spelling ?: ""}」重新加入到期复习",
                            summary = summary?.copy(
                                masteredWords = summary.masteredWords.filterNot { m -> m.word.id == wordId },
                            ),
                        )
                    }
                    refreshDueAvailability()
                } else {
                    _ui.update { it.copy(notice = "恢复失败：该词当前不是已掌握状态") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(notice = "恢复失败：${e.message ?: "未知错误"}") }
            } finally {
                _ui.update { it.copy(submitting = false) }
                actionInFlight = false
            }
        }
    }

    /** 空态/小结/错误态重新加载到期词（如恢复学习后重新到期，或超出每日上限仍有到期词）。 */
    fun onStartNewBatch() {
        if (actionInFlight) return
        val mode = _ui.value.mode
        if (mode == ReviewMode.SESSION || mode == ReviewMode.LOADING) return
        loadReview()
    }

    /** 退出/销毁前清理：停止朗读并丢弃引擎（已评分词已逐词落库，不回滚）。 */
    fun abandonSession() {
        engine = null
        speechPlayer.stop()
    }

    override fun onCleared() {
        engine = null
        speechPlayer.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- 内部流程

    private fun loadReview() {
        engine = null
        _ui.update {
            it.copy(
                mode = ReviewMode.LOADING,
                card = null,
                summary = null,
                errorMessage = null,
                notice = null,
                spellingInput = "",
                submitting = false,
                canStartNewBatch = false,
            )
        }
        viewModelScope.launch {
            try {
                val settings = settingsRepository.getSettings()
                latestSettings = settings
                speechPlayer.setRate(settings.speechRate)
                _ui.update {
                    it.copy(
                        autoPronounce = settings.autoPronounce,
                        showEnglishDefinition = settings.showEnglishDefinition,
                    )
                }
                val due: List<DueWord> = loadReviewDueWords(studyRepository, settings)
                if (due.isEmpty()) {
                    _ui.update {
                        it.copy(
                            mode = ReviewMode.EMPTY,
                            card = null,
                            summary = null,
                            canStartNewBatch = false,
                            progressReviewed = 0,
                            progressTotal = 0,
                            verifyDone = 0,
                            verifyTotal = 0,
                            submitting = false,
                        )
                    }
                    return@launch
                }
                val newEngine = ReviewEngine(
                    dueWords = due,
                    studyRepository = studyRepository,
                    clock = clock,
                )
                engine = newEngine
                publishNextCard(notice = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engine = null
                _ui.update {
                    it.copy(
                        mode = ReviewMode.ERROR,
                        errorMessage = "加载复习内容失败：${e.message ?: "未知错误"}",
                        submitting = false,
                    )
                }
            }
        }
    }

    /**
     * 展示引擎当前卡片；若某词在排队期间已被外部标熟（持久化状态为 MASTERED），
     * 不展示也不调用 applyReview，直接跳过并继续下一张；队列耗尽则进入小结。
     */
    private suspend fun publishNextCard(notice: String?) {
        val eng = engine
        if (eng == null) {
            _ui.update { it.copy(mode = ReviewMode.LOADING, submitting = false) }
            return
        }
        while (true) {
            val item = eng.current
            if (item == null) {
                finishSession(eng, notice)
                return
            }
            val persisted = try {
                studyRepository.getStudyState(item.wordId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (persisted?.isMastered == true) {
                if (eng.skipMasteredWord(item.wordId, persisted)) {
                    continue
                }
            }
            val state = eng.currentState ?: item.dueWord.state
            val feedback = eng.verifyFeedbackOrNull?.let {
                VerifyFeedbackUi(input = it.input, verdict = it.verdict, correct = it.correct)
            }
            val card = ReviewCardUi(
                word = item.word,
                kind = item.kind,
                answerRevealed = eng.isAnswerRevealed,
                state = state,
                dotLevel = Proficiency.dotLevel(state),
                verifyOrdinal = item.verifyOrdinal,
                verifyFeedback = feedback,
            )
            _ui.update {
                it.copy(
                    mode = ReviewMode.SESSION,
                    card = card,
                    spellingInput = "",
                    submitting = false,
                    summary = null,
                    errorMessage = null,
                    notice = notice,
                    progressReviewed = eng.reviewedCount,
                    progressTotal = eng.totalWords,
                    verifyDone = eng.verifyTotal,
                    verifyTotal = eng.totalVerifyCount,
                    canStartNewBatch = false,
                )
            }
            if (item.kind == ReviewCardKind.RECALL &&
                latestSettings.autoPronounce &&
                speechPlayer.status.value == TtsStatus.READY &&
                item.word.spelling.isNotBlank()
            ) {
                speechPlayer.speak(item.word.spelling)
            }
            return
        }
    }

    private suspend fun finishSession(eng: ReviewEngine, notice: String?) {
        speechPlayer.stop()
        val s = eng.summary
        val verifyByWord = s.verifyOutcomes.associateBy { it.wordId }
        val masteredIds = s.masteredWords.map { it.word.id }.toSet()
        val words = s.outcomes.map { outcome ->
            ReviewSummaryWordUi(
                word = outcome.word,
                rating = outcome.rating,
                ratingLabel = reviewRatingLabel(outcome.rating),
                state = outcome.resultState,
                dotLevel = Proficiency.dotLevel(outcome.resultState),
                durationMs = outcome.durationMs,
                verify = verifyByWord[outcome.wordId],
                masteredInSession = outcome.wordId in masteredIds,
            )
        }
        val hasMoreDue = runCatching { studyRepository.getDueWords(1).isNotEmpty() }.getOrDefault(false)
        val masteredUi = s.masteredWords.map { MasteredWordUi(it.word, it.state) }
        val summary = ReviewSummaryUi(
            totalWords = s.totalWords,
            reviewedCount = s.reviewedCount,
            masteredCount = s.masteredCount,
            manualMasteredCount = s.manualMasteredCount,
            graduatedCount = s.graduatedCount,
            verifyTotal = s.verifyTotal,
            verifyCorrect = s.verifyCorrect,
            verifyWrong = s.verifyWrong,
            skippedMasteredCount = s.skippedMasteredCount,
            durationMs = s.durationMs,
            words = words,
            masteredWords = masteredUi,
            hasMoreDue = hasMoreDue,
            nextHint = nextHint(hasMoreDue, s.skippedMasteredCount),
        )
        engine = null
        _ui.update {
            it.copy(
                mode = ReviewMode.SUMMARY,
                card = null,
                summary = summary,
                spellingInput = "",
                submitting = false,
                notice = notice,
                progressReviewed = s.reviewedCount,
                progressTotal = s.totalWords,
                verifyDone = s.verifyTotal,
                verifyTotal = s.verifyTotal,
                canStartNewBatch = hasMoreDue,
            )
        }
    }

    private suspend fun refreshDueAvailability() {
        val hasDue = runCatching { studyRepository.getDueWords(1).isNotEmpty() }.getOrDefault(false)
        _ui.update { st ->
            when (st.mode) {
                ReviewMode.EMPTY -> st.copy(canStartNewBatch = hasDue)
                ReviewMode.SUMMARY -> st.copy(
                    canStartNewBatch = hasDue,
                    summary = st.summary?.copy(
                        hasMoreDue = hasDue,
                        nextHint = nextHint(hasDue, st.summary.skippedMasteredCount),
                    ),
                )
                else -> st
            }
        }
    }

    private fun nextHint(hasMoreDue: Boolean, skippedMastered: Int): String? = when {
        hasMoreDue -> "今日仍有到期单词，可继续复习"
        skippedMastered > 0 -> "已跳过 $skippedMastered 个已掌握单词"
        else -> null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun masteredFlow() = if (wordRepository != null) {
        wordRepository.observeWordList(WordListQuery(filter = WordFilter.MASTERED))
            .map { list ->
                list.mapNotNull { item ->
                    val state = item.studyState
                    if (state != null && state.isMastered) MasteredWordUi(item.word, state) else null
                }
            }
    } else {
        val fromActiveBook = bookRepository.observeActiveBook().flatMapLatest { plan ->
            if (plan == null) {
                flowOf(emptyList())
            } else {
                bookRepository.observeBookWords(plan.book.id, plan.unitRange)
                    .map { items ->
                        items.mapNotNull { bw ->
                            val state = bw.studyState
                            if (state != null && state.isMastered) MasteredWordUi(bw.word, state) else null
                        }
                    }
            }
        }
        combine(fromActiveBook, sessionMastered) { fromBook, session ->
            val merged = LinkedHashMap<Long, MasteredWordUi>()
            fromBook.forEach { merged[it.word.id] = it }
            session.forEach { (id, item) ->
                val existing = merged[id]
                if (existing == null || existing.state.status != CardStatus.MASTERED) {
                    merged[id] = item
                }
            }
            merged.values.toList()
        }
    }

}
