package com.personal.offlinevocab.feature.wordlist.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.practice.SpellJudge
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.wordlist.domain.SpellRecord
import com.personal.offlinevocab.feature.wordlist.domain.WordListGateway
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.spellOrder
import com.personal.offlinevocab.feature.wordlist.domain.spellStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A13 拼写模式 ViewModel（F8 / ListWordSpell）。
 *
 * - 数据：经 [WordListGateway] 使用 `WordListQueryFactory.selectionFor(SPELL, scope)` 的统一查询（只读 `WordRepository`）；
 * - 逐词练习：展示中文释义 → 用户输入 → 复用 A05 [SpellJudge.judge] 判定（Exact/Close 均算对，Wrong 显示正确拼写，
 *   反馈与错位高亮由 A06 `SpellingField` / `SpellingFeedback` / `SpellingDiff` 呈现）→ 下一词 → 结果统计；
 * - 结果：统计完全正确/近似正确/错误数量与正确率，支持「重来」；
 * - 随机顺序：可切换顺序/随机，随机使用注入 [RandomSource]（固定种子可复现）；
 * - 只做练习：本 ViewModel 不依赖 StudyRepository / NotebookRepository，不写 study_state、review_log、
 *   daily_stat 或 book_progress（不改任何学习状态）。
 */
class SpellViewModel(
    private val scope: WordListScope,
    wordRepository: WordRepository,
    clock: AppClock = SystemAppClock(),
    private val randomSource: RandomSource = SeededRandomSource(clock.now()),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val gateway = WordListGateway(wordRepository, ioDispatcher)
    private val selection = WordListQueryFactory.selectionFor(WordListMode.SPELL, scope)

    private val _ui = MutableStateFlow(SpellUiState(scope = scope))
    val state: StateFlow<SpellUiState> = _ui.asStateFlow()

    private var words: List<Word> = emptyList()
    private var order: List<Word> = emptyList()
    private var loadJob: Job? = null
    private var loadGeneration: Int = 0

    init {
        loadWords()
    }

    /** 输入变化（受控回答；已判定后忽略输入）。 */
    fun onInputChange(value: String) {
        val current = _ui.value
        if (current.phase != SpellPhase.PRACTICE || current.verdict != null) return
        _ui.update { it.copy(input = value) }
    }

    /** 提交当前拼写：复用 A05 [SpellJudge.judge]；空白输入忽略。 */
    fun onSubmit() {
        val current = _ui.value
        if (current.phase != SpellPhase.PRACTICE || current.verdict != null) return
        val word = current.currentWord ?: return
        if (current.input.isBlank()) return
        val verdict = SpellJudge.judge(word.spelling, current.input)
        val record = SpellRecord(word = word, input = current.input, verdict = verdict)
        val records = current.records + record
        _ui.update {
            it.copy(
                verdict = verdict,
                records = records,
                stats = spellStats(order.size, records),
            )
        }
    }

    /** 下一词；最后一个词判定后进入结果统计。 */
    fun onNext() {
        val current = _ui.value
        if (current.phase != SpellPhase.PRACTICE || current.verdict == null) return
        val nextIndex = current.index + 1
        if (nextIndex >= order.size) {
            _ui.update {
                it.copy(
                    phase = SpellPhase.RESULT,
                    stats = spellStats(order.size, it.records),
                )
            }
            return
        }
        _ui.update {
            it.copy(
                index = nextIndex,
                currentWord = order.getOrNull(nextIndex),
                input = "",
                verdict = null,
                stats = spellStats(order.size, it.records),
            )
        }
    }

    /** 重来：清空记录，按当前顺序/随机设置重新开始（随机模式用注入随机源重新洗牌）。 */
    fun onRestart() {
        val current = _ui.value
        if (words.isEmpty()) return
        if (current.phase != SpellPhase.PRACTICE && current.phase != SpellPhase.RESULT) return
        order = spellOrder(words, current.randomOrder, randomSource)
        resetSession(order, current.randomOrder)
    }

    /** 切换顺序/随机顺序；切换会重置本轮练习（随机使用注入 RandomSource）。 */
    fun onToggleRandomOrder(enabled: Boolean) {
        val current = _ui.value
        if (current.randomOrder == enabled) return
        _ui.update { it.copy(randomOrder = enabled) }
        if (words.isNotEmpty() && (current.phase == SpellPhase.PRACTICE || current.phase == SpellPhase.RESULT)) {
            order = spellOrder(words, enabled, randomSource)
            resetSession(order, enabled)
        }
    }

    /** 加载失败重试。 */
    fun onRetry() {
        loadWords()
    }

    // ---------------------------------------------------------------- 内部流程

    private fun loadWords() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        _ui.update {
            it.copy(
                phase = SpellPhase.LOADING,
                errorMessage = null,
                currentWord = null,
                input = "",
                verdict = null,
                records = emptyList(),
                stats = spellStats(0, emptyList()),
                total = 0,
                index = 0,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val items = gateway.all(selection)
                if (generation != loadGeneration) return@launch
                words = items.map { it.word }
                if (words.isEmpty()) {
                    order = emptyList()
                    _ui.update {
                        it.copy(
                            phase = SpellPhase.EMPTY,
                            total = 0,
                            currentWord = null,
                            stats = spellStats(0, emptyList()),
                        )
                    }
                    return@launch
                }
                val randomOrder = _ui.value.randomOrder
                order = spellOrder(words, randomOrder, randomSource)
                resetSession(order, randomOrder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != loadGeneration) return@launch
                _ui.update {
                    it.copy(
                        phase = SpellPhase.ERROR,
                        errorMessage = e.message ?: "未知错误",
                    )
                }
            }
        }
    }

    private fun resetSession(sessionOrder: List<Word>, randomOrder: Boolean) {
        _ui.update {
            it.copy(
                phase = SpellPhase.PRACTICE,
                total = sessionOrder.size,
                index = 0,
                currentWord = sessionOrder.firstOrNull(),
                input = "",
                verdict = null,
                records = emptyList(),
                stats = spellStats(sessionOrder.size, emptyList()),
                randomOrder = randomOrder,
                errorMessage = null,
            )
        }
    }
}
