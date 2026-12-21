package com.personal.offlinevocab.feature.learn.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionAnswer
import com.personal.offlinevocab.core.model.SessionConfig
import com.personal.offlinevocab.core.model.SessionTask
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.learn.SessionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 新词学习页 ViewModel（A08）。
 *
 * 数据流（与 A07 [com.personal.offlinevocab.feature.library.LearningEntryContract] 约定一致）：
 * 1. 进入/下一组时通过 [BookRepository.getActiveBookPlan] 读取当前词书（由 A07 在点「开始学习」前写入）；
 * 2. 计算今日剩余新词额度 = dailyNew - countTodayLearnedNew()；额度为 0 → 空态「今日新词已完成」；
 * 3. 通过 [StudyRepository.getNextNewWords] 取下一批新词（已遵守 cursor 与 unitRange）：
 *    取最多 [CANDIDATE_FETCH_LIMIT] 个词，其中前 min(groupSize=4, 今日剩余额度, 可取词数) 个为「本组」，
 *    其余词与当前词书词表一起作为 [SessionEngine] 的干扰项候选池；
 * 4. 每组一个 [SessionEngine]；组末（全部单词出队）通过 [StudyRepository.commitLearnSession] 单事务结算，
 *    并把 [LearnSummaryUi] 作为组末小结展示；可继续时由用户点「下一组」再学下一组；
 * 5. 中途退出：不调用 commitLearnSession，本组不落库。
 *
 * TTS：可用性一律以 [SpeechPlayer.status] == [TtsStatus.READY] 判断（不看 speak() 返回值）；
 * 不可用时 SessionConfig.ttsAvailable = false，LISTEN_CHOICE 自动替换为 SPELL_HINT；语速取设置 speechRate。
 */
