package com.personal.offlinevocab.core

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.Book
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SessionConfig
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.model.WordSource
import com.personal.offlinevocab.ui.nav.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A01 公共契约的静态约束测试（无业务实现）。 */
class CoreContractsTest {

    @Test
    fun enumDbValues_matchSchemaSpec() {
        assertEquals("ecdict", WordSource.ECDICT.dbValue)
        assertEquals("import", WordSource.IMPORT.dbValue)
        assertEquals(WordSource.IMPORT, WordSource.fromDbValue("import"))
        assertEquals(WordSource.ECDICT, WordSource.fromDbValue("unknown"))

        assertEquals("MANUAL", MasteredBy.MANUAL.dbValue)
        assertEquals("GRADUATED", MasteredBy.GRADUATED.dbValue)
        assertNull(MasteredBy.fromDbValue(null))

        assertEquals(
            listOf("LEARNING", "REVIEW", "RELEARNING", "MASTERED"),
            CardStatus.entries.map { it.dbValue },
        )
        assertEquals(listOf(1, 2, 3, 4), Rating.entries.map { it.value })
        assertEquals(Rating.GOOD, Rating.fromValue(3))
        assertNull(Rating.fromValue(0))

        assertEquals(
            listOf("LEARN", "REVIEW", "REVIEW_VERIFY"),
            SessionType.entries.map { it.dbValue },
        )
        assertEquals(
            listOf("INTRO", "CHOICE_MEANING", "LISTEN_CHOICE", "SPELL", "SPELL_HINT"),
            Gate.entries.map { it.dbValue },
        )
        for (gate in Gate.entries) assertEquals(gate, Gate.fromDbValue(gate.dbValue))

        assertEquals("system", ThemeMode.SYSTEM.dbValue)
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromDbValue(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromDbValue("dark"))
    }

    @Test
    fun bookSourceAndType_areConsistent() {
        assertEquals("notebook", com.personal.offlinevocab.core.model.NOTEBOOK_BOOK_CODE)
        val builtin = Book(1, "cet4", "四级", 100, source = BookSource.ECDICT)
        assertEquals(BookType.BUILTIN, builtin.type)
        assertFalse(builtin.isCustom)
        assertFalse(builtin.isNotebook)

        val custom = Book(9, "custom-1", "我的词书", 20, isCustom = true, source = BookSource.BBDC_EXPORT, createdAt = 1L)
        assertEquals(BookType.CUSTOM, custom.type)
        assertTrue(custom.isCustom)

        val notebook = Book(10, "notebook", "生词本", 5, source = BookSource.NOTEBOOK)
        assertEquals(BookType.NOTEBOOK, notebook.type)
        assertTrue(notebook.isNotebook)
        assertEquals(BookSource.BBDC_EXPORT, BookSource.fromDbValue("bbdc_export"))
    }

    @Test
    fun settingsDefaults_matchBlueprintTable() {
        val d = AppSettings.DEFAULTS
        assertNull(d.activeBookId)
        assertEquals(20, d.dailyNew)
        assertEquals(200, d.dailyReviewLimit)
        assertTrue(d.autoPronounce)
        assertEquals(1.0f, d.speechRate)
        assertFalse(d.showEnglishDefinition)
        assertEquals(ThemeMode.SYSTEM, d.themeMode)
        assertEquals(1.0f, d.fontScale)
        assertEquals("system", d.fontFamily)
        assertEquals(3, d.passStreak)
        assertEquals(0, d.autoGraduateThresholdDays)
        assertFalse(d.onboardingDone)
        assertTrue(d.onlineLookupEnabled)
        assertFalse(d.onlineLookupAuto)
        assertEquals(2, d.listenIntervalSeconds)
        assertTrue(d.listenKeepScreenOn)
        assertFalse(d.simpleMode)
        assertFalse(d.reminderEnabled)
        assertEquals(1200, d.reminderMinutes)
    }

