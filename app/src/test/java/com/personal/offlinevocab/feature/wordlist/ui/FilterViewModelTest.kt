package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.createTestViewModel
import com.personal.offlinevocab.feature.wordlist.idleMainLooper
import com.personal.offlinevocab.feature.wordlist.seedFilterScenario
import com.personal.offlinevocab.feature.wordlist.waitUntilMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A13 筛选模式 ViewModel 测试（Robolectric + 内存 Room + A04 真实仓库）：
 * 各 WordFilter、范围（All/Book/Notebook/WrongWords）、单元范围切换、复合条件交集、空态、只读不写学习数据。
 */
@RunWith(RobolectricTestRunner::class)
class FilterViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedFilterScenario(g)
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        g.close()
    }

    private fun createVm(
        scope: WordListScope,
        pageSize: Int = 50,
        repository: WordRepository = g.words,
    ): FilterViewModel {
        val (vm, store) = createTestViewModel {
            FilterViewModel(
                scope = scope,
                wordRepository = repository,
                bookRepository = g.books,
                settingsRepository = g.settings,
                ioDispatcher = Dispatchers.Unconfined,
                pageSize = pageSize,
            )
        }
        stores += store
        return vm
    }

    private fun awaitLoaded(vm: FilterViewModel, timeoutMillis: Long = 10_000) {
        waitUntilMain(timeoutMillis) {
            val s = vm.state.value
            s.loadMode != WordListLoadMode.LOADING && s.filter == vm.state.value.filter &&
                (s.scope !is WordListScope.Book || s.bookUnitRange != null)
        }
    }

    private fun switchFilter(vm: FilterViewModel, filter: WordFilter) {
        vm.onFilterChange(filter)
        // onFilterChange 内同步置 LOADING；等待新条件加载完成。
        waitUntilMain {
            val s = vm.state.value
            s.filter == filter && s.loadMode != WordListLoadMode.LOADING
        }
        idleMainLooper()
    }

    private fun rowIds(vm: FilterViewModel): List<Long> = vm.state.value.rows.map { it.word.id }

    @Test
    fun bookScope_allWordFilters_refreshListAndCount() {
        val vm = createVm(WordListScope.Book(1L))
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT }
        assertEquals(listOf(1L, 2L, 4L, 5L), rowIds(vm))
        assertEquals(4, vm.state.value.totalCount)
        assertEquals(WordFilter.ALL, vm.state.value.filter)

        val expected = linkedMapOf(
            WordFilter.NEW to emptyList<Long>(),
            WordFilter.LEARNING to listOf(1L),
            WordFilter.REVIEW to emptyList(),
            WordFilter.RELEARNING to listOf(4L),
            WordFilter.MASTERED to listOf(2L, 5L),
            WordFilter.IN_STUDY to listOf(1L, 4L),
            WordFilter.NOTEBOOK to listOf(5L),
            WordFilter.WRONG to listOf(5L),
            WordFilter.ALL to listOf(1L, 2L, 4L, 5L),
        )
        for ((filter, expectedIds) in expected) {
            switchFilter(vm, filter)
            val state = vm.state.value
            assertEquals("filter=$filter ids", expectedIds, rowIds(vm))
            assertEquals("filter=$filter total", expectedIds.size, state.totalCount)
            assertEquals("filter=$filter mode", if (expectedIds.isEmpty()) WordListLoadMode.EMPTY else WordListLoadMode.CONTENT, state.loadMode)
            assertEquals(filter, vm.currentSelection().filter)
            assertNull(vm.currentSelection().unitRange)
        }
    }

    @Test
    fun allScope_andNotebookAndWrongScopes_filtersMatchSemantics() {
        // All scope：全部 9 词按字母序。
        val allVm = createVm(WordListScope.All)
        waitUntilMain { allVm.state.value.loadMode == WordListLoadMode.CONTENT && allVm.state.value.rows.size == 9 }
        assertEquals(9, allVm.state.value.totalCount)
        assertEquals(
            listOf("abandon", "abandoned", "apple", "apply", "banana", "cat", "dog", "egg", "fish"),
            allVm.state.value.rows.map { it.word.spelling },
        )
        switchFilter(allVm, WordFilter.MASTERED)
        assertEquals(listOf(2L, 5L), rowIds(allVm))
        switchFilter(allVm, WordFilter.WRONG)
        assertEquals(listOf(5L, 6L), rowIds(allVm))
        switchFilter(allVm, WordFilter.NOTEBOOK)
        assertEquals(listOf(3L, 5L, 7L), rowIds(allVm))
        switchFilter(allVm, WordFilter.NEW)
        assertEquals(listOf(6L, 7L, 8L, 9L), rowIds(allVm))
        switchFilter(allVm, WordFilter.IN_STUDY)
        assertEquals(listOf(1L, 3L, 4L), rowIds(allVm))

        // Notebook scope：基础集合为生词本 {apple, banana, dog}；复合条件与生词本取交集。
        val notebookVm = createVm(WordListScope.Notebook)
        waitUntilMain { notebookVm.state.value.loadMode == WordListLoadMode.CONTENT && notebookVm.state.value.rows.size == 3 }
        assertEquals(listOf(3L, 5L, 7L), rowIds(notebookVm))
        switchFilter(notebookVm, WordFilter.NOTEBOOK)
        assertEquals(listOf(3L, 5L, 7L), rowIds(notebookVm))
        switchFilter(notebookVm, WordFilter.MASTERED)
        assertEquals(listOf(5L), rowIds(notebookVm))
        assertEquals(1, notebookVm.state.value.totalCount)
        switchFilter(notebookVm, WordFilter.WRONG)
        assertEquals(listOf(5L), rowIds(notebookVm))
        switchFilter(notebookVm, WordFilter.NEW)
        assertEquals(listOf(7L), rowIds(notebookVm))
        switchFilter(notebookVm, WordFilter.LEARNING)
        assertEquals(emptyList<Long>(), rowIds(notebookVm))
        assertEquals(0, notebookVm.state.value.totalCount)
        assertEquals(WordListLoadMode.EMPTY, notebookVm.state.value.loadMode)
        // 非词书范围忽略单元范围切换。
        notebookVm.onUnitRangeToggle(true)
        idleMainLooper()
        assertFalse(notebookVm.state.value.useUnitRange)
        assertNull(notebookVm.currentSelection().unitRange)

        // WrongWords scope：基础集合为错词 {banana, cat}；复合条件与错词取交集。
        val wrongVm = createVm(WordListScope.WrongWords)
        waitUntilMain { wrongVm.state.value.loadMode == WordListLoadMode.CONTENT && wrongVm.state.value.rows.size == 2 }
        assertEquals(listOf(5L, 6L), rowIds(wrongVm))
        switchFilter(wrongVm, WordFilter.NOTEBOOK)
        assertEquals(listOf(5L), rowIds(wrongVm))
        switchFilter(wrongVm, WordFilter.NEW)
        assertEquals(listOf(6L), rowIds(wrongVm))
        switchFilter(wrongVm, WordFilter.MASTERED)
        assertEquals(listOf(5L), rowIds(wrongVm))
        switchFilter(wrongVm, WordFilter.IN_STUDY)
        assertEquals(emptyList<Long>(), rowIds(wrongVm))
        assertEquals(0, wrongVm.state.value.totalCount)
        assertEquals(WordListLoadMode.EMPTY, wrongVm.state.value.loadMode)
    }

    @Test
    fun unitRangeToggle_forBookScope_switchesRangeAndRefreshes() {
        runBlocking { g.books.setUnitRange(1L, UnitRange(3, 4)) } // positions 3,4 = apply(4), banana(5)
        val vm = createVm(WordListScope.Book(1L))
        waitUntilMain {
            val s = vm.state.value
            s.loadMode == WordListLoadMode.CONTENT && s.bookUnitRange == UnitRange(3, 4) && s.rows.size == 4
        }
        assertFalse(vm.state.value.useUnitRange)
        assertNull(vm.currentSelection().unitRange)
        assertEquals(listOf(1L, 2L, 4L, 5L), rowIds(vm))

        vm.onUnitRangeToggle(true)
        waitUntilMain {
            val s = vm.state.value
            s.useUnitRange && s.loadMode != WordListLoadMode.LOADING && s.rows.size == 2
        }
        assertEquals(listOf(4L, 5L), rowIds(vm))
        assertEquals(2, vm.state.value.totalCount)
        assertEquals(UnitRange(3, 4), vm.currentSelection().unitRange)

        switchFilter(vm, WordFilter.MASTERED)
        assertEquals(listOf(5L), rowIds(vm))
        assertEquals(UnitRange(3, 4), vm.currentSelection().unitRange)

        switchFilter(vm, WordFilter.RELEARNING)
        assertEquals(listOf(4L), rowIds(vm))

        switchFilter(vm, WordFilter.NEW)
        assertEquals(emptyList<Long>(), rowIds(vm))
        assertEquals(0, vm.state.value.totalCount)
        assertEquals(WordListLoadMode.EMPTY, vm.state.value.loadMode)
        assertEquals(UnitRange(3, 4), vm.currentSelection().unitRange)

        // 切回整本：范围清除，筛选条件保留。
        vm.onUnitRangeToggle(false)
        waitUntilMain {
            val s = vm.state.value
            !s.useUnitRange && s.loadMode != WordListLoadMode.LOADING && s.filter == WordFilter.NEW
        }
        assertEquals(emptyList<Long>(), rowIds(vm)) // NEW ∩ 整本 cet4 仍为空
        assertNull(vm.currentSelection().unitRange)
        switchFilter(vm, WordFilter.MASTERED)
        assertEquals(listOf(2L, 5L), rowIds(vm))
        assertEquals(2, vm.state.value.totalCount)
    }

    @Test
    fun unitRangeToggle_withoutConfiguredRange_isIgnored() {
        val vm = createVm(WordListScope.Book(2L)) // zk 未设置单元范围
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 7 }
        assertNull(vm.state.value.bookUnitRange)
        assertFalse(vm.state.value.useUnitRange)
        vm.onUnitRangeToggle(true)
        idleMainLooper()
        assertFalse(vm.state.value.useUnitRange)
        assertNull(vm.currentSelection().unitRange)
        assertEquals(7, vm.state.value.rows.size)
    }

    @Test
    fun pagination_loadMore_appendsAndCounts() {
        val vm = createVm(WordListScope.Book(1L), pageSize = 2)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 2 }
        assertEquals(listOf(1L, 2L), rowIds(vm))
        assertEquals(4, vm.state.value.totalCount)
        assertTrue(vm.state.value.hasMore)
        vm.onLoadMore()
        waitUntilMain { vm.state.value.rows.size == 4 && !vm.state.value.loadingMore }
        assertEquals(listOf(1L, 2L, 4L, 5L), rowIds(vm))
        assertFalse(vm.state.value.hasMore)
        assertEquals(4, vm.state.value.totalCount)
    }

    @Test
    fun filterMode_neverWritesLearningStateOrLogs() {
        val statesBefore = runBlocking { g.db.studyDao().getAllStates() }
        val logsBefore = runBlocking { g.db.reviewLogDao().getAll() }
        val dailyBefore = runBlocking { g.db.dailyStatDao().getAll() }
        val notebookBefore = runBlocking { g.db.notebookDao().count() }

        val vm = createVm(WordListScope.Book(1L))
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT }
        for (filter in WordFilter.entries) {
            switchFilter(vm, filter)
        }
        vm.onLoadMore()
        idleMainLooper()

        assertEquals(statesBefore, runBlocking { g.db.studyDao().getAllStates() })
        assertEquals(logsBefore, runBlocking { g.db.reviewLogDao().getAll() })
        assertEquals(dailyBefore, runBlocking { g.db.dailyStatDao().getAll() })
        assertEquals(notebookBefore, runBlocking { g.db.notebookDao().count() })
        assertNull(runBlocking { g.db.bookDao().getProgress(1L) })
    }

    @Test
    fun failingRepository_showsError_thenRetrySucceeds() {
        var fail = true
        val flaky = object : WordRepository by g.words {
            override suspend fun getWordList(query: com.personal.offlinevocab.core.model.WordListQuery, limit: Int, offset: Int): List<com.personal.offlinevocab.core.model.WordListItem> {
                if (fail) throw IllegalStateException("query failed")
                return g.words.getWordList(query, limit, offset)
            }
        }
        val vm = createVm(WordListScope.Book(1L), repository = flaky)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.ERROR }
        assertEquals("query failed", vm.state.value.errorMessage)
        assertNotNull(vm.state.value.errorMessage)

        fail = false
        vm.onRetry()
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 4 }
        assertNull(vm.state.value.errorMessage)
    }
}
