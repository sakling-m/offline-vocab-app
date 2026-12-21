package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.createTestViewModel
import com.personal.offlinevocab.feature.wordlist.idleMainLooper
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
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
 * A13 浏览模式 ViewModel 测试（Robolectric + 内存 Room + A04 真实仓库）：
 * 分页加载（getWordList/countWordList）、标熟/恢复/生词本 WordActions 落库与刷新、空态/错误重试、设置联动。
 */
@RunWith(RobolectricTestRunner::class)
class BrowseViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        g.close()
    }

    private fun createVm(
        scope: WordListScope,
        repository: WordRepository = g.words,
        pageSize: Int = 50,
    ): BrowseViewModel {
        val (vm, store) = createTestViewModel {
            BrowseViewModel(
                scope = scope,
                wordRepository = repository,
                notebookRepository = g.notebook,
                studyRepository = g.study,
                settingsRepository = g.settings,
                ioDispatcher = Dispatchers.Unconfined,
                pageSize = pageSize,
            )
        }
        stores += store
        return vm
    }

    private fun seedBigBook(count: Int = 10) {
        runBlocking {
            g.db.wordDao().insertWords(
                (1..count).map { index ->
                    val id = 100L + index
                    WordEntity(
                        id = id,
                        spelling = "word${index.toString().padStart(2, '0')}",
                        sw = "word",
                        translation = "n. 词$index",
                    )
                },
            )
            g.db.bookDao().insertBooks(
                listOf(BookEntity(4, "big", "大词书", count, false, "ecdict", null)),
            )
            g.db.bookDao().insertBookWords(
                (1..count).map { index -> BookWordEntity(4, 100L + index, index) },
            )
        }
    }

    @Test
    fun pagination_loadsPagesInOrder_updatesCountsAndStopsAtEnd() {
        seedWordListGraph(g)
        seedBigBook(10)
        val vm = createVm(WordListScope.Book(4L), pageSize = 4)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 4 }
        var state = vm.state.value
        // 第 1 页：4 词，按 book_word.position 升序。
        assertEquals(listOf("word01", "word02", "word03", "word04"), state.rows.map { it.word.spelling })
        assertEquals(10, state.totalCount)
        assertEquals(4, state.loadedCount)
        assertTrue(state.hasMore)
        assertFalse(state.loadingMore)

        vm.onLoadMore()
        waitUntilMain { vm.state.value.rows.size == 8 && !vm.state.value.loadingMore }
        state = vm.state.value
        assertEquals(
            (1..8).map { "word${it.toString().padStart(2, '0')}" },
            state.rows.map { it.word.spelling },
        )
        assertEquals(8, state.loadedCount)
        assertEquals(10, state.totalCount)
        assertTrue(state.hasMore)

        vm.onLoadMore()
        waitUntilMain { vm.state.value.rows.size == 10 && !vm.state.value.loadingMore }
        state = vm.state.value
        assertEquals((1..10).map { "word${it.toString().padStart(2, '0')}" }, state.rows.map { it.word.spelling })
        assertEquals(10, state.loadedCount)
        assertEquals(10, state.totalCount)
        assertFalse(state.hasMore)

        // 已无更多：再次触发不改变列表。
        vm.onLoadMore()
        idleMainLooper()
        assertEquals(10, vm.state.value.rows.size)
        assertFalse(vm.state.value.hasMore)
    }

    @Test
    fun markMastered_resumeLearning_toggleNotebook_persistAndRefresh() {
        seedWordListGraph(g)
        val vm = createVm(WordListScope.Book(1L))
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 4 }

        // 标熟 → WordActions → MASTERED / MANUAL；列表行状态即时刷新。
        vm.onMarkMastered(1L)
        waitUntilMain {
            vm.state.value.notice == "已标熟「abandon」，不再参与学习与复习" && !vm.state.value.submitting
        }
        var row = vm.state.value.rows.first { it.word.id == 1L }
        assertEquals(CardStatus.MASTERED, row.studyState?.status)
        assertEquals(MasteredBy.MANUAL, row.studyState?.masteredBy)
        val storedMastered = runBlocking { g.study.getStudyState(1L) }
        assertEquals(CardStatus.MASTERED, storedMastered?.status)
        assertEquals(MasteredBy.MANUAL, storedMastered?.masteredBy)
        assertEquals(g.clock.now(), storedMastered?.masteredAt)
        assertTrue(runBlocking { g.study.getDueWords(100) }.none { it.word.id == 1L })

        // 恢复学习 → REVIEW / dueAt=now；重新进入到期队列。
        vm.onResumeLearning(1L)
        waitUntilMain {
            vm.state.value.notice == "已恢复学习：「abandon」重新加入到期复习" && !vm.state.value.submitting
        }
        row = vm.state.value.rows.first { it.word.id == 1L }
        assertEquals(CardStatus.REVIEW, row.studyState?.status)
        assertEquals(g.clock.now(), row.studyState?.dueAt)
        assertNull(row.studyState?.masteredAt)
        assertEquals(1L, runBlocking { g.study.getDueWords(100) }.first { it.word.id == 1L }.word.id)

        // 加入生词本 → 同步生词本虚拟词书；列表 inNotebook 刷新。
        vm.onToggleNotebook(1L)
        waitUntilMain {
            vm.state.value.notice == "已加入生词本「abandon」" && !vm.state.value.submitting
        }
        row = vm.state.value.rows.first { it.word.id == 1L }
        assertTrue(row.inNotebook)
        assertTrue(runBlocking { g.notebook.isInNotebook(1L) })
        assertEquals(1, runBlocking { g.books.getNotebookBook().total })

        // 再次点击移出生词本。
        vm.onToggleNotebook(1L)
        waitUntilMain {
            vm.state.value.notice == "已移出生词本「abandon」" && !vm.state.value.submitting
        }
        row = vm.state.value.rows.first { it.word.id == 1L }
        assertFalse(row.inNotebook)
        assertFalse(runBlocking { g.notebook.isInNotebook(1L) })
        assertEquals(0, runBlocking { g.books.getNotebookBook().total })
        assertEquals(4, vm.state.value.rows.size)
    }

    @Test
    fun notebookScope_removeLastWord_refreshesToEmptyWithNotice() {
        seedWordListGraph(g)
        runBlocking { g.notebook.addToNotebook(3L) }
        val vm = createVm(WordListScope.Notebook)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 1 }
        assertEquals(listOf("apple"), vm.state.value.rows.map { it.word.spelling })

        vm.onToggleNotebook(3L)
        waitUntilMain {
            vm.state.value.loadMode == WordListLoadMode.EMPTY && vm.state.value.notice == "已移出生词本「apple」"
        }
        assertEquals(0, vm.state.value.totalCount)
        assertTrue(vm.state.value.rows.isEmpty())
        assertFalse(vm.state.value.hasMore)
        assertFalse(runBlocking { g.notebook.isInNotebook(3L) })
    }

    @Test
    fun emptyScope_loadsEmptyState() {
        seedWordListGraph(g)
        val vm = createVm(WordListScope.Book(3L))
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.EMPTY }
        assertEquals(0, vm.state.value.totalCount)
        assertTrue(vm.state.value.rows.isEmpty())
        assertFalse(vm.state.value.hasMore)
    }

    @Test
    fun failingRepository_showsError_thenRetrySucceeds() {
        seedWordListGraph(g)
        var fail = true
        val flaky = object : WordRepository by g.words {
            override suspend fun countWordList(query: WordListQuery): Int {
                if (fail) throw IllegalStateException("db down")
                return g.words.countWordList(query)
            }
        }
        val vm = createVm(WordListScope.Book(1L), repository = flaky)
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.ERROR }
        assertEquals("db down", vm.state.value.errorMessage)
        assertTrue(vm.state.value.rows.isEmpty())

        fail = false
        vm.onRetry()
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT && vm.state.value.rows.size == 4 }
        assertNull(vm.state.value.errorMessage)
        assertEquals(listOf(1L, 2L, 4L, 5L), vm.state.value.rows.map { it.word.id })
    }

    @Test
    fun settingsShowEnglishDefinition_updatesState() {
        seedWordListGraph(g)
        val vm = createVm(WordListScope.Book(1L))
        waitUntilMain { vm.state.value.loadMode == WordListLoadMode.CONTENT }
        assertFalse(vm.state.value.showEnglishDefinition)

        runBlocking { g.settings.setShowEnglishDefinition(true) }
        waitUntilMain { vm.state.value.showEnglishDefinition }
        runBlocking { g.settings.setShowEnglishDefinition(false) }
        waitUntilMain { !vm.state.value.showEnglishDefinition }
    }

    @Test
    fun actionsBeforeContentLoaded_areIgnored() {
        seedWordListGraph(g)
        val vm = createVm(WordListScope.Book(1L))
        // 未加载完成前操作直接忽略，不写库。
        vm.onMarkMastered(1L)
        vm.onToggleNotebook(1L)
        assertNotNull(vm.state.value)
        idleMainLooper()
        assertNull(runBlocking { g.study.getStudyState(1L) })
        assertFalse(runBlocking { g.notebook.isInNotebook(1L) })
    }

}
