package com.personal.offlinevocab.feature.home.domain

import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.UnitRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A14a 首页纯 Kotlin 逻辑单测（JUnit4，纯 JVM，无 Robolectric）。 */
class HomeDashboardLogicTest {

    private fun book(
        id: Long = 1,
        code: String = "cet4",
        name: String = "四级",
        total: Int = 6,
        source: BookSource = BookSource.ECDICT,
    ) = Book(id = id, code = code, name = name, total = total, isCustom = false, source = source)

    private fun plan(
        book: Book = book(),
        cursor: Int = 0,
        startedAt: Long? = null,
        learnedCount: Int = 0,
        masteredCount: Int = 0,
        remainingNewCount: Int = 6,
        unitRange: UnitRange? = null,
        unitRangeNewCount: Int = remainingNewCount,
    ) = BookPlan(
        book = book,
        cursor = cursor,
        startedAt = startedAt,
        learnedCount = learnedCount,
        masteredCount = masteredCount,
        remainingNewCount = remainingNewCount,
        unitRange = unitRange,
        unitRangeNewCount = unitRangeNewCount,
    )

    @Test
    fun homePhase_nullPlanIsEmpty_nonNullPlanIsContent() {
        assertEquals(HomePhase.EMPTY, homePhase(null))
        assertEquals(HomePhase.CONTENT, homePhase(plan()))
    }

    @Test
    fun dailyQuotaRemaining_clampsAtZero() {
        assertEquals(20, dailyQuotaRemaining(todayNewLearned = 0, dailyNewTarget = 20))
        assertEquals(15, dailyQuotaRemaining(todayNewLearned = 5, dailyNewTarget = 20))
        assertEquals(0, dailyQuotaRemaining(todayNewLearned = 20, dailyNewTarget = 20))
        assertEquals(0, dailyQuotaRemaining(todayNewLearned = 25, dailyNewTarget = 20))
        assertEquals(0, dailyQuotaRemaining(todayNewLearned = 0, dailyNewTarget = 0))
    }

    @Test
    fun progressPercent_roundsAndClamps() {
        assertEquals(0, progressPercent(0f))
        assertEquals(100, progressPercent(1f))
        assertEquals(33, progressPercent(1f / 3f))
        assertEquals(67, progressPercent(2f / 3f))
        assertEquals(17, progressPercent(1f / 6f))
        assertEquals(67, progressPercent(4f / 6f))
        assertEquals(50, progressPercent(0.5f))
        assertEquals(100, progressPercent(1.5f))
        assertEquals(0, progressPercent(-0.2f))
        assertEquals(0, progressPercent(Float.NaN))
    }

    @Test
    fun bookProgress_unitRange_andCursorLabels() {
        assertEquals("已学 4 / 6 词 · 67%", bookProgressText(learnedCount = 4, total = 6, percent = 67))
        assertEquals("已学 0 / 0 词 · 0%", bookProgressText(learnedCount = 0, total = 0, percent = 0))
        assertEquals("已学 0 / 6 词 · 100%", bookProgressText(learnedCount = -1, total = 6, percent = 200))

        assertEquals("整本词书", unitRangeLabel(null))
        assertEquals("第 1–100 词（共 100 词）", unitRangeLabel(UnitRange(1, 100)))
        assertEquals("第 3–3 词（共 1 词）", unitRangeLabel(UnitRange(3, 3)))

        assertEquals("尚未开始", cursorLabel(0))
        assertEquals("尚未开始", cursorLabel(-2))
        assertEquals("第 4 词", cursorLabel(4))
    }