class LearnViewModel(
    private val bookRepository: BookRepository,
    private val studyRepository: StudyRepository,
    private val settingsRepository: SettingsRepository,
    private val speechPlayer: SpeechPlayer,
    private val clock: AppClock = SystemAppClock(),
    private val randomSource: RandomSource = SeededRandomSource(clock.now()),
) : ViewModel() {

    private val _ui = MutableStateFlow(
        LearnUiState(ttsReady = speechPlayer.status.value == TtsStatus.READY),
    )
    val state: StateFlow<LearnUiState> = _ui.asStateFlow()

    private var latestSettings: AppSettings = AppSettings.DEFAULTS
    private var engine: SessionEngine? = null
    private var groupBookId: Long? = null
    private var groupWords: List<Word> = emptyList()
    private var groupOrdinal: Int = 0
    private var groupStartMs: Long = 0L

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
                _ui.update { it.copy(autoPronounce = settings.autoPronounce) }
            }
        }
        loadGroup()
    }

    // ---------------------------------------------------------------- 作答交互

    /** INTRO 自评：认识=GOOD、模糊=HARD、忘记了=AGAIN。 */
    fun onSelfRating(rating: Rating) {
        submitAnswer(SessionAnswer.SelfRating(rating))
    }

    /** INTRO「看答案」：按「忘记了」(AGAIN) 处理。 */
    fun onRevealAnswer() {
        submitAnswer(SessionAnswer.SelfRating(Rating.AGAIN, revealed = true))
    }

    /** CHOICE_MEANING / LISTEN_CHOICE 选择选项。 */
    fun onSelectOption(optionId: String) {
        submitAnswer(SessionAnswer.Choice(optionId))
    }

    /** SPELL / SPELL_HINT 输入变化（受控）。 */
    fun onSpellingChange(value: String) {
        val current = _ui.value
        if (current.mode != LearnMode.SESSION || current.feedback != null) return
        _ui.update { it.copy(spellingInput = value) }
    }

    /** SPELL / SPELL_HINT 提交拼写（空白输入忽略）。 */
    fun onSpellingSubmit() {
        val current = _ui.value
        if (current.mode != LearnMode.SESSION || current.feedback != null) return
        if (current.spellingInput.isBlank()) return
        submitAnswer(SessionAnswer.Spelling(current.spellingInput))
    }

    /** 反馈面板「继续」：推进到下一题；本组最后一题结束后进入单事务结算。 */
    fun onContinue() {
        val current = _ui.value
        if (current.mode != LearnMode.SESSION || current.feedback == null) return
        val eng = engine ?: return
        val next = eng.currentTask
        if (next == null) {
            finishGroup()
        } else {
            publishTask(eng, next)
        }
    }

    /** 手动点喇叭重听当前单词（仅 TTS READY 时提交给播放器）。 */
    fun onSpeakCurrentWord() {
        if (speechPlayer.status.value != TtsStatus.READY) return
        val task = _ui.value.task?.task ?: return
        if (task.word.spelling.isBlank()) return
        speechPlayer.speak(task.word.spelling)
    }

    /** 组末小结「下一组」。 */
    fun onNextGroup() {
        val current = _ui.value
        if (current.mode != LearnMode.SUMMARY) return
        if (current.summary?.canNextGroup != true) return
        loadGroup()
    }

    /** 退出/销毁前清理：丢弃未结算的本组会话并停止朗读（不写任何学习数据）。 */
    fun abandonSession() {
        engine = null
        groupWords = emptyList()
        speechPlayer.stop()
    }

    override fun onCleared() {
        engine = null
        groupWords = emptyList()
        speechPlayer.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- 内部流程

    private fun submitAnswer(answer: SessionAnswer) {
        val current = _ui.value
        if (current.mode != LearnMode.SESSION || current.feedback != null) return
        val eng = engine ?: return
        val feedback = try {
            eng.submit(answer)
        } catch (_: IllegalArgumentException) {
            return
        }
        _ui.update { state ->
            state.copy(
                feedback = feedback,
                selectedOptionId = (answer as? SessionAnswer.Choice)?.optionId,
                task = state.task?.copy(groupFinished = eng.finishedCount),
            )
        }
    }

    private fun loadGroup() {
        _ui.update {
            LearnUiState(
                mode = LearnMode.LOADING,
                bookId = it.bookId,
                bookName = it.bookName,
                ttsReady = speechPlayer.status.value == TtsStatus.READY,
                autoPronounce = latestSettings.autoPronounce,
            )
        }
        viewModelScope.launch {
            try {
                loadGroupInternal()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engine = null
                _ui.update {
                    it.copy(mode = LearnMode.ERROR, errorMessage = "加载失败：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    private suspend fun loadGroupInternal() {
        val plan = bookRepository.getActiveBookPlan()
        if (plan == null) {
            _ui.update {
                it.copy(
                    mode = LearnMode.EMPTY,
                    empty = LearnEmptyUi(
                        reason = LearnEmptyReason.NO_ACTIVE_BOOK,
                        title = "尚未选择词书",
                        message = "还没有当前词书。请先在「词书」页选择一本词书，再开始学习新词。",
                    ),
                )
            }
            return
        }
        val book = plan.book
        _ui.update { it.copy(bookId = book.id, bookName = book.name) }

        val settings = settingsRepository.getSettings()
        latestSettings = settings
        speechPlayer.setRate(settings.speechRate)

        val todayLearned = studyRepository.countTodayLearnedNew()
        val remainingQuota = (settings.dailyNew - todayLearned).coerceAtLeast(0)
        if (remainingQuota <= 0) {
            _ui.update {
                it.copy(
                    mode = LearnMode.EMPTY,
                    empty = LearnEmptyUi(
                        reason = LearnEmptyReason.DAILY_GOAL_REACHED,
                        title = "今日新词已完成",
                        message = "今日已学 $todayLearned / ${settings.dailyNew} 个新词，明天再来，或先复习已学单词。",
                    ),
                )
            }
            return
        }

        val fresh = studyRepository.getNextNewWords(book.id, CANDIDATE_FETCH_LIMIT)
        if (fresh.isEmpty()) {
            _ui.update { it.copy(mode = LearnMode.EMPTY, empty = buildNoNewWordsEmpty(plan)) }
            return
        }

        val groupSize = minOf(SessionEngine.GROUP_SIZE, remainingQuota, fresh.size)
        val words = fresh.take(groupSize)
        val extraNew = fresh.drop(groupSize)
        val bookCandidates = runCatching {
            bookRepository.getBookWords(book.id, plan.unitRange, limit = CANDIDATE_BOOK_WORDS_LIMIT, offset = 0)
                .map { it.word }
        }.getOrDefault(emptyList())
        val pool = (extraNew + bookCandidates).distinctBy { it.id }

        val config = SessionConfig(
            passStreak = settings.passStreak,
            ttsAvailable = speechPlayer.status.value == TtsStatus.READY,
        )
        val newEngine = SessionEngine(
            words = words,
            config = config,
            rng = randomSource,
            candidatePool = pool,
        )
        engine = newEngine
        groupBookId = book.id
        groupWords = words
        groupOrdinal += 1
        groupStartMs = clock.now()
        val first = newEngine.currentTask
        if (first == null) {
            finishGroup()
            return
        }
        publishTask(newEngine, first)
    }

    private fun publishTask(eng: SessionEngine, task: SessionTask) {
        val ready = speechPlayer.status.value == TtsStatus.READY
        _ui.update { current ->
            current.copy(
                mode = LearnMode.SESSION,
                ttsReady = ready,
                task = LearnTaskUi(
                    task = task,
                    groupNumber = groupOrdinal,
                    groupTotal = eng.totalWords,
                    groupFinished = eng.finishedCount,
                    // 新词在结算前没有 study_state，圆点从 L0 开始；组末小结按结算后的稳定度点亮。
                    dotLevel = 0,
                ),
                selectedOptionId = null,
                spellingInput = "",
                feedback = null,
                summary = null,
                empty = null,
                errorMessage = null,
            )
        }
        if (task.autoSpeak && ready && latestSettings.autoPronounce && task.word.spelling.isNotBlank()) {
            speechPlayer.speak(task.word.spelling)
        }
    }

    private fun finishGroup() {
        val eng = engine ?: return
        val bookId = groupBookId ?: return
        val startedAt = groupStartMs
        _ui.update {
            it.copy(
                mode = LearnMode.COMMITTING,
                task = null,
                feedback = null,
                selectedOptionId = null,
                spellingInput = "",
            )
        }
        viewModelScope.launch {
            try {
                val elapsed = (clock.now() - startedAt).coerceAtLeast(0L)
                val groupSummary = eng.summary.copy(durationMs = elapsed)
                val outcomes = groupSummary.results.map { it.toLearnOutcome() }
                // cursorPosition 传 null：由 StudyRepositoryImpl 按本批 outcomes 在词书中的最大 position 推进游标。
                val commit = studyRepository.commitLearnSession(
                    bookId = bookId,
                    outcomes = outcomes,
                    durationMs = elapsed,
                    cursorPosition = null,
                )
                val statesById = commit.states.associateBy { it.wordId }
                val wordsById = groupWords.associateBy { it.id }
                val summaryWords = groupSummary.results.mapNotNull { result ->
                    val word = wordsById[result.wordId] ?: return@mapNotNull null
                    LearnSummaryWordUi(
                        result = result,
                        word = word,
                        dotLevel = statesById[result.wordId]?.let { Proficiency.dotLevel(it) } ?: 0,
                        ratingLabel = ratingLabel(result.rating),
                    )
                }
                val settingsNow = settingsRepository.getSettings()
                val todayLearned = studyRepository.countTodayLearnedNew()
                val remainingQuota = (settingsNow.dailyNew - todayLearned).coerceAtLeast(0)
                val hasMoreWords = remainingQuota > 0 &&
                    studyRepository.getNextNewWords(bookId, 1).isNotEmpty()
                val nextHint = when {
                    remainingQuota <= 0 -> "今日新词目标（${settingsNow.dailyNew} 词）已完成"
                    !hasMoreWords -> "当前词书暂无更多新词"
                    else -> null
                }
                engine = null
                groupWords = emptyList()
                _ui.update {
                    it.copy(
                        mode = LearnMode.SUMMARY,
                        summary = LearnSummaryUi(
                            summary = groupSummary,
                            words = summaryWords,
                            canNextGroup = hasMoreWords,
                            nextHint = nextHint,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engine = null
                _ui.update {
                    it.copy(
                        mode = LearnMode.ERROR,
                        errorMessage = "结算失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    private fun buildNoNewWordsEmpty(plan: BookPlan): LearnEmptyUi {
        val bookName = plan.book.name
        return when {
            plan.remainingNewCount == 0 -> LearnEmptyUi(
                reason = LearnEmptyReason.NO_NEW_WORDS,
                title = "暂无新词",
                message = "「$bookName」的新词已全部学完，可以先去复习，或换一本词书继续学习。",
            )
            plan.unitRange != null -> LearnEmptyUi(
                reason = LearnEmptyReason.NO_NEW_WORDS,
                title = "当前范围暂无新词",
                message = "所选单元范围内已没有可学的新词（或学习游标已越过该范围），可在词书计划中调整单元范围。",
            )
            else -> LearnEmptyUi(
                reason = LearnEmptyReason.NO_NEW_WORDS,
                title = "暂无新词",
                message = "「$bookName」当前没有可学的新词，请稍后再试或换一本词书。",
            )
        }
    }

    companion object {
        /** 干扰项候选池上限：一次取 20 个后续新词（本组最多 4 词，其余可用于干扰项）。 */
        const val CANDIDATE_FETCH_LIMIT: Int = 20

        /** 额外从当前词书词表读取的候选词数（本组新词不足时补干扰项）。 */
        const val CANDIDATE_BOOK_WORDS_LIMIT: Int = 60
    }
}
