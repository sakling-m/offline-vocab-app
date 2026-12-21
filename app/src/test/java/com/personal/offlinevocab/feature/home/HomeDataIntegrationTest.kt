package com.personal.offlinevocab.feature.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.feature.home.domain.HomePhase
import com.personal.offlinevocab.feature.home.domain.LearningHintKind
import com.personal.offlinevocab.feature.home.domain.cursorLabel
import com.personal.offlinevocab.feature.home.domain.unitRangeLabel
import com.personal.offlinevocab.feature.home.ui.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
import java.time.ZoneId

/**
 * A14a 首页数据口径集成测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler）：
 * 首页 ViewModel 展示的每个数字必须与 Repository 查询一致，并随学习结算/复习/验证日志/标熟/恢复学习/
 * 重置进度/切换词书/生词本虚拟词书/删除或失效词书/时区切换即时刷新。
 */
@RunWith(RobolectricTestRunner::class)
class HomeDataIntegrationTest {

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

    private fun newViewModel(books: com.personal.offlinevocab.core.repository.BookRepository = g.books): HomeViewModel {
        val vm = HomeViewModel(g.study, books, g.clock, Dispatchers.IO)
        waitUntilMain { vm.state.value.phase != HomePhase.LOADING }
        return vm
    }

    @Test
    fun homeNumbers_matchRepositoryQueries_andRefreshAfterLearnSession() {
        val vm = newViewModel()
        assertEquals(HomePhase.CONTENT, vm.state.value.phase)
        val initial = vm.state.value
        val overview0 = runBlocking { g.study.observeHomeOverview().first() }
        assertEquals("四级", initial.activeBookName)
        assertEquals(1L, initial.activeBookId)
        assertEquals(6, initial.bookTotal)
        assertEquals(0, initial.bookLearned)
        assertEquals(6, initial.bookRemainingNew)
        assertEquals(0, initial.todayNewLearned)
        assertEquals(20, initial.dailyNewTarget)
        assertEquals(6, initial.newWordsToLearnNow)
        assertEquals(0, initial.dueReviewCount)
        assertEquals(0, initial.todayReviewsDone)
        assertEquals(0, initial.masteredCount)
        assertEquals(overview0.activeBook?.name, initial.activeBookName)
        assertEquals(overview0.dailyNewTarget, initial.dailyNewTarget)
        assertEquals(overview0.newWordsToLearnNow, initial.newWordsToLearnNow)
        assertEquals(overview0.dueReviewCount, initial.dueReviewCount)
        assertEquals(overview0.todayReviewsDone, initial.todayReviewsDone)
        assertEquals(overview0.masteredCount, initial.masteredCount)
        assertEquals("开始学习", initial.learningEntry.label)
        assertEquals("今日还可学 6 个新词", initial.learningEntry.hint)
        assertFalse(initial.reviewEntry.enabled)
        assertEquals("今日暂无到期复习", initial.reviewEntry.hint)
        assertEquals("尚未开始", cursorLabel(initial.bookCursor))

        learnToday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.GOOD, durationMs = 5000)
        waitUntilMain {
            val s = vm.state.value
            s.todayNewLearned == 4 && s.bookLearned == 4 && s.newWordsToLearnNow == 2 &&
                s.bookCursor == 4 && s.bookRemainingNew == 2 && s.bookProgressPercent == 67 &&
                s.dueReviewCount == 0 && s.todayReviewsDone == 0 && s.masteredCount == 0
        }
        val after = vm.state.value
        val overview1 = runBlocking { g.study.observeHomeOverview().first() }
        val todayCount = runBlocking { g.study.countTodayLearnedNew() }
        val todayStat = runBlocking { g.study.observeTodayStat().first() }
        val dueNow = runBlocking { g.study.observeDueCount().first() }
        val nextNew = runBlocking { g.study.getNextNewWords(1L, 50) }