    @Test
    fun formatHomeDate_usesInjectedZoneAndLocalCalendarDay() {
        // HOME_T0 = 2026-12-20 10:00 +08:00 = 2026-12-20T02:00:00Z = 2026-12-19 21:00 纽约
        val shanghai = ZoneId.of("Asia/Shanghai")
        val utc = ZoneId.of("UTC")
        val newYork = ZoneId.of("America/New_York")
        assertEquals("2026年12月20日 周日", formatHomeDate(1797732000000L, shanghai))
        assertEquals("2026年12月20日 周日", formatHomeDate(1797732000000L, utc))
        assertEquals("2026年12月19日 周六", formatHomeDate(1797732000000L, newYork))

        // 2026-12-20T16:00:00Z：上海已是 12-21 周一，UTC/纽约仍为 12-20 周日。
        val boundary = 1797782400000L
        assertEquals("2026年12月21日 周一", formatHomeDate(boundary, shanghai))
        assertEquals("2026年12月20日 周日", formatHomeDate(boundary, utc))
        assertEquals("2026年12月20日 周日", formatHomeDate(boundary, newYork))
    }

    @Test
    fun bookOptions_mapsOrderActiveFlagAndPercent() {
        val cet4 = plan(book = book(id = 1, code = "cet4", name = "四级", total = 6))
        val zk = plan(
            book = book(id = 2, code = "zk", name = "中考", total = 4),
            learnedCount = 2,
            masteredCount = 1,
            remainingNewCount = 2,
        )
        val notebook = plan(
            book = book(id = 5, code = "notebook", name = "生词本", total = 2, source = BookSource.NOTEBOOK),
            learnedCount = 0,
            remainingNewCount = 2,
        )
        val options = bookOptions(listOf(cet4, zk, notebook), activeBookId = 2L)
        assertEquals(listOf(1L, 2L, 5L), options.map { it.bookId })
        assertEquals(listOf("四级", "中考", "生词本"), options.map { it.name })
        assertEquals(listOf(false, true, false), options.map { it.isActive })
        assertEquals(listOf(false, false, true), options.map { it.isNotebook })
        assertEquals(listOf(0, 50, 0), options.map { it.progressPercent })
        assertEquals(listOf(6, 4, 2), options.map { it.total })
        assertEquals(listOf(0, 2, 0), options.map { it.learnedCount })

        val noActive = bookOptions(listOf(cet4, zk), activeBookId = null)
        assertTrue(noActive.none { it.isActive })
    }

    @Test
    fun mapHomeData_content_copiesOverviewAndPlanFields() {
        val range = UnitRange(1, 4)
        val activeBook = book(id = 1, name = "四级", total = 6)
        val activePlan = plan(
            book = activeBook,
            cursor = 3,
            startedAt = 1797732000000L,
            learnedCount = 4,
            masteredCount = 1,
            remainingNewCount = 2,
            unitRange = range,
            unitRangeNewCount = 1,
        )
        val otherPlan = plan(book = book(id = 2, code = "zk", name = "中考", total = 4), remainingNewCount = 4)
        val overview = HomeOverview(
            activeBook = activeBook,
            activeBookPlan = activePlan,
            todayNewLearned = 5,
            dailyNewTarget = 20,
            newWordsToLearnNow = 2,
            dueReviewCount = 3,
            todayReviewsDone = 2,
            masteredCount = 4,
        )
        val state = mapHomeData(
            overview = overview,
            books = listOf(activePlan, otherPlan),
            dateLabel = "2026年12月20日 周日",
            switchingBookId = 2L,
            learningBusy = true,
            notice = "提示文案",
        )
        assertEquals(HomePhase.CONTENT, state.phase)
        assertEquals("2026年12月20日 周日", state.dateLabel)
        assertEquals(1L, state.activeBookId)
        assertEquals("四级", state.activeBookName)
        assertFalse(state.activeBookIsNotebook)
        assertEquals(6, state.bookTotal)
        assertEquals(4, state.bookLearned)
        assertEquals(1, state.bookMastered)
        assertEquals(2, state.bookRemainingNew)
        assertEquals(3, state.bookCursor)
        assertEquals(range, state.bookUnitRange)
        assertEquals(1, state.bookUnitRangeNewCount)
        assertEquals(4f / 6f, state.bookProgress, 0.0001f)
        assertEquals(67, state.bookProgressPercent)
        assertTrue(state.bookStarted)
        assertEquals(5, state.todayNewLearned)
        assertEquals(20, state.dailyNewTarget)
        assertEquals(15, state.remainingDailyQuota)
        assertEquals(2, state.newWordsToLearnNow)
        assertEquals(3, state.dueReviewCount)
        assertEquals(2, state.todayReviewsDone)
        assertEquals(4, state.masteredCount)
        assertEquals(2L, state.switchingBookId)
        assertTrue(state.learningBusy)
        assertEquals("提示文案", state.notice)
        assertNull(state.errorMessage)
        assertEquals(2, state.books.size)
        assertEquals(listOf(true, false), state.books.map { it.isActive })
        assertEquals(listOf(67, 0), state.books.map { it.progressPercent })

        val learning = state.learningEntry
        assertTrue(learning.enabled)
        assertEquals("继续学习", learning.label)
        assertEquals(LearningHintKind.AVAILABLE, learning.kind)
        assertEquals("今日还可学 2 个新词", learning.hint)
        val review = state.reviewEntry
        assertTrue(review.enabled)
        assertEquals("开始复习", review.label)
        assertEquals("今日待复习 3 词 · 已复习 2 次", review.hint)
    }

