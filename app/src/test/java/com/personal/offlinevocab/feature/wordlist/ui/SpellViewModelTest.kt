package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.createTestViewModel
import com.personal.offlinevocab.feature.wordlist.idleMainLooper
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitUntilMain
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.spellOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A13 拼写模式 ViewModel 测试（Robolectric + 内存 Room + A04 真实仓库 + A05 真实 SpellJudge）：
 * Exact/Close/Wrong 判定与统计、进度/下一词/结果/重来、随机顺序（固定种子）、不写学习状态/复习日志。
 */
@RunWith(RobolectricTestRunner::class)
class SpellViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        g.close()
    }

    private fun createVm(
        scope: WordListScope = WordListScope.Book(1L),
        random: RandomSource = SeededRandomSource(1L),
        repository: WordRepository = g.words,
    ): SpellViewModel {
        val (vm, store) = createTestViewModel {
            SpellViewModel(
                scope = scope,
                wordRepository = repository,
                clock = g.clock,
                randomSource = random,
                ioDispatcher = Dispatchers.Unconfined,
            )
        }
        stores += store
        return vm
    }

    private fun awaitPractice(vm: SpellViewModel, wordId: Long? = null) {
        waitUntilMain {
            val s = vm.state.value
            s.phase == SpellPhase.PRACTICE && (wordId == null || s.currentWord?.id == wordId)
        }
    }

    private fun answer(vm: SpellViewModel, input: String): SpellVerdict {
        vm.onInputChange(input)
        vm.onSubmit()
        val verdict = vm.state.value.verdict
        assertNotNull(verdict)
        return verdict!!
    }

    @Test
    fun practice_exactCloseWrong_progressAndResultStats() {
        val vm = createVm()
        awaitPractice(vm, 1L)
        var state = vm.state.value
        assertEquals(4, state.total)
        assertEquals(0, state.index)
        assertEquals("abandon", state.currentWord?.spelling)
        assertEquals("", state.input)
        assertNull(state.verdict)
        assertEquals(0, state.stats.answered)

        // 空白输入忽略。
        vm.onInputChange("   ")
        vm.onSubmit()
        assertNull(vm.state.value.verdict)
        assertTrue(vm.state.value.records.isEmpty())

        // 第 1 词：大小写/空白归一化后 Exact。
        val v1 = answer(vm, "  ABANDON ")
        assertEquals(SpellVerdict.Exact, v1)
        state = vm.state.value
        assertEquals(1, state.records.size)
        assertEquals(1, state.stats.exactCount)
        assertEquals(1, state.stats.answered)
        assertTrue(state.records[0].correct)
        // 判定后输入锁定，重复提交忽略。
        vm.onInputChange("other")
        vm.onSubmit()
        assertEquals("  ABANDON ", vm.state.value.records[0].input)
        assertEquals(1, vm.state.value.records.size)
        assertEquals(1, vm.state.value.stats.answered)

        // 下一词：清空输入与判定。
        vm.onNext()
        awaitPractice(vm, 2L)
        state = vm.state.value
        assertEquals(1, state.index)
        assertEquals("abandoned", state.currentWord?.spelling)
        assertEquals("", state.input)
        assertNull(state.verdict)
        assertEquals(1, state.stats.correctCount)

        // 第 2 词：9 字母容错 2 → Close(1) 算对。
        val v2 = answer(vm, "abandond")
        assertTrue(v2 is SpellVerdict.Close)
        assertEquals(1, (v2 as SpellVerdict.Close).distance)
        assertTrue(vm.state.value.records[1].correct)
        assertEquals(1, vm.state.value.stats.closeCount)
        vm.onNext()
        awaitPractice(vm, 4L)

        // 第 3 词：apply vs aplla 距离 2 > 容错 1 → Wrong。
        val v3 = answer(vm, "aplla")
        assertTrue(v3 is SpellVerdict.Wrong)
        assertEquals(2, (v3 as SpellVerdict.Wrong).distance)
        assertEquals(1, vm.state.value.stats.wrongCount)
        assertEquals(false, vm.state.value.records[2].correct)
        vm.onNext()
        awaitPractice(vm, 5L)

        // 第 4 词：banana Exact；下一词进入结果。
        assertEquals(SpellVerdict.Exact, answer(vm, "banana"))
        vm.onNext()
        waitUntilMain { vm.state.value.phase == SpellPhase.RESULT }
        state = vm.state.value
        assertEquals(4, state.total)
        assertEquals(listOf(1L, 2L, 4L, 5L), state.records.map { it.word.id })
        assertEquals(4, state.records.size)
        assertEquals(2, state.stats.exactCount)
        assertEquals(1, state.stats.closeCount)
        assertEquals(1, state.stats.wrongCount)
        assertEquals(3, state.stats.correctCount)
        assertEquals(75, state.stats.accuracyPercent)
        // 结果阶段 next 无效。
        vm.onNext()
        idleMainLooper()
        assertEquals(SpellPhase.RESULT, vm.state.value.phase)
    }

    @Test
    fun nextBeforeSubmit_isIgnored() {
        val vm = createVm()
        awaitPractice(vm, 1L)
        vm.onNext()
        idleMainLooper()
        assertEquals(0, vm.state.value.index)
        assertEquals("abandon", vm.state.value.currentWord?.spelling)
    }

    @Test
    fun restartAndRandomOrder_deterministicWithFixedSeed() {
        val words: List<Word> = runBlocking {
            g.words.getWordList(
                WordListQueryFactory.queryFor(WordListQueryFactory.selectionFor(WordListMode.SPELL, WordListScope.Book(1L))),
                limit = Int.MAX_VALUE,
                offset = 0,
            ).map { it.word }
        }
        assertEquals(listOf(1L, 2L, 4L, 5L), words.map { it.id })
        val reference = SeededRandomSource(2026L)
        val expectedFirst = spellOrder(words, randomOrder = true, random = reference).map { it.id }
        val expectedSecond = spellOrder(words, randomOrder = true, random = reference).map { it.id }

        val vm = createVm(random = SeededRandomSource(2026L))
        awaitPractice(vm, 1L)
        assertEquals(false, vm.state.value.randomOrder)

        // 开启随机顺序：按注入随机源洗牌并重置本轮。
        vm.onToggleRandomOrder(true)
        awaitPractice(vm)
        val state = vm.state.value
        assertTrue(state.randomOrder)
        assertEquals(0, state.index)
        assertEquals(expectedFirst.first(), state.currentWord?.id)
        assertTrue(expectedFirst != listOf(1L, 2L, 4L, 5L))

        // 走完一轮（全部答错）记录顺序 = 预期随机排列。
        val visited = mutableListOf<Long>()
        for (i in 0 until 4) {
            visited += vm.state.value.currentWord!!.id
            answer(vm, "zzzz")
            vm.onNext()
            waitUntilMain { vm.state.value.index == i + 1 || vm.state.value.phase == SpellPhase.RESULT }
        }
        assertEquals(expectedFirst, visited)
        assertEquals(SpellPhase.RESULT, vm.state.value.phase)
        assertEquals(4, vm.state.value.stats.wrongCount)
        assertEquals(0, vm.state.value.stats.accuracyPercent)

        // 结果页「重来」：再次洗牌（同一随机源下一次输出 = expectedSecond），清空记录。
        vm.onRestart()
        awaitPractice(vm)
        assertEquals(0, vm.state.value.index)
        assertEquals(emptyList<Long>(), vm.state.value.records.map { it.word.id })
        assertEquals(0, vm.state.value.stats.answered)
        assertEquals(expectedSecond.first(), vm.state.value.currentWord?.id)
        val visitedSecond = mutableListOf<Long>()
        for (i in 0 until 4) {
            visitedSecond += vm.state.value.currentWord!!.id
            answer(vm, "zzzz")
            vm.onNext()
            waitUntilMain { vm.state.value.index == i + 1 || vm.state.value.phase == SpellPhase.RESULT }
        }
        assertEquals(expectedSecond, visitedSecond)

        // 关闭随机顺序：恢复词表原顺序并重置。
        vm.onToggleRandomOrder(false)
        awaitPractice(vm, 1L)
        assertEquals(false, vm.state.value.randomOrder)
        assertEquals(0, vm.state.value.index)
    }

    @Test
    fun spellPractice_neverWritesStudyStateOrReviewLog() {
        val vm = createVm()
        awaitPractice(vm, 1L)
        answer(vm, "abandon")
        vm.onNext()
        awaitPractice(vm, 2L)
        answer(vm, "wrong")
        vm.onNext()
        awaitPractice(vm, 4L)
        answer(vm, "apply")
        vm.onNext()
        awaitPractice(vm, 5L)
        answer(vm, "banana")
        vm.onNext()
        waitUntilMain { vm.state.value.phase == SpellPhase.RESULT }
        vm.onToggleRandomOrder(true)
        awaitPractice(vm)
        vm.onRestart()
        awaitPractice(vm)
        vm.onToggleRandomOrder(false)
        awaitPractice(vm, 1L)
        idleMainLooper()

        assertEquals(0, runBlocking { g.db.studyDao().countStates() })
        assertEquals(0, runBlocking { g.db.reviewLogDao().count() })
        assertEquals(0, runBlocking { g.db.dailyStatDao().count() })
        assertNull(runBlocking { g.db.bookDao().getProgress(1L) })
        assertNull(runBlocking { g.study.getStudyState(1L) })
        assertTrue(runBlocking { g.study.getDueWords(100) }.isEmpty())
        assertTrue(runBlocking { g.notebook.observeNotebook().first() }.isEmpty())
    }

    @Test
    fun emptyScope_showsEmpty() {
        val vm = createVm(scope = WordListScope.Book(3L))
        waitUntilMain { vm.state.value.phase == SpellPhase.EMPTY }
        assertEquals(0, vm.state.value.total)
        assertNull(vm.state.value.currentWord)
        vm.onSubmit()
        vm.onNext()
        vm.onRestart()
        idleMainLooper()
        assertEquals(SpellPhase.EMPTY, vm.state.value.phase)
    }

    @Test
    fun loadError_thenRetrySucceeds() {
        var fail = true
        val flaky = object : WordRepository by g.words {
            override suspend fun getWordList(query: WordListQuery, limit: Int, offset: Int): List<com.personal.offlinevocab.core.model.WordListItem> {
                if (fail) throw IllegalStateException("spell load failed")
                return g.words.getWordList(query, limit, offset)
            }
        }
        val vm = createVm(repository = flaky)
        waitUntilMain { vm.state.value.phase == SpellPhase.ERROR }
        assertEquals("spell load failed", vm.state.value.errorMessage)

        fail = false
        vm.onRetry()
        awaitPractice(vm, 1L)
        assertNull(vm.state.value.errorMessage)
        assertEquals(4, vm.state.value.total)
    }
}