    @Test
    fun wordHelpers_useFirstTranslationLine() {
        val word = Word(
            id = 42,
            spelling = "apple",
            translation = "  n. 苹果\n\n n. 苹果树  \n",
        )
        assertEquals(listOf("n. 苹果", "n. 苹果树"), word.translationLines())
        assertEquals("n. 苹果", word.firstTranslationLine())
        assertEquals(WordSource.ECDICT, word.source)
        assertEquals("", Word(id = 1, spelling = "x", translation = "").firstTranslationLine())
    }

    @Test
    fun unitRange_isInclusiveAndValidated() {
        val range = UnitRange(1, 10)
        assertEquals(10, range.count)
        assertTrue(1 in range)
        assertTrue(10 in range)
        assertFalse(11 in range)
        var threw = false
        try {
            UnitRange(5, 4)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun sessionDefaults_matchV22Constants() {
        val c = SessionConfig()
        assertEquals(4, c.groupSize)
        assertEquals(3, c.passStreak)
        assertEquals(2, c.requeueGapCorrect)
        assertEquals(3, c.requeueGapWrong)
        assertEquals(8, c.maxWrong)
        assertEquals(4, c.optionCount)
        assertTrue(c.ttsAvailable)
        assertNull(c.seed)
        assertEquals(SpellVerdict.Exact, SpellVerdict.Exact)
    }

    @Test
    fun routes_buildAndParseWordListAndLookup() {
        assertEquals("word/12", Routes.word(12))
        assertEquals("books/3", Routes.bookDetail(3))
        assertEquals("books/3/plan", Routes.bookPlan(3))
        assertEquals("wordlist/spell/book-7", Routes.wordList(WordListMode.SPELL, WordListScope.Book(7)))
        assertEquals("wordlist/listen/book-5", Routes.wordListForBook(WordListMode.LISTEN, 5))
        assertEquals("wordlist/browse/notebook", Routes.wordList(WordListMode.BROWSE, WordListScope.Notebook))
        assertEquals(WordListMode.FILTER, Routes.parseWordListMode("filter"))
        assertNull(Routes.parseWordListMode("unknown"))
        assertEquals(WordListScope.Book(7), Routes.parseWordListScope("book-7"))
        assertEquals(WordListScope.All, Routes.parseWordListScope("all"))
        assertEquals(WordListScope.Notebook, Routes.parseWordListScope("notebook"))
        assertEquals(WordListScope.WrongWords, Routes.parseWordListScope("wrong"))
        assertNull(Routes.parseWordListScope("book-abc"))

        val built = Routes.lookup("  take off / 起飞 ")
        assertTrue(built.startsWith("lookup?q="))
        val raw = built.removePrefix("lookup?q=")
        assertEquals("take off / 起飞", Routes.decodeQuery(raw))
        assertEquals("lookup?q=", Routes.lookup(null))
        assertEquals("lookup?q=", Routes.lookup("   "))
        assertEquals("", Routes.decodeQuery(null))
    }

    @Test
    fun wordListQuery_defaultsToAll() {
        val q = WordListQuery()
        assertNull(q.bookId)
        assertEquals(WordFilter.ALL, q.filter)
        assertNull(q.unitRange)
    }

    @Test
    fun appClock_defaultsComputeLocalDayBoundaries() {
        val zone = ZoneId.of("Asia/Shanghai")
        // 2026-12-20 10:30:00 +08:00
        val fixedNow = 1797733800000L
        val clock = object : AppClock {
            override fun now(): Long = fixedNow
            override fun zoneId(): ZoneId = zone
        }
        assertEquals("2026-12-20", clock.localDayString(fixedNow))
        val start = clock.startOfLocalDay(fixedNow)
        val next = clock.startOfNextLocalDay(fixedNow)
        assertEquals("2026-12-20", clock.localDayString(start))
        assertEquals("2026-12-21", clock.localDayString(next))
        assertEquals(24L * 60 * 60 * 1000, next - start)
        assertEquals(next - 1, clock.endOfLocalDay(fixedNow))
        assertNotNull(start)
    }
}
