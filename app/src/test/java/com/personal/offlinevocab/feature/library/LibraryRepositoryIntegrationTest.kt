package com.personal.offlinevocab.feature.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.BookPlan
import com.personal.offlinevocab.core.model.BookSource
import com.personal.offlinevocab.core.model.BookType
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.CustomBookImportResult
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordSource
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import com.personal.offlinevocab.feature.library.domain.LibraryPlanCalculator
import com.personal.offlinevocab.feature.library.domain.PlanSummary
import com.personal.offlinevocab.feature.library.importer.CustomBookImportParser
import com.personal.offlinevocab.feature.library.importer.ImportRules
import com.personal.offlinevocab.feature.library.importer.ImportSource
import com.personal.offlinevocab.feature.library.importer.ImportValidationError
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

private const val A07_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00

private class A07FakeClock(var current: Long = A07_T0, private val zone: ZoneId = ZoneId.of("Asia/Shanghai")) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** A07 集成测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
private class A07Graph(context: Context) {
    val clock = A07FakeClock()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scheduler = FsrsScheduler(clock.zoneId())
    val settings: SettingsRepository = SettingsRepositoryImpl(db.settingDao())
    val books: BookRepository = BookRepositoryImpl(
        db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock,
    )
    val study: StudyRepository = StudyRepositoryImpl(
        db, db.studyDao(), db.reviewLogDao(), db.dailyStatDao(), db.bookDao(), db.metaDao(),
        settings, books, scheduler, clock,
    )
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )
    val words: WordRepository = WordRepositoryImpl(
        db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock,
    )

    fun close() = db.close()
}

private fun a07Seed(g: A07Graph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(1, "abandon", "abandon", phonetic = "ə'bændən", definition = "to leave", translation = "v. 放弃；抛弃", tag = "cet4 zk"),
                WordEntity(2, "apple", "apple", translation = "n. 苹果", tag = "zk"),
                WordEntity(3, "apply", "apply", translation = "v. 申请；应用", tag = "cet4"),
                WordEntity(4, "banana", "banana", translation = "n. 香蕉", tag = "cet4 zk"),
                WordEntity(5, "cat", "cat", translation = "n. 猫", tag = "zk"),
                WordEntity(6, "dog", "dog", translation = "n. 狗", tag = "zk"),
            )
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 4, false, "ecdict", null),
                BookEntity(2, "zk", "中考", 3, false, "ecdict", null),
            )
        )
        g.db.bookDao().insertBookWords(
            listOf(
                BookWordEntity(1, 1, 1), BookWordEntity(1, 2, 2), BookWordEntity(1, 3, 3), BookWordEntity(1, 4, 4),
                BookWordEntity(2, 1, 1), BookWordEntity(2, 3, 2), BookWordEntity(2, 5, 3),
            )
        )
    }
}

private val A07_UNKNOWN_WORDS = listOf(
    "zealous" to "a. 热心的",
    "quokka" to "n. 短尾矮袋鼠",
    "nimbus" to "n. 雨云",
    "quasar" to "n. 类星体",
    "zephyr" to "n. 和风",
    "obsidian" to "n. 黑曜石",
    "vermilion" to "n. 朱红色",
    "labyrinth" to "n. 迷宫",
    "solstice" to "n. 至日",
    "equinox" to "n. 昼夜平分点",
    "cascade" to "n. 小瀑布",
    "meadow" to "n. 草地",
    "lantern" to "n. 灯笼",
    "harbor" to "n. 港口",
)

private fun a07TwentyWordText(): String = buildString {
    appendLine("abandon\tv. 放弃（导入）")
    appendLine("apple\tn. 苹果（导入不覆盖）")
    appendLine("apply\tv. 申请（导入）")
    appendLine("banana\tn. 香蕉（导入）")
    appendLine("cat\tn. 猫（导入）")
    appendLine("dog\tn. 狗（导入）")
    A07_UNKNOWN_WORDS.forEach { (word, meaning) -> appendLine("$word\t$meaning") }
    appendLine("Apple\tn. 重复大小写")
    appendLine("lonelyword")
}

