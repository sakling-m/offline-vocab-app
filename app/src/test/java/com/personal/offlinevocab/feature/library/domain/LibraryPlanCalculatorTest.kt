package com.personal.offlinevocab.feature.library.domain

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.UnitRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 学习计划纯计算与单元范围输入校验的 JVM 单测。 */
class LibraryPlanCalculatorTest {

    private fun book(
        id: Long = 5,
        total: Int = 100,
        source: BookSource = BookSource.IMPORT,
        isCustom: Boolean = true,
        code: String = "custom-5",
        name: String = "我的词书",
    ) = Book(id = id, code = code, name = name, total = total, isCustom = isCustom, source = source, createdAt = 1000L)

    @Test
    fun summarize_usesBookPlanSettingsAndTodayStat() {
        val plan = BookPlan(
            book = book(),
            cursor = 12,
            startedAt = 100L,
            learnedCount = 20,
            masteredCount = 5,
            remainingNewCount = 80,
            unitRange = UnitRange(11, 60),
            unitRangeNewCount = 30,
        )
        val settings = AppSettings(dailyNew = 20, dailyReviewLimit = 150)
        val today = DailyStat(day = "2026-12-20", newLearned = 5, reviews = 12)

        val summary = LibraryPlanCalculator.summarize(plan, settings, today, isActive = true)

        assertEquals(5L, summary.bookId)
        assertEquals("我的词书", summary.bookName)
        assertEquals(BookType.CUSTOM, summary.bookType)
        assertEquals(BookSource.IMPORT, summary.bookSource)
        assertTrue(summary.isActive)
        assertFalse(summary.isNotebook)
        assertEquals(100, summary.totalWords)
        assertEquals(20, summary.learnedCount)
        assertEquals(5, summary.masteredCount)
        assertEquals(80, summary.remainingNewCount)
        assertEquals(20, summary.progressPercent)
        assertEquals(UnitRange(11, 60), summary.unitRange)
        assertEquals(30, summary.unitRangeNewCount)
        assertEquals(20, summary.dailyNewTarget)
        assertEquals(5, summary.todayNewLearned)
        assertEquals(15, summary.todayNewRemaining)
        assertEquals(15, summary.newWordsAvailableToday) // min(30, 15)
        assertEquals(150, summary.dailyReviewLimit)
        assertEquals(12, summary.todayReviewsDone)
        assertEquals(2, summary.estimatedDays) // ceil(30 / 20)
        assertFalse(summary.isFinished)
        assertTrue(summary.canStartLearning)
    }

    @Test
    fun summarize_finishedRange_areaAndEmptyNotebook() {
        val finishedPlan = BookPlan(
            book = book(total = 10, source = BookSource.ECDICT, isCustom = false, code = "cet4", name = "四级"),
            learnedCount = 10,
            masteredCount = 3,
            remainingNewCount = 0,
            unitRange = UnitRange(1, 10),
            unitRangeNewCount = 0,
        )
        val finished = LibraryPlanCalculator.summarize(finishedPlan, AppSettings(dailyNew = 20), null, isActive = false)
        assertNull(finished.estimatedDays)
        assertTrue(finished.isFinished)
        assertEquals(100, finished.progressPercent)
        assertFalse(finished.isActive)
        assertEquals(BookType.BUILTIN, finished.bookType)

        val emptyNotebook = BookPlan(
            book = book(id = 9, total = 0, source = BookSource.NOTEBOOK, isCustom = false, code = "notebook", name = "生词本"),
            unitRangeNewCount = 0,
        )
        val notebook = LibraryPlanCalculator.summarize(emptyNotebook, AppSettings(dailyNew = 20), null, isActive = true)
        assertTrue(notebook.isNotebook)
        assertEquals(BookType.NOTEBOOK, notebook.bookType)
        assertFalse(notebook.canStartLearning)
        assertFalse(notebook.isFinished)
        assertNull(notebook.estimatedDays)
        assertEquals(0, notebook.progressPercent)
    }

    @Test
    fun summarize_roundsProgressAndClampsQuotaAtZero() {
        val plan = BookPlan(
            book = book(total = 3),
            learnedCount = 2,
            remainingNewCount = 1,
            unitRangeNewCount = 1,
        )
        val summary = LibraryPlanCalculator.summarize(
            plan = plan,
            settings = AppSettings(dailyNew = 4),
            todayStat = DailyStat(day = "d", newLearned = 9),
            isActive = false,
        )
        assertEquals(67, summary.progressPercent)
        assertEquals(0, summary.todayNewRemaining)
        assertEquals(0, summary.newWordsAvailableToday)
        assertEquals(1, summary.estimatedDays)
    }

    @Test
    fun validateRangeInput_acceptsValidAndReportsEachError() {
        val ok = LibraryPlanCalculator.validateRangeInput(" 2 ", " 3 ", totalWords = 4)
        assertTrue(ok.isValid)
        assertEquals(UnitRange(2, 3), ok.range)
        assertNull(ok.error)

        assertEquals(UnitRange(1, 4), LibraryPlanCalculator.validateRangeInput("1", "4", 4).range)

        assertEquals(UnitRangeInputError.BOOK_EMPTY, LibraryPlanCalculator.validateRangeInput("1", "1", 0).error)
        assertEquals(UnitRangeInputError.EMPTY_INPUT, LibraryPlanCalculator.validateRangeInput("", "3", 4).error)
        assertEquals(UnitRangeInputError.EMPTY_INPUT, LibraryPlanCalculator.validateRangeInput("1", "  ", 4).error)
        assertEquals(UnitRangeInputError.NOT_A_NUMBER, LibraryPlanCalculator.validateRangeInput("a", "3", 4).error)
        assertEquals(UnitRangeInputError.NOT_A_NUMBER, LibraryPlanCalculator.validateRangeInput("1", "3.5", 4).error)
        assertEquals(UnitRangeInputError.START_TOO_SMALL, LibraryPlanCalculator.validateRangeInput("0", "3", 4).error)
        assertEquals(UnitRangeInputError.END_EXCEEDS_TOTAL, LibraryPlanCalculator.validateRangeInput("1", "5", 4).error)
        assertEquals(UnitRangeInputError.START_AFTER_END, LibraryPlanCalculator.validateRangeInput("4", "2", 4).error)
    }

    @Test
    fun rangeErrorMessagesAreSpecific() {
        assertTrue(LibraryPlanCalculator.rangeErrorMessage(UnitRangeInputError.END_EXCEEDS_TOTAL, 4).contains("4"))
        assertTrue(LibraryPlanCalculator.rangeErrorMessage(UnitRangeInputError.START_AFTER_END, 4).contains("不能大于"))
        assertTrue(LibraryPlanCalculator.rangeErrorMessage(UnitRangeInputError.BOOK_EMPTY, 0).contains("暂无单词"))
    }
}