    @Test
    fun mapHomeData_empty_whenNoActiveBookOrPlan() {
        val books = listOf(plan(book = book(id = 1, name = "四级", total = 6)))
        val state = mapHomeData(
            overview = HomeOverview(
                activeBook = null,
                activeBookPlan = null,
                dueReviewCount = 2,
                masteredCount = 1,
            ),
            books = books,
            dateLabel = "2026年12月20日 周日",
            notice = "尚未选书",
        )
        assertEquals(HomePhase.EMPTY, state.phase)
        assertNull(state.activeBookId)
        assertNull(state.activeBookName)
        assertFalse(state.hasActiveBook)
        assertEquals(0, state.bookTotal)
        assertEquals(0f, state.bookProgress, 0f)
        assertFalse(state.bookStarted)
        assertEquals("尚未选书", state.notice)
        assertNull(state.errorMessage)
        assertEquals(1, state.books.size)
        assertFalse(state.books.single().isActive)
        // 未选书时学习入口不可用且给出引导文案（首页实际渲染 EMPTY 空态而不是该按钮）。
        val learning = state.learningEntry
        assertFalse(learning.enabled)
        assertEquals(LearningHintKind.NO_BOOK, learning.kind)
        assertEquals("请先选择词书", learning.hint)
        assertEquals("开始学习", learning.label)

        // 仅有 activeBook 但无 plan（或仅有 plan 无 activeBook 的非一致输入）也不崩溃。
        val onlyBook = mapHomeData(
            overview = HomeOverview(activeBook = book(id = 7, name = "孤立书"), activeBookPlan = null),
            books = emptyList(),
            dateLabel = "d",
        )
        assertEquals(HomePhase.EMPTY, onlyBook.phase)
        assertNull(onlyBook.activeBookId)
    }

    @Test
    fun evaluateLearningEntry_noBook_disabled() {
        val entry = evaluateLearningEntry(
            hasActiveBook = false,
            bookTotal = 6,
            bookStarted = true,
            todayNewLearned = 0,
            dailyNewTarget = 20,
            newWordsToLearnNow = 6,
        )
        assertFalse(entry.enabled)
        assertEquals(LearningHintKind.NO_BOOK, entry.kind)
        assertEquals("开始学习", entry.label)
        assertEquals("请先选择词书", entry.hint)
    }

    @Test
    fun evaluateLearningEntry_labelsHintsAndAvailability() {
        val fresh = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 6,
            bookStarted = false,
            todayNewLearned = 0,
            dailyNewTarget = 20,
            newWordsToLearnNow = 6,
        )
        assertEquals("开始学习", fresh.label)
        assertEquals("今日还可学 6 个新词", fresh.hint)
        assertEquals(LearningHintKind.AVAILABLE, fresh.kind)
        assertTrue(fresh.enabled)