@RunWith(RobolectricTestRunner::class)
class LibraryRepositoryIntegrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: A07Graph

    @Before
    fun setUp() {
        g = A07Graph(context)
        a07Seed(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun booksList_activeSwitch_planSummary_usesRealRepositories() = runBlocking {
        // 生词本虚拟词书惰性创建：getNotebookBook() 后出现在列表最后
        val initial = g.books.observeBooks().first()
        assertEquals(listOf("cet4", "zk"), initial.map { it.book.code })
        val notebookBook = g.books.getNotebookBook()
        assertEquals("notebook", notebookBook.code)
        assertEquals("生词本", notebookBook.name)
        assertEquals(BookType.NOTEBOOK, notebookBook.type)
        assertEquals(BookSource.NOTEBOOK, notebookBook.source)
        val books = g.books.observeBooks().first()
        assertEquals(listOf("cet4", "zk", "notebook"), books.map { it.book.code })
        assertEquals(BookType.BUILTIN, books[0].book.type)
        assertEquals(BookType.NOTEBOOK, books[2].book.type)

        assertNull(g.books.observeActiveBook().first())
        assertNull(g.books.getActiveBookPlan())

        g.settings.setDailyNew(2)
        g.settings.setDailyReviewLimit(50)
        g.books.setActiveBook(2)
        val active = g.books.getActiveBookPlan()!!
        assertEquals(2L, active.book.id)
        assertEquals("中考", active.book.name)
        assertEquals(2, g.books.observeActiveBook().first()?.book?.id?.toInt())

        val summary2 = LibraryPlanCalculator.summarize(active, g.settings.getSettings(), g.study.observeTodayStat().first(), isActive = true)
        assertEquals(2, summary2.dailyNewTarget)
        assertEquals(50, summary2.dailyReviewLimit)
        assertEquals(3, summary2.remainingNewCount)
        assertEquals(3, summary2.unitRangeNewCount)
        assertEquals(2, summary2.estimatedDays) // ceil(3 / 2)

        // 学习 3 词后：今日已学 3（超过每日目标 2）→ 今日额度为 0、可学新词 0；游标推进；标熟计入已掌握
        val commit = g.study.commitLearnSession(
            bookId = 1,
            outcomes = listOf(
                LearnOutcome(1, Rating.GOOD, 0),
                LearnOutcome(2, Rating.GOOD, 0),
                LearnOutcome(3, Rating.GOOD, 0),
            ),
            durationMs = 100,
        )
        assertEquals(3, commit.newCursor)
        val plan1 = g.books.observeBookPlan(1).first()!!
        assertEquals(3, plan1.cursor)
        assertEquals(A07_T0, plan1.startedAt)
        assertEquals(3, plan1.learnedCount)
        assertEquals(0, plan1.masteredCount)
        assertEquals(1, plan1.remainingNewCount)
        assertEquals(3, g.study.observeTodayStat().first()?.newLearned)
        val summary1 = LibraryPlanCalculator.summarize(plan1, g.settings.getSettings(), g.study.observeTodayStat().first(), isActive = false)
        assertEquals(75, summary1.progressPercent)
        assertEquals(3, summary1.todayNewLearned)
        assertEquals(0, summary1.todayNewRemaining)
        assertEquals(0, summary1.newWordsAvailableToday)
        assertEquals(1, summary1.estimatedDays)

        g.study.markMastered(2)
        val planAfterMaster = g.books.observeBookPlan(1).first()!!
        assertEquals(3, planAfterMaster.learnedCount)
        assertEquals(1, planAfterMaster.masteredCount)

        var threw = false
        try {
            g.books.setActiveBook(999)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(2L, g.books.getActiveBookPlan()?.book?.id)
        assertNotNull(g.books.getBookByCode("cet4"))
    }

    @Test
    fun unitRange_setClearValidation_andPlanCounts() = runBlocking {
        assertNull(g.books.getUnitRange(1))
        val initial = g.books.getActiveBookPlanHelper(1)
        assertEquals(4, initial.remainingNewCount)
        assertEquals(4, initial.unitRangeNewCount)
        assertNull(initial.unitRange)

        g.books.setUnitRange(1, UnitRange(2, 3))
        assertEquals(UnitRange(2, 3), g.books.getUnitRange(1))
        assertEquals(listOf("apple", "apply"), g.books.getBookWords(1, UnitRange(2, 3)).map { it.word.spelling })
        val ranged = g.books.observeBookPlan(1).first()!!
        assertEquals(UnitRange(2, 3), ranged.unitRange)
        assertEquals(4, ranged.remainingNewCount)
        assertEquals(2, ranged.unitRangeNewCount)

        // 学掉范围内 position 3 的 apply → 范围内只剩 position 2 的 apple
        g.study.commitLearnSession(1, listOf(LearnOutcome(3, Rating.GOOD, 0)))
        val afterLearn = g.books.observeBookPlan(1).first()!!
        assertEquals(3, afterLearn.cursor)
        assertEquals(1, afterLearn.learnedCount)
        assertEquals(3, afterLearn.remainingNewCount)
        assertEquals(1, afterLearn.unitRangeNewCount)

        g.books.setUnitRange(1, null)
        assertNull(g.books.getUnitRange(1))
        val cleared = g.books.observeBookPlan(1).first()!!
        assertNull(cleared.unitRange)
        assertEquals(cleared.remainingNewCount, cleared.unitRangeNewCount)
        assertEquals(3, cleared.unitRangeNewCount)

        for (bad in listOf(
            Triple(1L, UnitRange(1, 5), "range exceeds total"),
            Triple(999L, UnitRange(1, 1), "missing book"),
        )) {
            var threw = false
            try {
                g.books.setUnitRange(bad.first, bad.second)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue(bad.third, threw)
        }
        assertEquals(UnitRange(1, 1), run {
            g.books.setUnitRange(2, UnitRange(1, 1))
            g.books.getUnitRange(2)
        })
    }

    @Test
    fun resetProgress_deletesOnlyExclusiveStates_keepsSharedAndReviewLogs_clearsCursorRange() = runBlocking {
        // 书 1 词：1(共享 with 书2), 2(独占), 3(共享 with 书2), 4(独占)
        g.study.commitLearnSession(
            bookId = 1,
            outcomes = listOf(
                LearnOutcome(1, Rating.GOOD, 0),
                LearnOutcome(2, Rating.GOOD, 0),
                LearnOutcome(4, Rating.AGAIN, 1),
            ),
            durationMs = 50,
        )
        g.books.setUnitRange(1, UnitRange(1, 2))
        assertEquals(3, g.db.reviewLogDao().count())
        assertEquals(4, g.books.observeBookPlan(1).first()!!.cursor)
        assertNotNull(g.books.observeBookPlan(1).first()!!.startedAt)
        val sharedBefore = g.study.getStudyState(1)!!

        g.books.resetBookProgress(1)

        // 独占词 2、4 的状态被删 → 重新成为新词；共享词 1 保留状态
        assertNull(g.study.getStudyState(2))
        assertNull(g.study.getStudyState(4))
        val sharedAfter = g.study.getStudyState(1)
        assertNotNull(sharedAfter)
        assertEquals(sharedBefore.status, sharedAfter!!.status)
        assertEquals(sharedBefore.dueAt, sharedAfter.dueAt)
        assertNull(g.study.getStudyState(3))

        // 复习日志保留；游标/开始时间/单元范围清空
        assertEquals(3, g.db.reviewLogDao().count())
        assertNull(g.books.getUnitRange(1))
        val plan = g.books.observeBookPlan(1).first()!!
        assertEquals(0, plan.cursor)
        assertNull(plan.startedAt)
        assertNull(plan.unitRange)
        assertEquals(1, plan.learnedCount) // 共享词 1 仍有状态 → 仍计为已学
        assertEquals(3, plan.remainingNewCount)
        assertEquals(3, plan.unitRangeNewCount)

        // 另一本书（书 2）有词 1、3、5，其中词 1 与书 1 共享；重置书 2 时词 1 仍保留
        g.study.commitLearnSession(2, listOf(LearnOutcome(5, Rating.GOOD, 0)))
        g.books.resetBookProgress(2)
        assertNotNull(g.study.getStudyState(1))
        assertNull(g.study.getStudyState(5))
    }

    @Test
    fun customBookImport_fromParsedText_20Words_missingWordKeepsImportedMeaning_andCanLearn() = runBlocking {
        val parsed = CustomBookImportParser.parse(a07TwentyWordText(), ImportSource.TXT)
        assertEquals(22, parsed.recordCount) // 20 有效 + 1 大小写重复 + 1 仅单词
        assertEquals(0, parsed.skippedLines)

        val preview = g.books.previewCustomBook(parsed.entries)
        assertEquals(22, preview.totalInput)
        assertEquals(20, preview.validUniqueCount)
        assertEquals(6, preview.matchedEcdictCount)
        assertEquals(14, preview.newWordCount)
        assertEquals(1, preview.duplicateCount)
        assertEquals(1, preview.invalidCount)
        assertEquals(0.3f, preview.recognizedRate, 0.0001f)
        assertEquals(30, ImportRules.recognizedPercent(preview.recognizedRate))
        assertTrue(preview.newSamples.contains("zealous"))
        assertNull(ImportRules.validate("不背单词生词本", preview))

        val result = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "不背单词生词本",
                entries = parsed.entries,
                source = BookSource.IMPORT,
                replaceExisting = false,
            )
        )
        assertFalse(result.skippedExisting)
        assertEquals(20, result.importedCount)
        assertEquals(6, result.reusedEcdictCount)
        assertEquals(14, result.createdWordCount)
        assertEquals(1, result.duplicateCount)
        assertEquals(1, result.invalidCount)
        assertTrue(result.book.isCustom)
        assertEquals(BookSource.IMPORT, result.book.source)
        assertEquals(BookType.CUSTOM, result.book.type)
        assertEquals(20, result.book.total)
        val bookId = result.book.id

        val bookWords = g.books.getBookWords(bookId)
        assertEquals(20, bookWords.size)
        assertEquals((1..20).toList(), bookWords.map { it.position })
        assertEquals("abandon", bookWords[0].word.spelling)
        assertEquals("v. 放弃；抛弃", bookWords[0].word.translation) // ECDICT 原词复用，不被导入释义覆盖
        assertEquals("apple", bookWords[1].word.spelling)
        assertEquals("n. 苹果", bookWords[1].word.translation)

        // ECDICT 未收录词：新建 IMPORT 词，保存导入释义
        val zealous = g.words.findWordBySpelling("zealous")!!
        assertEquals(WordSource.IMPORT, zealous.source)
        assertEquals("a. 热心的", zealous.translation)
        assertEquals(zealous.id, bookWords.first { it.word.spelling == "zealous" }.word.id)
        val lastUnknown = g.words.findWordBySpelling("harbor")!!
        assertEquals(WordSource.IMPORT, lastUnknown.source)
        assertEquals("n. 港口", lastUnknown.translation)

        // 自定义词书走同一学习流程：取新词 → 学习结算推进游标
        val next = g.study.getNextNewWords(bookId, 5)
        assertEquals(listOf("abandon", "apple", "apply", "banana", "cat"), next.map { it.spelling })
        val commit = g.study.commitLearnSession(bookId, listOf(LearnOutcome(zealous.id, Rating.GOOD, 0)), durationMs = 20)
        assertEquals(7, commit.newCursor) // zealous 在词书中位于第 7 位
        val plan = g.books.observeBookPlan(bookId).first()!!
        assertEquals(1, plan.learnedCount)
        assertEquals(19, plan.remainingNewCount)
        assertEquals(7, plan.cursor)
    }

    @Test
    fun customBookImport_duplicateNameSkipsWithoutWriting_differentNameReusesWords_replaceClearsProgress() = runBlocking {
        val parsed = CustomBookImportParser.parse(a07TwentyWordText(), ImportSource.TXT)
        val first = g.books.importCustomBook(CustomBookImportRequest("不背单词生词本", parsed.entries))
        val bookId = first.book.id
        val wordCountAfterFirst = g.db.wordDao().countWords()
        val bookWordRowsAfterFirst = g.db.bookDao().getAllBookWordRows().size

        // 同名再次导入（replaceExisting=false）：skippedExisting=true，不写库
        val skipped = g.books.importCustomBook(CustomBookImportRequest("  不背单词生词本  ", parsed.entries))
        assertTrue(skipped.skippedExisting)
        assertEquals(0, skipped.importedCount)
        assertEquals(0, skipped.reusedEcdictCount)
        assertEquals(0, skipped.createdWordCount)
        assertEquals(bookId, skipped.book.id)
        assertEquals(20, skipped.book.total)
        assertEquals(20, g.books.getBookWords(bookId).size)
        assertEquals(wordCountAfterFirst, g.db.wordDao().countWords())
        assertEquals(bookWordRowsAfterFirst, g.db.bookDao().getAllBookWordRows().size)
        assertEquals(1, g.books.observeBooks().first().count { it.book.type == BookType.CUSTOM })

        // 不同名的同词表导入：逐词复用已有 word.id（包括上次新建的 IMPORT 词），不再新增 word 行
        val copy = g.books.importCustomBook(CustomBookImportRequest("生词本副本", parsed.entries))
        assertFalse(copy.skippedExisting)
        assertEquals(20, copy.importedCount)
        assertEquals(0, copy.createdWordCount)
        assertEquals(20, copy.reusedEcdictCount)
        assertEquals(wordCountAfterFirst, g.db.wordDao().countWords())
        assertEquals(20, copy.book.total)
        assertEquals(
            g.books.getBookWords(bookId).map { it.word.spelling },
            g.books.getBookWords(copy.book.id).map { it.word.spelling },
        )

        // 同名覆盖（replaceExisting=true）：替换旧书词表，清空 progress/unitRange
        g.study.commitLearnSession(bookId, listOf(LearnOutcome(1, Rating.GOOD, 0)), durationMs = 10)
        g.books.setUnitRange(bookId, UnitRange(1, 5))
        val replaced = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "不背单词生词本",
                entries = listOf(CustomBookEntry("cat", "n. 猫"), CustomBookEntry("zealous", "a. 热烈的")),
                replaceExisting = true,
            )
        )
        assertFalse(replaced.skippedExisting)
        assertEquals(bookId, replaced.book.id)
        assertEquals(2, replaced.importedCount)
        assertEquals(2, replaced.reusedEcdictCount)
        assertEquals(0, replaced.createdWordCount)
        assertEquals(2, replaced.book.total)
        assertEquals(listOf("cat", "zealous"), g.books.getBookWords(bookId).map { it.word.spelling })
        val plan = g.books.observeBookPlan(bookId).first()!!
        assertEquals(0, plan.cursor)
        assertNull(plan.startedAt)
        assertNull(plan.unitRange)
        val customBooks = g.books.observeBooks().first().filter { it.book.type == BookType.CUSTOM }
        assertEquals(2, customBooks.size) // 原书（已覆盖）+ 副本
        assertEquals(1, customBooks.count { it.book.name == "不背单词生词本" })
    }

    @Test
    fun customBookImport_caseInsensitiveDedup_andInvalidEntries() = runBlocking {
        val parsed = CustomBookImportParser.parse(
            "Apple\tn. 苹果（第一条）\napple\tn. 苹果树（重复）\nBANANA\t香蕉\n\n",
            ImportSource.TXT,
        )
        val preview = g.books.previewCustomBook(parsed.entries)
        assertEquals(3, preview.totalInput)
        assertEquals(2, preview.validUniqueCount)
        assertEquals(1, preview.duplicateCount)
        assertEquals(0, preview.invalidCount)

        val result = g.books.importCustomBook(CustomBookImportRequest("大小写去重", parsed.entries))
        assertEquals(2, result.importedCount)
        assertEquals(1, result.duplicateCount)
        assertEquals(2, result.book.total)
        // 复用的 ECDICT 词保持词典拼写与释义；首次出现的拼写决定未收录词拼写
        assertEquals(listOf("apple", "banana"), g.books.getBookWords(result.book.id).map { it.word.spelling })

        // 空白拼写 / 空白释义计入 invalidCount 且不写入词书
        val invalid = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "含无效行",
                entries = listOf(
                    CustomBookEntry("cat", "n. 猫"),
                    CustomBookEntry("   ", "n. 空拼写"),
                    CustomBookEntry("dog", "   "),
                ),
            )
        )
        assertEquals(1, invalid.importedCount)
        assertEquals(2, invalid.invalidCount)
        assertEquals(1, invalid.book.total)
        assertEquals(listOf("cat"), g.books.getBookWords(invalid.book.id).map { it.word.spelling })
    }

    @Test
    fun customBookImport_max5000UniqueWords_boundary() = runBlocking {
        val fiveThousand = (1..5000).map { CustomBookEntry("limitword$it", "释义$it") }
        val preview = g.books.previewCustomBook(fiveThousand)
        assertEquals(5000, preview.validUniqueCount)
        assertEquals(5000, preview.newWordCount)
        assertNull(ImportRules.validate("上限五千", preview))

        val ok = g.books.importCustomBook(CustomBookImportRequest("上限五千", fiveThousand))
        assertEquals(5000, ok.importedCount)
        assertEquals(5000, ok.createdWordCount)
        assertEquals(5000, ok.book.total)
        val head = g.books.getBookWords(ok.book.id, limit = 2)
        assertEquals(listOf("limitword1", "limitword2"), head.map { it.word.spelling })
        assertEquals(listOf(1, 2), head.map { it.position })
        assertEquals("释义1", head[0].word.translation)
        val wordsAfterOk = g.db.wordDao().countWords()

        val fiveThousandOne = (1..5001).map { CustomBookEntry("overword$it", "释义$it") }
        val overPreview = g.books.previewCustomBook(fiveThousandOne)
        assertEquals(5001, overPreview.validUniqueCount)
        assertEquals(ImportValidationError.EXCEEDS_LIMIT, ImportRules.validate("超限", overPreview))

        var threw = false
        try {
            g.books.importCustomBook(CustomBookImportRequest("超限", fiveThousandOne))
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(g.books.observeBooks().first().none { it.book.name == "超限" })
        assertEquals(wordsAfterOk, g.db.wordDao().countWords())
    }

    @Test
    fun notebookVirtualBook_appearsInBooks_syncsTotal_andEntersLearningLikeNormalBook() = runBlocking {
        assertTrue(g.notebook.addToNotebook(2)) // apple
        assertTrue(g.notebook.addToNotebook(4)) // banana
        val nb = g.books.getNotebookBook()
        assertEquals("notebook", nb.code)
        assertEquals(BookSource.NOTEBOOK, nb.source)
        assertEquals(2, nb.total)

        val plans = g.books.observeBooks().first()
        assertEquals(listOf("cet4", "zk", "notebook"), plans.map { it.book.code })
        val nbPlan = plans.last()
        assertTrue(nbPlan.book.isNotebook)
        assertEquals(BookType.NOTEBOOK, nbPlan.book.type)
        assertEquals(2, nbPlan.book.total)
        assertEquals(0, nbPlan.learnedCount)
        assertEquals(2, nbPlan.remainingNewCount)
        assertEquals(2, nbPlan.unitRangeNewCount)
        val summary = LibraryPlanCalculator.summarize(nbPlan, g.settings.getSettings(), null, isActive = false)
        assertTrue(summary.isNotebook)
        assertTrue(summary.canStartLearning)
        assertEquals(1, summary.estimatedDays)

        // 进入学习路径（A07 → A08 契约）：先把生词本设为当前词书，新词接口能读到生词本词表
        g.books.setActiveBook(1)
        LearningEntryContract.prepareLearning(g.books, nb.id)
        val active = g.books.observeActiveBook().first()
        assertEquals(nb.id, active?.book?.id)
        assertTrue(active!!.book.isNotebook)
        assertEquals(listOf("apple", "banana"), g.study.getNextNewWords(nb.id, 10).map { it.spelling })

        // 学习结算与普通词书一致：游标推进、进度更新
        val commit = g.study.commitLearnSession(nb.id, listOf(LearnOutcome(2, Rating.GOOD, 0)), durationMs = 15)
        assertEquals(1, commit.newCursor)
        val afterLearn = g.books.observeBookPlan(nb.id).first()!!
        assertEquals(1, afterLearn.learnedCount)
        assertEquals(1, afterLearn.remainingNewCount)
        assertEquals(1, afterLearn.cursor)

        // 移出生词本后虚拟词书 total / book_word 同步更新
        assertTrue(g.notebook.removeFromNotebook(2))
        val nbAfterRemove = g.books.getNotebookBook()
        assertEquals(1, nbAfterRemove.total)
        assertEquals(listOf("banana"), g.books.getBookWords(nb.id).map { it.word.spelling })
        val planAfterRemove = g.books.observeBookPlan(nb.id).first()!!
        assertEquals(0, planAfterRemove.learnedCount)
        assertEquals(1, planAfterRemove.remainingNewCount)
        assertTrue(g.notebook.toggleNotebook(3)) // apply 加入
        assertEquals(2, g.books.getNotebookBook().total)
    }

    @Test
    fun bbdcMigrationTxt_importsTwentyWords_reimportDoesNotDuplicate() = runBlocking {
        val parsed = CustomBookImportParser.parse(a07TwentyWordText(), ImportSource.TXT)
        val preview = g.books.previewCustomBook(parsed.entries)
        assertEquals(20, preview.validUniqueCount)
        assertEquals(6, preview.matchedEcdictCount)
        assertEquals(30, ImportRules.recognizedPercent(preview.recognizedRate))

        val result: CustomBookImportResult = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "不背单词生词本",
                entries = parsed.entries,
                source = BookSource.BBDC_EXPORT,
            )
        )
        assertFalse(result.skippedExisting)
        assertTrue(result.book.isCustom)
        assertTrue(result.book.source == BookSource.BBDC_EXPORT)
        assertEquals(BookType.CUSTOM, result.book.type)
        assertEquals(20, result.book.total)
        assertEquals(20, result.importedCount)
        assertEquals(6, result.reusedEcdictCount)
        assertEquals(14, result.createdWordCount)

        val items = g.books.getBookWords(result.book.id)
        val bySpelling = items.associateBy { it.word.spelling }
        assertEquals("v. 放弃；抛弃", bySpelling.getValue("abandon").word.translation)
        assertEquals("n. 苹果", bySpelling.getValue("apple").word.translation)
        assertEquals("a. 热心的", bySpelling.getValue("zealous").word.translation)
        assertEquals("n. 港口", bySpelling.getValue("harbor").word.translation)
        assertEquals("n. 灯笼", bySpelling.getValue("lantern").word.translation)
        assertEquals(WordSource.ECDICT, bySpelling.getValue("abandon").word.source)
        assertEquals(WordSource.IMPORT, bySpelling.getValue("harbor").word.source)

        // 再次导入同一份 TXT：同名跳过、不重复建书/建词/建词行
        val wordRowsBefore = g.db.wordDao().countWords()
        val bookWordRowsBefore = g.db.bookDao().getAllBookWordRows().size
        val again = g.books.importCustomBook(
            CustomBookImportRequest(
                name = "不背单词生词本",
                entries = CustomBookImportParser.parse(a07TwentyWordText(), ImportSource.TXT).entries,
                source = BookSource.BBDC_EXPORT,
            )
        )
        assertTrue(again.skippedExisting)
        assertEquals(0, again.importedCount)
        assertEquals(result.book.id, again.book.id)
        assertEquals(wordRowsBefore, g.db.wordDao().countWords())
        assertEquals(bookWordRowsBefore, g.db.bookDao().getAllBookWordRows().size)
        assertEquals(1, g.books.observeBooks().first().count { it.book.type == BookType.CUSTOM })
    }
}

private suspend fun BookRepository.getActiveBookPlanHelper(bookId: Long): BookPlan =
    observeBookPlan(bookId).first() ?: error("book $bookId plan missing")
