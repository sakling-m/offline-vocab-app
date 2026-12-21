package com.personal.offlinevocab.feature.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.feature.home.domain.HomePhase
import com.personal.offlinevocab.feature.home.ui.HomeViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executors

/**
 * A14a HomeViewModel 行为测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler）：
 * LOADING/ERROR/重试、注入 ioDispatcher 执行仓库访问、继续学习先 prepareLearning 再回调、切换词书成功/失败反馈。
 */
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: HomeGraph

    @Before
    fun setUp() {
        g = HomeGraph(context)
        seedHomeGraph(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun gatedFlow_showsLoading_thenContentAfterRelease() {
        val controlledStudy = ControllableStudyRepository(g.study)
        val gate = CompletableDeferred<Unit>()
        controlledStudy.gate = gate
        val vm = HomeViewModel(controlledStudy, g.books, g.clock, Dispatchers.IO)

        assertEquals(HomePhase.LOADING, vm.state.value.phase)
        assertEquals("2026年12月20日 周日", vm.state.value.dateLabel)
        Thread.sleep(80)
        idleMainLooper()
        assertEquals(HomePhase.LOADING, vm.state.value.phase)

        gate.complete(Unit)
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }
        val state = vm.state.value
        assertEquals("四级", state.activeBookName)
        assertEquals(1L, state.activeBookId)
        assertEquals(6, state.bookTotal)
        assertEquals(6, state.newWordsToLearnNow)
        assertEquals(20, state.dailyNewTarget)
    }

    @Test
    fun observeFailure_entersError_andRetryRecovers() {
        val controlledStudy = ControllableStudyRepository(g.study).apply { failOverview = true }
        val vm = HomeViewModel(controlledStudy, g.books, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase == HomePhase.ERROR }
        assertEquals("首页数据加载失败", vm.state.value.errorMessage)
        assertNull(vm.state.value.activeBookId)

        controlledStudy.failOverview = false
        vm.onRetry()
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }
        assertEquals("四级", vm.state.value.activeBookName)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun booksFlowFailure_entersError_andRetryRecovers() {
        val controlledBooks = ControllableBookRepository(g.books).apply { failBooks = true }
        val vm = HomeViewModel(g.study, controlledBooks, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase == HomePhase.ERROR }
        assertEquals("词书加载失败", vm.state.value.errorMessage)

        controlledBooks.failBooks = false
        vm.onRetry()
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }
        assertEquals("四级", vm.state.value.activeBookName)
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun repositoryAccess_runsOnInjectedIoDispatcher() {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "home-test-io") }
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val controlledBooks = ControllableBookRepository(g.books)
            val vm = HomeViewModel(g.study, controlledBooks, g.clock, dispatcher)
            waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }
            waitUntilMain { controlledBooks.notebookBookThreads.isNotEmpty() }
            assertTrue(
                "getNotebookBook should run on injected ioDispatcher: ${controlledBooks.notebookBookThreads}",
                controlledBooks.notebookBookThreads.all { it.startsWith("home-test-io") },
            )

            vm.onSetActiveBook(2L)
            waitUntilMain { vm.state.value.activeBookId == 2L && vm.state.value.notice == "已将「中考」设为当前词书" }
            assertTrue(controlledBooks.setActiveThreads.isNotEmpty())
            assertTrue(
                "setActiveBook should run on injected ioDispatcher: ${controlledBooks.setActiveThreads}",
                controlledBooks.setActiveThreads.all { it.startsWith("home-test-io") },
            )
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun startLearning_preparesActiveBookThenInvokesCallbackOnMainThread() {
        val controlledBooks = ControllableBookRepository(g.books)
        val vm = HomeViewModel(g.study, controlledBooks, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }

        val testThread = Thread.currentThread().name
        val callbackThreads = mutableListOf<String>()
        var eventsAtCallback: List<String>? = null
        var callbackCount = 0
        vm.onStartLearning {
            callbackCount++
            callbackThreads += Thread.currentThread().name
            eventsAtCallback = controlledBooks.events.toList()
        }
        waitUntilMain { callbackCount == 1 }

        assertEquals("setActiveBook must complete before onOpenLearn callback", listOf("setActiveBook:1"), eventsAtCallback)
        assertTrue(
            "callback should run on main thread ($testThread): $callbackThreads",
            callbackThreads.all { it.startsWith(testThread) },
        )
        assertEquals(1L, runBlocking { g.settings.getSettings().activeBookId })
        assertFalse(vm.state.value.learningBusy)
        assertNull(vm.state.value.notice)
    }

    @Test
    fun startLearning_whenPrepareFails_showsNoticeAndDoesNotInvokeCallback() {
        val controlledBooks = ControllableBookRepository(g.books).apply { failSetActive = true }
        val vm = HomeViewModel(g.study, controlledBooks, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }

        var callbackCount = 0
        vm.onStartLearning { callbackCount++ }
        waitUntilMain { vm.state.value.notice != null }
        assertEquals(0, callbackCount)
        assertFalse(vm.state.value.learningBusy)
        assertEquals("无法开始学习：写入当前词书失败", vm.state.value.notice)
        assertEquals(HomePhase.CONTENT, vm.state.value.phase)

        controlledBooks.failSetActive = false
        vm.onStartLearning { callbackCount++ }
        waitUntilMain { callbackCount == 1 && vm.state.value.notice == null }
        assertEquals(listOf("setActiveBook:1", "setActiveBook:1"), controlledBooks.events)
    }

    @Test
    fun setActiveBook_successFailureAndDuplicateIgnored() {
        val controlledBooks = ControllableBookRepository(g.books)
        val vm = HomeViewModel(g.study, controlledBooks, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }

        vm.onSetActiveBook(2L)
        waitUntilMain { vm.state.value.activeBookId == 2L && vm.state.value.notice == "已将「中考」设为当前词书" }
        assertEquals("中考", vm.state.value.activeBookName)
        assertEquals(2L, runBlocking { g.settings.getSettings().activeBookId })
        assertEquals(listOf("setActiveBook:2"), controlledBooks.events)

        // 重复点击当前词书被忽略，不再调用 setActiveBook。
        vm.onSetActiveBook(2L)
        Thread.sleep(60)
        idleMainLooper()
        assertEquals(listOf("setActiveBook:2"), controlledBooks.events)

        // 不存在的词书：失败反馈且当前词书不变。
        vm.onSetActiveBook(9999L)
        waitUntilMain { vm.state.value.notice?.startsWith("切换当前词书失败：") == true }
        assertEquals("切换当前词书失败：book 9999 not found", vm.state.value.notice)
        assertEquals(2L, vm.state.value.activeBookId)
        assertNull(vm.state.value.switchingBookId)
        assertEquals(2, controlledBooks.events.size)
        assertEquals(2L, runBlocking { g.settings.getSettings().activeBookId })
    }
}