        val started = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 6,
            bookStarted = true,
            todayNewLearned = 4,
            dailyNewTarget = 20,
            newWordsToLearnNow = 2,
        )
        assertEquals("继续学习", started.label)
        assertEquals("今日还可学 2 个新词", started.hint)
        assertEquals(LearningHintKind.AVAILABLE, started.kind)
        assertTrue(started.enabled)

        val quotaDone = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 6,
            bookStarted = true,
            todayNewLearned = 20,
            dailyNewTarget = 20,
            newWordsToLearnNow = 0,
        )
        assertEquals("继续学习", quotaDone.label)
        assertEquals("今日新词目标已完成（20 / 20），仍可进入学习页查看", quotaDone.hint)
        assertEquals(LearningHintKind.QUOTA_EXHAUSTED, quotaDone.kind)
        assertTrue(quotaDone.enabled)

        val overQuota = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 6,
            bookStarted = true,
            todayNewLearned = 25,
            dailyNewTarget = 20,
            newWordsToLearnNow = 0,
        )
        assertEquals("今日新词目标已完成（25 / 20），仍可进入学习页查看", overQuota.hint)
        assertEquals(LearningHintKind.QUOTA_EXHAUSTED, overQuota.kind)

        val noNew = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 6,
            bookStarted = true,
            todayNewLearned = 3,
            dailyNewTarget = 20,
            newWordsToLearnNow = 0,
        )
        assertEquals("当前词书暂无更多新词，可进入学习页查看或切换词书", noNew.hint)
        assertEquals(LearningHintKind.NO_NEW_WORDS, noNew.kind)
        assertTrue(noNew.enabled)

        val emptyBook = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 0,
            bookStarted = false,
            todayNewLearned = 0,
            dailyNewTarget = 20,
            newWordsToLearnNow = 0,
        )
        assertEquals("开始学习", emptyBook.label)
        assertEquals("当前词书暂无单词，可切换词书或去词书页管理", emptyBook.hint)
        assertEquals(LearningHintKind.EMPTY_BOOK, emptyBook.kind)
        assertTrue(emptyBook.enabled)

        // 空词书优先于额度用尽（避免同时提示今日已完成造成误解）。
        val emptyAndDone = evaluateLearningEntry(
            hasActiveBook = true,
            bookTotal = 0,
            bookStarted = true,
            todayNewLearned = 20,
            dailyNewTarget = 20,
            newWordsToLearnNow = 0,
        )
        assertEquals(LearningHintKind.EMPTY_BOOK, emptyAndDone.kind)
    }

    @Test
    fun evaluateReviewEntry_dueVsNoDue() {
        val due = evaluateReviewEntry(dueReviewCount = 4, todayReviewsDone = 0)
        assertTrue(due.enabled)
        assertEquals("开始复习", due.label)
        assertEquals("今日待复习 4 词 · 已复习 0 次", due.hint)

        val dueAfterSomeDone = evaluateReviewEntry(dueReviewCount = 2, todayReviewsDone = 3)
        assertTrue(dueAfterSomeDone.enabled)
        assertEquals("今日待复习 2 词 · 已复习 3 次", dueAfterSomeDone.hint)

        val none = evaluateReviewEntry(dueReviewCount = 0, todayReviewsDone = 0)
        assertFalse(none.enabled)
        assertEquals("开始复习", none.label)
        assertEquals("今日暂无到期复习", none.hint)

        val noneAfterDone = evaluateReviewEntry(dueReviewCount = 0, todayReviewsDone = 3)
        assertFalse(noneAfterDone.enabled)
        assertEquals("今日暂无到期复习 · 已完成 3 次复习", noneAfterDone.hint)

        val negative = evaluateReviewEntry(dueReviewCount = -1, todayReviewsDone = -2)
        assertFalse(negative.enabled)
        assertEquals("今日暂无到期复习", negative.hint)
    }

    @Test
    fun noticeHelpers_trimAndFallback() {
        assertEquals("已将「中考」设为当前词书", switchBookNotice("中考"))
        assertEquals("切换当前词书失败：词书 9 不存在", switchBookErrorNotice("词书 9 不存在"))
        assertEquals("切换当前词书失败：未知错误", switchBookErrorNotice(null))
        assertEquals("切换当前词书失败：未知错误", switchBookErrorNotice("   "))
        assertEquals("无法开始学习：写入失败", startLearningErrorNotice("写入失败"))
        assertEquals("无法开始学习：未知错误", startLearningErrorNotice(""))
    }
}