        assertEquals(4, after.todayNewLearned)
        assertEquals(todayCount, after.todayNewLearned)
        assertEquals(overview1.todayNewLearned, after.todayNewLearned)
        assertEquals(overview1.dailyNewTarget, after.dailyNewTarget)
        assertEquals(overview1.newWordsToLearnNow, after.newWordsToLearnNow)
        assertEquals(overview1.dueReviewCount, after.dueReviewCount)
        assertEquals(overview1.todayReviewsDone, after.todayReviewsDone)
        assertEquals(overview1.masteredCount, after.masteredCount)
        assertEquals(2, after.newWordsToLearnNow)
        assertEquals(nextNew.size, after.newWordsToLearnNow)
        assertEquals(0, after.dueReviewCount)
        assertEquals(dueNow, after.dueReviewCount)
        assertEquals(4, todayStat?.newLearned ?: 0)
        assertEquals(0, todayStat?.reviews ?: 0)
        assertEquals(4, after.bookLearned)
        assertEquals(2, after.bookRemainingNew)
        assertEquals(4, after.bookCursor)
        assertEquals(6, after.bookTotal)
        assertEquals(67, after.bookProgressPercent)
        assertTrue(after.bookStarted)
        assertEquals("继续学习", after.learningEntry.label)
        assertEquals(LearningHintKind.AVAILABLE, after.learningEntry.kind)
        assertEquals("今日还可学 2 个新词", after.learningEntry.hint)
        assertEquals("第 4 词", cursorLabel(after.bookCursor))
        assertEquals("整本词书", unitRangeLabel(after.bookUnitRange))
    }

    @Test
    fun dueReviewCount_truncatedByDailyReviewLimit_andMasteredExcluded() {
        seedLearnedYesterday(g, bookId = 3L, wordIds = (5L..16L).toList(), rating = Rating.HARD)
        runBlocking {
            g.books.setActiveBook(3L)
            g.settings.setDailyReviewLimit(10)
        }
        val vm = newViewModel()
        waitUntilMain { vm.state.value.dueReviewCount == 10 }
        assertEquals(10, vm.state.value.dueReviewCount)
        assertEquals(10, runBlocking { g.study.observeDueCount().first() })
        assertEquals(12, runBlocking { g.study.getDueWords(100) }.size)
        assertEquals("六级", vm.state.value.activeBookName)
        assertEquals(12, vm.state.value.bookLearned)
        assertEquals(0, vm.state.value.bookRemainingNew)
        assertEquals(0, vm.state.value.todayNewLearned)
        assertEquals(0, vm.state.value.todayReviewsDone)

        // 标熟 3 个到期词：全局已掌握 +3、待复习降为 min(9, 10) = 9，且 MASTERED 不再出现在 getDueWords。
        listOf(5L, 6L, 7L).forEach { id -> runBlocking { g.study.markMastered(id) } }
        waitUntilMain {
            val s = vm.state.value
            s.masteredCount == 3 && s.dueReviewCount == 9 && s.bookMastered == 3 && s.bookLearned == 12
        }
        val state = vm.state.value
        assertEquals(9, state.dueReviewCount)
        assertEquals(3, state.masteredCount)
        assertEquals(3, state.bookMastered)
        assertEquals(12, state.bookLearned)
        val dueWords = runBlocking { g.study.getDueWords(100) }
        assertEquals(9, dueWords.size)
        assertTrue(dueWords.none { it.word.id in setOf(5L, 6L, 7L) })
        assertEquals(9, runBlocking { g.study.observeDueCount().first() })

        // 放宽每日复习上限后仍只有 9 个未掌握到期词。
        runBlocking { g.settings.setDailyReviewLimit(200) }
        waitUntilMain { vm.state.value.dueReviewCount == 9 }
        assertEquals(9, runBlocking { g.study.observeDueCount().first() })
        assertEquals(9, runBlocking { g.study.observeHomeOverview().first() }.dueReviewCount)
    }

    @Test
    fun markMastered_andResumeLearning_updateDueAndMasteredCounts() {
        seedLearnedYesterday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.HARD)
        val vm = newViewModel()
        waitUntilMain { vm.state.value.dueReviewCount == 4 }
        assertEquals(4, vm.state.value.dueReviewCount)
        assertEquals(0, vm.state.value.masteredCount)
        assertEquals(0, vm.state.value.bookMastered)
        assertEquals(4, vm.state.value.bookLearned)
        assertTrue(vm.state.value.reviewEntry.enabled)

        // 标熟到期词：待复习 -1、已掌握 +1、本书已掌握 +1，且从 getDueWords 消失。
        runBlocking { g.study.markMastered(1L) }
        waitUntilMain {
            val s = vm.state.value
            s.dueReviewCount == 3 && s.masteredCount == 1 && s.bookMastered == 1 && s.bookLearned == 4
        }
        assertEquals(1, vm.state.value.bookMastered)
        assertEquals(4, vm.state.value.bookLearned)
        assertEquals("今日待复习 3 词 · 已复习 0 次", vm.state.value.reviewEntry.hint)
        assertEquals(setOf(2L, 3L, 4L), runBlocking { g.study.getDueWords(100) }.map { it.word.id }.toSet())

        // 恢复学习：重新到期，待复习回到 4、已掌握回到 0。
        val resumed = runBlocking { g.study.resumeLearning(1L) }
        assertNotNull(resumed)
        assertEquals(CardStatus.REVIEW, resumed!!.status)
        waitUntilMain {
            val s = vm.state.value
            s.dueReviewCount == 4 && s.masteredCount == 0 && s.bookMastered == 0 && s.bookLearned == 4
        }
        assertEquals(0, vm.state.value.bookMastered)

        // 标熟未学习词：本书已学 +1（含 MASTERED）、已掌握 +1、剩余新词 -1；恢复后重新到期但已学保留。
        runBlocking { g.study.markMastered(6L) }
        waitUntilMain {
            val s = vm.state.value
            s.masteredCount == 1 && s.bookMastered == 1 && s.bookLearned == 5 &&
                s.bookRemainingNew == 1 && s.dueReviewCount == 4
        }
        assertEquals(1, vm.state.value.bookRemainingNew)
        assertEquals(4, vm.state.value.dueReviewCount)
        assertNull(runBlocking { g.study.resumeLearning(2L) }) // 非 MASTERED 不生效
        val resumed6 = runBlocking { g.study.resumeLearning(6L) }
        assertNotNull(resumed6)
        waitUntilMain {
            val s = vm.state.value
            s.masteredCount == 0 && s.bookMastered == 0 && s.dueReviewCount == 5 &&
                s.bookLearned == 5 && s.bookRemainingNew == 1
        }
        assertEquals(0, vm.state.value.bookMastered)
        assertEquals(5, vm.state.value.bookLearned)
        assertEquals(1, vm.state.value.bookRemainingNew)
    }

    @Test
    fun applyReviewAndVerifyLog_refreshTodayReviewsDoneWithRepositorySemantics() {
        seedLearnedYesterday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.HARD)
        val vm = newViewModel()
        waitUntilMain { vm.state.value.dueReviewCount == 4 }
        assertEquals(0, vm.state.value.todayNewLearned)
        assertEquals(0, vm.state.value.todayReviewsDone)

        runBlocking { g.study.applyReview(1L, Rating.GOOD, durationMs = 1200) }
        waitUntilMain {
            val s = vm.state.value
            s.todayReviewsDone == 1 && s.dueReviewCount == 3 && s.todayNewLearned == 0
        }
        assertEquals(1, vm.state.value.todayReviewsDone)
        assertEquals(3, vm.state.value.dueReviewCount)
        assertEquals(1, runBlocking { g.study.observeTodayStat().first() }?.reviews)
        assertEquals(1, runBlocking { g.study.observeHomeOverview().first() }.todayReviewsDone)

        // 验证卡只追加 REVIEW_VERIFY 日志：不改 study_state、不改 daily_stat、不改首页今日数字。
        val stateBeforeVerify = runBlocking { g.study.getStudyState(2L) }
        runBlocking { g.study.logReviewVerify(2L, correct = true, durationMs = 500) }
        Thread.sleep(80)
        idleMainLooper()
        waitUntilMain { vm.state.value.todayReviewsDone == 1 && vm.state.value.dueReviewCount == 3 }
        val todayStat = runBlocking { g.study.observeTodayStat().first() }
        assertEquals(1, todayStat?.reviews ?: 0)
        assertEquals(0, todayStat?.newLearned ?: 0)
        assertEquals(stateBeforeVerify, runBlocking { g.study.getStudyState(2L) })

        runBlocking { g.study.applyReview(2L, Rating.AGAIN, durationMs = 900) }
        val expectedDue = runBlocking { g.study.observeDueCount().first() }
        waitUntilMain {
            val s = vm.state.value
            s.todayReviewsDone == 2 && s.dueReviewCount == expectedDue
        }
        val overview = runBlocking { g.study.observeHomeOverview().first() }
        assertEquals(2, vm.state.value.todayReviewsDone)
        assertEquals(overview.dueReviewCount, vm.state.value.dueReviewCount)
        assertEquals(expectedDue, vm.state.value.dueReviewCount)
        assertEquals(2, runBlocking { g.study.observeTodayStat().first() }?.reviews)
    }

    @Test
    fun switchActiveBook_updatesHomeImmediately_forCommandAndExternalSwitch() {
        val vm = newViewModel()
        assertEquals("四级", vm.state.value.activeBookName)
        assertEquals(6, vm.state.value.newWordsToLearnNow)

        vm.onSetActiveBook(2L)
        waitUntilMain {
            val s = vm.state.value
            s.activeBookId == 2L && s.notice == "已将「中考」设为当前词书" &&
                s.activeBookName == "中考" && s.bookTotal == 4 && s.bookRemainingNew == 4 &&
                s.newWordsToLearnNow == 4 && s.bookLearned == 0 &&
                s.books.firstOrNull { it.bookId == 2L }?.isActive == true &&
                s.books.firstOrNull { it.bookId == 1L }?.isActive == false
        }
        val afterSwitch = vm.state.value
        assertEquals("中考", afterSwitch.activeBookName)
        assertEquals(4, afterSwitch.bookTotal)
        assertEquals(4, afterSwitch.bookRemainingNew)
        assertEquals(4, afterSwitch.newWordsToLearnNow)
        assertEquals(0, afterSwitch.bookLearned)
        assertEquals(0, afterSwitch.bookProgressPercent)
        assertEquals(listOf(false, true, false, false), afterSwitch.books.filter { it.bookId in 1L..4L }.map { it.isActive })

        // 其它入口（如选书页）直接 setActiveBook 时首页数据流同样自动刷新。
        runBlocking { g.books.setActiveBook(3L) }
        waitUntilMain {
            val s = vm.state.value
            s.activeBookId == 3L && s.activeBookName == "六级" && s.bookTotal == 12 &&
                s.newWordsToLearnNow == 12 &&
                s.books.firstOrNull { it.bookId == 3L }?.isActive == true &&
                s.books.firstOrNull { it.bookId == 2L }?.isActive == false
        }
        assertEquals("六级", vm.state.value.activeBookName)
        assertEquals(12, vm.state.value.bookTotal)
        assertEquals(12, vm.state.value.newWordsToLearnNow)
        assertEquals(listOf(false, false, true, false), vm.state.value.books.filter { it.bookId in 1L..4L }.map { it.isActive })
    }

    @Test
    fun resetBookProgress_refreshesProgressCountsAndUnitRange() {
        learnToday(g, bookId = 1L, wordIds = listOf(1L, 2L, 3L, 4L), rating = Rating.GOOD)
        runBlocking { g.study.markMastered(1L) }
        runBlocking { g.books.setUnitRange(1L, UnitRange(1, 3)) }
        val vm = newViewModel()
        waitUntilMain {
            val s = vm.state.value
            s.bookLearned == 4 && s.bookMastered == 1 && s.bookUnitRange == UnitRange(1, 3) &&
                s.bookRemainingNew == 2 && s.bookUnitRangeNewCount == 0 && s.newWordsToLearnNow == 0 &&
                s.bookCursor == 4 && s.bookProgressPercent == 67 && s.todayNewLearned == 4 &&
                s.masteredCount == 1
        }
        val before = vm.state.value
        assertEquals(4, before.todayNewLearned)
        assertEquals(1, before.masteredCount)
        assertEquals(2, before.bookRemainingNew)
        assertEquals(0, before.bookUnitRangeNewCount)
        assertEquals(0, before.newWordsToLearnNow)
        assertEquals(4, before.bookCursor)
        assertEquals(67, before.bookProgressPercent)
        assertEquals(LearningHintKind.NO_NEW_WORDS, before.learningEntry.kind)
        assertEquals("第 1–3 词（共 3 词）", unitRangeLabel(before.bookUnitRange))

        // 重置词书进度：仅删除只属于本书的单词状态（2、4 删除；1、3 与「中考」共有而保留），清游标与单元范围。
        runBlocking { g.books.resetBookProgress(1L) }
        waitUntilMain {
            val s = vm.state.value
            s.bookCursor == 0 && s.bookLearned == 2 && s.bookMastered == 1 &&
                s.bookRemainingNew == 4 && s.bookUnitRange == null && s.bookUnitRangeNewCount == 4 &&
                s.newWordsToLearnNow == 4 && s.bookProgressPercent == 33 &&
                s.todayNewLearned == 4 && s.masteredCount == 1
        }
        val after = vm.state.value
        assertEquals(2, after.bookLearned)
        assertEquals(1, after.bookMastered)
        assertEquals(4, after.bookRemainingNew)
        assertEquals(4, after.bookUnitRangeNewCount)
        assertEquals(4, after.newWordsToLearnNow)
        assertEquals(33, after.bookProgressPercent)
        assertNull(after.bookUnitRange)
        // 与「中考」共有的词 1/3 保留学习状态，因此 BookPlan.isStarted 仍为 true（learnedCount > 0），但游标已归 0。
        assertEquals(0, after.bookCursor)
        assertEquals("整本词书", unitRangeLabel(after.bookUnitRange))
        assertEquals("尚未开始", cursorLabel(after.bookCursor))
        assertEquals("继续学习", after.learningEntry.label)
        assertEquals("今日还可学 4 个新词", after.learningEntry.hint)
        // daily_stat 与全局已掌握不受重置影响（word 1 同时属于 zk，状态保留）。
        assertEquals(4, after.todayNewLearned)
        assertEquals(1, after.masteredCount)
        assertNotNull(runBlocking { g.study.getStudyState(1L) })
        assertNull(runBlocking { g.study.getStudyState(2L) })
        assertNotNull(runBlocking { g.study.getStudyState(3L) })
        assertNull(runBlocking { g.study.getStudyState(4L) })
        val plan = runBlocking { g.books.getActiveBookPlan() }
        assertEquals(plan?.learnedCount, after.bookLearned)
        assertEquals(plan?.masteredCount, after.bookMastered)
        assertEquals(plan?.remainingNewCount, after.bookRemainingNew)
    }

    @Test
    fun notebookVirtualBook_activeAndLearning_updatesHomeAndHandlesRemoval() {
        runBlocking {
            g.notebook.addToNotebook(3L)
            g.notebook.addToNotebook(5L)
        }
        val vm = newViewModel()
        waitUntilMain { vm.state.value.books.any { it.isNotebook } }
        val notebookBook = runBlocking { g.books.getNotebookBook() }
        assertTrue(vm.state.value.books.any { it.bookId == notebookBook.id && it.isNotebook })

        vm.onSetActiveBook(notebookBook.id)
        waitUntilMain {
            val s = vm.state.value
            s.activeBookId == notebookBook.id && s.activeBookName == "生词本" &&
                s.activeBookIsNotebook && s.bookTotal == 2 && s.bookRemainingNew == 2 &&
                s.newWordsToLearnNow == 2 && s.bookLearned == 0 && s.bookProgressPercent == 0
        }
        val active = vm.state.value
        assertEquals("生词本", active.activeBookName)
        assertTrue(active.activeBookIsNotebook)
        assertEquals(2, active.bookTotal)
        assertEquals(2, active.bookRemainingNew)
        assertEquals(2, active.newWordsToLearnNow)
        assertEquals(0, active.bookLearned)
        assertEquals(0, active.bookProgressPercent)
        assertEquals(LearningHintKind.AVAILABLE, active.learningEntry.kind)

        learnToday(g, bookId = notebookBook.id, wordIds = listOf(3L), rating = Rating.GOOD)
        waitUntilMain {
            val s = vm.state.value
            s.bookLearned == 1 && s.todayNewLearned == 1 && s.bookRemainingNew == 1 &&
                s.newWordsToLearnNow == 1 && s.bookProgressPercent == 50
        }
        val learned = vm.state.value
        assertEquals(1, learned.bookLearned)
        assertEquals(1, learned.bookRemainingNew)
        assertEquals(1, learned.newWordsToLearnNow)
        assertEquals(50, learned.bookProgressPercent)
        assertEquals("继续学习", learned.learningEntry.label)

        // 从生词本移除未学词：total 同步为 1，剩余新词/今日可学归零。
        runBlocking { g.notebook.removeFromNotebook(5L) }
        waitUntilMain {
            val s = vm.state.value
            s.bookTotal == 1 && s.bookRemainingNew == 0 && s.bookLearned == 1 &&
                s.newWordsToLearnNow == 0 && s.bookProgressPercent == 100
        }
        val afterRemove = vm.state.value
        assertEquals(1, afterRemove.bookTotal)
        assertEquals(1, afterRemove.bookLearned)
        assertEquals(0, afterRemove.bookRemainingNew)
        assertEquals(0, afterRemove.newWordsToLearnNow)
        assertEquals(100, afterRemove.bookProgressPercent)
        assertEquals(LearningHintKind.NO_NEW_WORDS, afterRemove.learningEntry.kind)
    }

    @Test
    fun deletedCustomBook_andInvalidActiveBook_showEmptyWithoutCrash() {
        val vm = newViewModel()
        val imported = runBlocking {
            g.books.importCustomBook(
                CustomBookImportRequest(
                    name = "我的词书",
                    entries = listOf(
                        CustomBookEntry("apple", "n. 苹果"),
                        CustomBookEntry("zealous", "a. 热心的"),
                    ),
                ),
            )
        }
        val customId = imported.book.id
        vm.onSetActiveBook(customId)
        waitUntilMain {
            val s = vm.state.value
            s.activeBookId == customId && s.activeBookName == "我的词书" && s.newWordsToLearnNow == 2
        }
        assertEquals("我的词书", vm.state.value.activeBookName)
        assertEquals(2, vm.state.value.newWordsToLearnNow)

        runBlocking { g.books.deleteCustomBook(customId) }
        waitUntilMain {
            val s = vm.state.value
            s.phase == HomePhase.EMPTY && s.books.none { it.bookId == customId }
        }
        assertNull(vm.state.value.activeBookId)
        assertNull(vm.state.value.activeBookName)
        assertNull(runBlocking { g.settings.getSettings().activeBookId })
        assertTrue(vm.state.value.books.none { it.bookId == customId })

        // active_book_id 指向不存在的词书：不崩溃，保持 EMPTY。
        runBlocking { g.settings.setActiveBookId(99999L) }
        Thread.sleep(80)
        idleMainLooper()
        waitUntilMain { vm.state.value.phase == HomePhase.EMPTY }
        assertNull(vm.state.value.activeBookId)
        assertEquals(HomePhase.EMPTY, vm.state.value.phase)

        vm.onSetActiveBook(1L)
        waitUntilMain {
            val s = vm.state.value
            s.phase == HomePhase.CONTENT && s.activeBookId == 1L && s.activeBookName == "四级" &&
                s.newWordsToLearnNow == 6
        }
        assertEquals("四级", vm.state.value.activeBookName)
    }

    @Test
    fun emptyBookActive_remainsContentWithEmptyBookHint_andCanSwitchAway() {
        runBlocking { g.books.setActiveBook(4L) }
        val vm = newViewModel()
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT }
        val state = vm.state.value
        assertEquals("空词书", state.activeBookName)
        assertEquals(0, state.bookTotal)
        assertEquals(0f, state.bookProgress, 0f)
        assertEquals(0, state.bookProgressPercent)
        assertEquals(0, state.newWordsToLearnNow)
        assertEquals(0, state.bookRemainingNew)
        assertEquals(0, state.bookMastered)
        assertEquals(0, state.dueReviewCount)
        assertEquals(LearningHintKind.EMPTY_BOOK, state.learningEntry.kind)
        assertTrue(state.learningEntry.enabled)
        assertEquals("当前词书暂无单词，可切换词书或去词书页管理", state.learningEntry.hint)
        assertEquals("整本词书", unitRangeLabel(state.bookUnitRange))
        assertEquals("尚未开始", cursorLabel(state.bookCursor))
        assertEquals("四级", state.books.first { it.bookId == 1L }.name)

        vm.onSetActiveBook(1L)
        waitUntilMain {
            val s = vm.state.value
            s.activeBookId == 1L && s.activeBookName == "四级" && s.newWordsToLearnNow == 6 &&
                s.learningEntry.kind == LearningHintKind.AVAILABLE
        }
        assertEquals("四级", vm.state.value.activeBookName)
        assertEquals(6, vm.state.value.newWordsToLearnNow)
        assertEquals(LearningHintKind.AVAILABLE, vm.state.value.learningEntry.kind)
    }

    @Test
    fun timezoneSwitch_recomputesDueBoundaryAndDateLabel() {
        // dueAt = 2026-12-20T10:00:00Z：
        // 上海 12-20 18:00，今天本地 24:00 = 16:00Z → 到期；纽约 12-19 05:00 EST，次日零点 = 12-20T05:00Z → 未到期；
        // UTC 12-20 10:00，次日零点 = 12-21T00:00Z → 到期。
        val boundary = 1797760800000L
        runBlocking {
            g.db.studyDao().upsertStates(
                listOf(
                    StudyStateEntity(
                        wordId = 1L,
                        status = CardStatus.REVIEW.dbValue,
                        stability = 5.0,
                        difficulty = 5.0,
                        dueAt = boundary,
                        lastReviewAt = HOME_T0 - HOME_DAY_MS,
                        reps = 2,
                        lapses = 0,
                    ),
                ),
            )
        }
        val vm = newViewModel()
        waitUntilMain { vm.state.value.phase == HomePhase.CONTENT && vm.state.value.dueReviewCount == 1 }
        assertEquals(1, vm.state.value.dueReviewCount)
        assertEquals("2026年12月20日 周日", vm.state.value.dateLabel)
        assertEquals(1, runBlocking { g.study.observeDueCount().first() })

        g.clock.zone = ZoneId.of("America/New_York")
        runBlocking { g.settings.setDailyNew(21) }
        waitUntilMain {
            val s = vm.state.value
            s.dueReviewCount == 0 && s.dateLabel == "2026年12月19日 周六" && s.dailyNewTarget == 21
        }
        assertEquals(0, vm.state.value.dueReviewCount)
        assertEquals(21, vm.state.value.dailyNewTarget)
        assertEquals(0, runBlocking { g.study.observeDueCount().first() })

        g.clock.zone = ZoneId.of("UTC")
        runBlocking { g.settings.setDailyNew(22) }
        waitUntilMain {
            val s = vm.state.value
            s.dueReviewCount == 1 && s.dateLabel == "2026年12月20日 周日" && s.dailyNewTarget == 22
        }
        assertEquals(1, vm.state.value.dueReviewCount)
        assertEquals(22, vm.state.value.dailyNewTarget)
        assertEquals(1, runBlocking { g.study.observeHomeOverview().first() }.dueReviewCount)
    }
}
