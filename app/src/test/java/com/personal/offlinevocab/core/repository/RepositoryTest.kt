package com.personal.offlinevocab.core.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RobolectricTestRunner
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.ReviewLogEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.database.WordRootEntity
import com.personal.offlinevocab.core.database.WordRootRelEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.CustomBookEntry
import com.personal.offlinevocab.core.model.CustomBookImportRequest
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.Gate
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SchedulingResult
import com.personal.offlinevocab.core.model.SessionResult
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.SessionType
import com.personal.offlinevocab.core.model.SessionWordSnapshot
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordSource
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.LookupRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.Scheduler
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
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max

private const val T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
private const val DAY_MS = 86_400_000L

private class FakeClock(var current: Long, private val zone: ZoneId = ZoneId.of("Asia/Shanghai")) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** 仅供 A04 仓库测试的确定性排期替身；真实 FSRS 由 A05 提供。 */
private class FakeScheduler(private val clock: AppClock) : Scheduler {
    override fun first(wordId: Long, rating: Rating, now: Long): SchedulingResult {
        val interval = if (rating == Rating.EASY) 2.0 else 1.0
        val stability = when (rating) {
            Rating.AGAIN -> 0.5
            Rating.HARD -> 1.0
            Rating.GOOD -> 2.0
            Rating.EASY -> 4.0
        }
        val due = clock.startOfLocalDay(now + ceil(interval).toLong() * DAY_MS)
        val card = CardState(
            wordId = wordId,
            status = if (rating == Rating.AGAIN) CardStatus.RELEARNING else CardStatus.LEARNING,
            stability = stability,
            difficulty = 5.0,
            dueAt = due,
            lastReviewAt = now,
            reps = 1,
            lapses = if (rating == Rating.AGAIN) 1 else 0,
        )
        return SchedulingResult(card, 0.0, interval)
    }

    override fun review(state: CardState, rating: Rating, now: Long): SchedulingResult {
        val elapsed = (now - state.lastReviewAt) / DAY_MS.toDouble()
        val newStatus: CardStatus
        val interval: Double
        val stability: Double
        val lapses: Int
        when (rating) {
            Rating.AGAIN -> {
                newStatus = CardStatus.RELEARNING
                interval = 1.0
                stability = max(0.5, state.stability * 0.5)
                lapses = state.lapses + 1
            }
            Rating.HARD -> {
                newStatus = CardStatus.REVIEW
                interval = max(1.0, state.stability * 1.2)
                stability = interval
                lapses = state.lapses
            }
            Rating.GOOD -> {
                newStatus = CardStatus.REVIEW
                interval = max(2.0, state.stability * 2.0)
                stability = interval
                lapses = state.lapses
            }
            Rating.EASY -> {
                newStatus = CardStatus.REVIEW
                interval = max(4.0, state.stability * 3.0)
                stability = interval
                lapses = state.lapses
            }
        }
        val due = clock.startOfLocalDay(now + ceil(interval).toLong() * DAY_MS)
        val card = state.copy(
            status = newStatus,
            stability = stability,
            dueAt = due,
            lastReviewAt = now,
            reps = state.reps + 1,
            lapses = lapses,
        )
        return SchedulingResult(card, elapsed, interval)
    }
}

private class TestGraph(context: Context, startNow: Long = T0) {
    val clock = FakeClock(startNow)
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scheduler: Scheduler = FakeScheduler(clock)
    val settings: SettingsRepository = SettingsRepositoryImpl(db.settingDao())
    val books: BookRepository by lazy {
        BookRepositoryImpl(db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock)
    }
    val study: StudyRepository by lazy {
        StudyRepositoryImpl(db, db.studyDao(), db.reviewLogDao(), db.dailyStatDao(), db.bookDao(), db.metaDao(), settings, books, scheduler, clock)
    }
    val words: WordRepository by lazy {
        WordRepositoryImpl(db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock)
    }
    val notebook: NotebookRepository by lazy {
        NotebookRepositoryImpl(db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock)
    }
    val lookup: LookupRepository by lazy {
        LookupRepositoryImpl(db, db.dictDao(), db.lookupHistoryDao(), db.lookupFavoriteDao(), db.onlineCacheDao(), clock)
    }

    fun close() = db.close()
}

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: TestGraph

    @Before
    fun setUp() = runBlocking {
        g = TestGraph(context)
        seedDict(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private suspend fun seedDict(g: TestGraph) {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(1, "abandon", "abandon", phonetic = "ə'bændən", definition = "to leave", translation = "v. 放弃；抛弃", pos = "v:100", collins = 3, oxford = 1, bnc = 100, frq = 200, tag = "cet4 zk"),
                WordEntity(2, "abandoned", "abandoned", translation = "a. 被抛弃的", tag = "cet4"),
                WordEntity(3, "apple", "apple", translation = "n. 苹果", tag = "zk"),
                WordEntity(4, "apply", "apply", translation = "v. 申请；应用", tag = "cet4"),
                WordEntity(5, "banana", "banana", translation = "n. 香蕉", tag = "cet4 zk"),
                WordEntity(6, "cat", "cat", translation = "n. 猫", tag = "zk"),
            )
        )
        g.db.wordDao().insertWordForms(
            listOf(
                WordFormEntity(1, 1, "p", "abandoned"),
                WordFormEntity(2, 1, "d", "abandoned"),
                WordFormEntity(3, 1, "i", "abandoning"),
                WordFormEntity(4, 4, "s", "applies"),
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
                BookWordEntity(1, 1, 1), BookWordEntity(1, 3, 2), BookWordEntity(1, 4, 3), BookWordEntity(1, 5, 4),
                BookWordEntity(2, 1, 1), BookWordEntity(2, 3, 2), BookWordEntity(2, 5, 3),
            )
        )
        g.db.wordDao().insertWordRoots(
            listOf(WordRootEntity(1, "ab-", "away", "prefix", "Latin", "", "", "[\"abandon\",\"abandoned\"]"))
        )
        g.db.wordDao().insertWordRootRels(listOf(WordRootRelEntity(1, 1), WordRootRelEntity(2, 1)))
    }

    @Test
    fun settingsRepository_defaultsClampPersistObserveAndReset() = runBlocking {
        val s = g.settings
        assertEquals(AppSettings.DEFAULTS, s.getSettings())
        assertEquals(AppSettings.DEFAULTS, s.observeSettings().first())

        s.setDailyNew(9999)
        s.setDailyReviewLimit(1)
        s.setSpeechRate(5f)
        s.setFontScale(0.1f)
        s.setPassStreak(7)
        s.setAutoGraduateThresholdDays(10)
        s.setListenIntervalSeconds(5)
        s.setThemeMode(ThemeMode.DARK)
        s.setFontFamily("   ")
        s.setActiveBookId(1)
        s.setAutoPronounce(false)
        s.setShowEnglishDefinition(true)
        s.setOnboardingDone(true)

        val cur = s.getSettings()
        assertEquals(500, cur.dailyNew)
        assertEquals(10, cur.dailyReviewLimit)
        assertEquals(1.5f, cur.speechRate)
        assertEquals(0.85f, cur.fontScale)
        assertEquals(3, cur.passStreak)
        assertEquals(30, cur.autoGraduateThresholdDays)
        assertEquals(2, cur.listenIntervalSeconds)
        assertEquals(ThemeMode.DARK, cur.themeMode)
        assertEquals("system", cur.fontFamily)
        assertEquals(1L, cur.activeBookId)
        assertFalse(cur.autoPronounce)
        assertTrue(cur.showEnglishDefinition)
        assertTrue(cur.onboardingDone)
        assertEquals(cur, s.observeSettings().first())

        s.setPassStreak(4)
        assertEquals(4, s.getSettings().passStreak)
        s.setAutoGraduateThresholdDays(0)
        assertEquals(0, s.getSettings().autoGraduateThresholdDays)

        s.resetToDefaults()
        assertEquals(AppSettings.DEFAULTS, s.getSettings())
    }

    @Test
    fun wordRepository_detailListsSearchAndReactiveUpdates() = runBlocking {
        val w = g.words
        assertEquals("abandon", w.findWordBySpelling("ABANDON")?.spelling)
        assertNull(w.findWordBySpelling("   "))
        assertEquals(listOf(1L), w.findWordsByForm("ABANDONED").map { it.id })
        assertEquals(listOf(4L), w.findWordsByForm("applies").map { it.id })
        assertEquals(listOf("apply", "apple"), w.getWordsByIds(listOf(4, 3, 999)).map { it.spelling })
        assertEquals(emptyList<String>(), w.getWordsByIds(emptyList()).map { it.spelling })

        val detail = w.getWordDetail(1)!!
        assertEquals(3, detail.forms.size)
        assertTrue(detail.lemmas.isEmpty())
        assertEquals(listOf("ab-"), detail.roots.map { it.root })
        assertEquals(listOf("abandon", "abandoned"), detail.roots.first().examples)
        assertEquals(listOf(2L), detail.relatedWords.map { it.word.id })
        assertEquals("ab-", detail.relatedWords.first().root)
        assertNull(detail.studyState)
        assertFalse(detail.inNotebook)
        assertEquals(listOf("cet4", "zk"), detail.bookCodes)
        assertNull(w.getWordDetail(999))
        assertNull(w.observeWordDetail(999).first())

        // 学习状态 / 生词本 / 笔记变化通过 Flow 反映
        g.notebook.addToNotebook(1)
        val noteId = g.notebook.addNote(1, "  my note  ")
        val updated = w.observeWordDetail(1).first()!!
        assertTrue(updated.inNotebook)
        assertEquals(1, updated.notes.size)
        assertEquals("my note", updated.notes.first().content)
        assertEquals("v. 放弃；抛弃", updated.word.translation)
        assertTrue(noteId > 0)

        // 词表与筛选
        val all = w.observeWordList(WordListQuery(bookId = 1)).first()
        assertEquals(listOf("abandon", "apple", "apply", "banana"), all.map { it.word.spelling })
        assertEquals(listOf(1, 2, 3, 4), all.map { it.position })
        assertEquals(1, all.first().noteCount)
        assertTrue(all.first().inNotebook)
        assertEquals(listOf("abandon", "apple", "apply", "banana"), w.getWordList(WordListQuery(bookId = 1, filter = WordFilter.NEW)).map { it.word.spelling })
        assertEquals(2, w.getWordList(WordListQuery(bookId = 1), limit = 2, offset = 1).size)
        assertEquals(4, w.countWordList(WordListQuery(bookId = 1)))

        g.study.commitLearnSession(1, listOf(LearnOutcome(1, Rating.GOOD, 0)), durationMs = 1000)
        g.reviewLogsHelper().insert(
            ReviewLogEntity(wordId = 1, sessionType = "REVIEW_VERIFY", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = T0)
        )
        assertEquals(listOf("abandon"), w.observeWordList(WordListQuery(bookId = 1, filter = WordFilter.IN_STUDY)).first().map { it.word.spelling })
        assertEquals(listOf("abandon"), w.observeWordList(WordListQuery(bookId = 1, filter = WordFilter.NOTEBOOK)).first().map { it.word.spelling })
        val wrong = w.observeWordList(WordListQuery(bookId = 1, filter = WordFilter.WRONG)).first()
        assertEquals(listOf("abandon"), wrong.map { it.word.spelling })
        assertEquals(1, wrong.first().wrongCount)
        assertNotNull(w.observeWordList(WordListQuery(filter = WordFilter.WRONG)).first().firstOrNull()?.studyState)

        // 前缀与相近检索
        assertEquals(listOf("apple", "apply"), w.searchByPrefix("ap", 10).map { it.spelling })
        assertTrue(w.searchByPrefix("a%", 10).isEmpty())
        assertTrue(w.searchByPrefix("  ", 10).isEmpty())
        assertEquals(listOf("apple"), w.searchSimilar("aple", 1, 5).map { it.spelling })
        assertEquals(listOf("apple", "apply"), w.searchSimilar("appl", 1, 5).map { it.spelling })
        assertEquals(emptyList<String>(), w.searchSimilar("zzzzzz", 1, 5).map { it.spelling })
    }

    @Test
    fun bookRepository_plansActiveBookUnitRangeAndResetPreservesSharedWords() = runBlocking {
        val b = g.books
        val books0 = b.observeBooks().first()
        assertEquals(listOf("cet4", "zk"), books0.map { it.book.code })
        assertEquals(listOf(4, 3), books0.map { it.remainingNewCount })
        assertNull(b.observeActiveBook().first())
        assertNull(b.getActiveBookPlan())

        b.setActiveBook(1)
        assertEquals("cet4", b.observeActiveBook().first()?.book?.code)
        var threw = false
        try {
            b.setActiveBook(999)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)

        b.setUnitRange(1, UnitRange(2, 3))
        var plan = b.observeActiveBook().first()!!
        assertEquals(UnitRange(2, 3), plan.unitRange)
        assertEquals(2, plan.unitRangeNewCount)
        assertEquals(4, plan.remainingNewCount)
        assertEquals(0, plan.cursor)
        threw = false
        try {
            b.setUnitRange(1, UnitRange(1, 5))
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(UnitRange(2, 3), b.getUnitRange(1))

        // 学 word1(pos1) 与 word4(pos3) → cursor 推进到 3
        val commit = g.study.commitLearnSession(1, listOf(LearnOutcome(1, Rating.GOOD, 0), LearnOutcome(4, Rating.GOOD, 0)), durationMs = 1000)
        assertEquals(3, commit.newCursor)
        assertEquals(2, commit.committedCount)
        plan = b.observeActiveBook().first()!!
        assertEquals(3, plan.cursor)
        assertEquals(2, plan.learnedCount)
        assertEquals(2, plan.remainingNewCount)
        assertEquals(1, plan.unitRangeNewCount) // 范围内剩 word4? word4 已学；范围 2..3 = word3(新) + word4(已学) → 1
        assertNotNull(plan.startedAt)
        // 单元范围 2..3 生效时，position 4 不在范围内
        assertTrue(g.study.getNextNewWords(1, 10).isEmpty())
        b.setUnitRange(1, null)
        assertEquals(listOf("banana"), g.study.getNextNewWords(1, 10).map { it.spelling }) // cursor=3 → 仅 position 4 (banana)

        // 重置：word4 仅属 cet4 → 状态删除；word1 同属 cet4/zk → 保留；cursor=0，unitRange 清空
        b.resetBookProgress(1)
        plan = b.observeBookPlan(1).first()!!
        assertEquals(0, plan.cursor)
        assertEquals(1, plan.learnedCount)
        assertNull(plan.unitRange)
        assertNull(plan.startedAt)
        assertNull(g.study.getStudyState(4))
        assertNotNull(g.study.getStudyState(1))
        assertEquals(3, plan.remainingNewCount)

        // 词表读取
        assertEquals(listOf("abandon", "apple", "apply", "banana"), b.getBookWords(1).map { it.word.spelling })
        assertEquals(listOf("apple", "apply"), b.getBookWords(1, UnitRange(2, 3)).map { it.word.spelling })
        assertEquals(listOf("apple", "apply"), b.observeBookWords(1, UnitRange(2, 3)).first().map { it.word.spelling })
        assertEquals("cet4", b.getBookByCode("cet4")?.code)
        assertNull(b.getBook(999))
    }

    @Test
    fun customBook_previewImportSkipReplaceDelete() = runBlocking {
        val b = g.books
        val entries = listOf(
            CustomBookEntry("apple", "n. 苹果（导入释义）"),
            CustomBookEntry("Apple", "n. 重复"),
            CustomBookEntry("zealous", "a. 热心的"),
            CustomBookEntry("   ", "n. 空拼写"),
            CustomBookEntry("ghost", "   "),
        )
        val preview = b.previewCustomBook(entries)
        assertEquals(5, preview.totalInput)
        assertEquals(2, preview.validUniqueCount)
        assertEquals(1, preview.matchedEcdictCount)
        assertEquals(1, preview.newWordCount)
        assertEquals(1, preview.duplicateCount)
        assertEquals(2, preview.invalidCount)
        assertEquals(0.5f, preview.recognizedRate)
        assertEquals(listOf("apple"), preview.matchedSamples)
        assertEquals(listOf("zealous"), preview.newSamples)

        val res = b.importCustomBook(CustomBookImportRequest("我的词书", entries))
        assertFalse(res.skippedExisting)
        assertEquals(2, res.importedCount)
        assertEquals(1, res.reusedEcdictCount)
        assertEquals(1, res.createdWordCount)
        assertEquals(1, res.duplicateCount)
        assertEquals(2, res.invalidCount)
        assertTrue(res.book.isCustom)
        assertEquals(com.personal.offlinevocab.core.model.BookSource.IMPORT, res.book.source)
        assertEquals(2, res.book.total)
        val bookId = res.book.id

        // ECDICT 词复用原 id；未收录词新建 IMPORT 行
        assertEquals(3L, g.words.findWordBySpelling("apple")?.id)
        assertEquals("n. 苹果", g.words.findWordBySpelling("apple")?.translation)
        val zealous = g.words.findWordBySpelling("zealous")!!
        assertEquals(WordSource.IMPORT, zealous.source)
        assertEquals("a. 热心的", zealous.translation)
        assertEquals(listOf("apple", "zealous"), g.words.observeWordList(WordListQuery(bookId = bookId)).first().map { it.word.spelling })
        assertEquals(listOf("apple", "zealous"), b.getBookWords(bookId).map { it.word.spelling })
        assertEquals(listOf(1, 2), b.getBookWords(bookId).map { it.position })

        // 学习自定义词书的词可正常结算
        val commit = g.study.commitLearnSession(bookId, listOf(LearnOutcome(zealous.id, Rating.GOOD, 0)), durationMs = 10)
        assertEquals(2, commit.newCursor)
        assertEquals(1, b.observeBookPlan(bookId).first()!!.learnedCount)

        // 同名再次导入：默认跳过
        val skipped = b.importCustomBook(CustomBookImportRequest(" 我的词书 ", entries))
        assertTrue(skipped.skippedExisting)
        assertEquals(bookId, skipped.book.id)
        assertEquals(0, skipped.importedCount)
        assertEquals(2, b.getBookWords(bookId).size)

        // replaceExisting=true：替换词表，保留书 id
        val replaced = b.importCustomBook(
            CustomBookImportRequest("我的词书", listOf(CustomBookEntry("zealous", "x"), CustomBookEntry("newton", "n. 牛顿")), replaceExisting = true)
        )
        assertFalse(replaced.skippedExisting)
        assertEquals(bookId, replaced.book.id)
        assertEquals(2, replaced.importedCount)
        assertEquals(1, replaced.reusedEcdictCount)
        assertEquals(1, replaced.createdWordCount)
        assertEquals(listOf("zealous", "newton"), b.getBookWords(bookId).map { it.word.spelling })
        assertEquals(0, b.observeBookPlan(bookId).first()!!.cursor)
        assertNull(b.observeBookPlan(bookId).first()!!.startedAt)

        // 排序：内置 → 自定义 → 生词本（生词本尚未创建时不出现）
        assertEquals(listOf("cet4", "zk", "custom-$bookId"), b.observeBooks().first().map { it.book.code })

        // 删除自定义词书：词行保留，active_book 清空；内置/生词本不可删
        b.setActiveBook(bookId)
        b.deleteCustomBook(bookId)
        assertNull(b.getBook(bookId))
        assertNull(b.observeActiveBook().first())
        assertNotNull(g.words.findWordBySpelling("zealous"))
        for (bad in listOf(1L, 999L)) {
            var threw = false
            try {
                b.deleteCustomBook(bad)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue(threw)
        }
        // 超过 5000 上限
        var threwLimit = false
        try {
            b.importCustomBook(CustomBookImportRequest("too big", (1..5001).map { CustomBookEntry("w$it", "释义$it") }))
        } catch (_: IllegalArgumentException) {
            threwLimit = true
        }
        assertTrue(threwLimit)
    }

    @Test
    fun studyRepository_learnReviewVerifyMasterResumeOverviewAndSnapshot() = runBlocking {
        val s = g.study
        assertEquals(0, s.countTodayLearnedNew())
        assertTrue(s.getDueWords(10).isEmpty())
        assertTrue(s.getNextNewWords(1, 0).isEmpty())
        assertEquals(listOf("abandon", "apple", "apply", "banana"), s.getNextNewWords(1, 10).map { it.spelling })

        // 学习课结算
        val commit = s.commitLearnSession(
            bookId = 1,
            outcomes = listOf(
                LearnOutcome(1, Rating.GOOD, 0),
                LearnOutcome(2, Rating.HARD, 2),
                LearnOutcome(3, Rating.AGAIN, 8, mastered = false),
            ),
            durationMs = 5000,
        )
        assertEquals(3, commit.committedCount)
        assertEquals(2, commit.newCursor) // word1 pos1, word3 pos2（word2 不在 cet4）
        assertEquals(listOf(CardStatus.LEARNING, CardStatus.LEARNING, CardStatus.RELEARNING), commit.states.map { it.status })
        assertEquals(3, s.countTodayLearnedNew())
        val stat0 = s.observeTodayStat().first()!!
        assertEquals("2026-12-20", stat0.day)
        assertEquals(3, stat0.newLearned)
        assertEquals(1, stat0.againCount)
        assertEquals(5000L, stat0.durationMs)
        assertEquals(0, stat0.reviews)
        assertEquals(3, g.reviewLogsHelper().getAll().count { it.sessionType == "LEARN" })
        assertEquals(2, g.db.bookDao().getProgress(1)?.cursor)

        // 次日：三个词均到期
        g.clock.current = T0 + DAY_MS // 2026-12-21 10:00
        val due = s.getDueWords(10)
        assertEquals(listOf(1L, 2L, 3L), due.map { it.word.id })
        assertEquals(listOf(1L, 2L, 3L), s.getDueWords(10).map { it.state.wordId })

        // 正常复习逐词提交
        val applied = s.applyReview(2, Rating.GOOD, durationMs = 2500)
        assertEquals(CardStatus.REVIEW, applied.state.status)
        assertEquals(2.0, applied.state.stability, 1e-9)
        assertEquals(T0 + 3 * DAY_MS - 10 * 3600_000L, applied.state.dueAt) // 2026-12-23 00:00 +08
        assertEquals(SessionType.REVIEW, applied.log.sessionType)
        assertEquals(Rating.GOOD, applied.log.rating)
        assertEquals(1.0, applied.log.elapsedDays, 1e-9)
        assertEquals(2.0, applied.log.scheduledDays, 1e-9)
        assertTrue(applied.log.id > 0)
        val stat1 = s.observeTodayStat().first()!!
        assertEquals("2026-12-21", stat1.day)
        assertEquals(1, stat1.reviews)
        assertEquals(0, stat1.againCount)
        assertEquals(2500L, stat1.durationMs)

        // 验证卡：不改状态、不改每日统计，只记 REVIEW_VERIFY 日志
        val beforeState = s.getStudyState(1)
        s.logReviewVerify(1, correct = false, durationMs = 999)
        assertEquals(beforeState, s.getStudyState(1))
        assertEquals(stat1, s.observeTodayStat().first())
        val verifyLog = g.reviewLogsHelper().getAll().last()
        assertEquals("REVIEW_VERIFY", verifyLog.sessionType)
        assertEquals(Rating.AGAIN.value, verifyLog.rating)
        assertEquals(0.0, verifyLog.elapsedDays, 0.0)
        assertEquals(0.0, verifyLog.scheduledDays, 0.0)

        // 标熟（无记录词新建 MASTERED）/ 到期查询排除 / 恢复学习
        val masteredNew = s.markMastered(4)
        assertEquals(CardStatus.MASTERED, masteredNew.status)
        assertEquals(com.personal.offlinevocab.core.model.MasteredBy.MANUAL, masteredNew.masteredBy)
        assertEquals(T0 + DAY_MS, masteredNew.masteredAt)
        assertEquals(0, masteredNew.reps)
        assertEquals(2, s.observeDueCount().first()) // word1(LEARNING, day1) 与 word3(RELEARNING, day1)；word2 在 day3，word4 MASTERED
        assertTrue(s.getDueWords(10).none { it.word.id == 4L })
        assertEquals(masteredNew, s.markMastered(4)) // 幂等

        val resumed4 = s.resumeLearning(4)!!
        assertEquals(CardStatus.REVIEW, resumed4.status)
        assertEquals(g.clock.now(), resumed4.dueAt)
        assertNull(resumed4.masteredAt)
        assertNull(resumed4.masteredBy)
        assertNull(s.resumeLearning(4)) // 非 MASTERED 返回 null
        assertNull(s.resumeLearning(5))
        // word1/word3 due 更早（day1 00:00，按 wordId 升序），其次 word4（dueAt=now = T1）；word2 在 day3 不到期
        assertEquals(listOf(1L, 3L, 4L), s.getDueWords(10).map { it.word.id })

        // 已有状态的词标熟 → MASTERED；applyReview 不得修改 MASTERED；恢复保留 lastReviewAt
        s.markMastered(1)
        assertEquals(CardStatus.MASTERED, s.getStudyState(1)!!.status)
        var threw = false
        try {
            s.applyReview(1, Rating.GOOD)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        val resumed1 = s.resumeLearning(1)!!
        assertEquals(CardStatus.REVIEW, resumed1.status)
        assertEquals(T0, resumed1.lastReviewAt)
        assertEquals(g.clock.now(), resumed1.dueAt)

        // 首页聚合
        g.books.setActiveBook(1)
        val home = s.observeHomeOverview().first()
        assertEquals("cet4", home.activeBook?.code)
        assertEquals(0, home.todayNewLearned) // day1 只复习，未学新词
        assertEquals(20, home.dailyNewTarget)
        assertEquals(3, home.dueReviewCount) // word3, word4, word1
        assertEquals(1, home.todayReviewsDone)
        assertEquals(0, home.masteredCount)
        // 当前词书已学：word1(REVIEW), word3(RELEARNING), word4(REVIEW) = 3；剩 word5 → 可学 1
        assertEquals(3, home.activeBookPlan!!.learnedCount)
        assertEquals(1, home.newWordsToLearnNow)

        // 快照往返 / 损坏 / 版本不匹配 / 清除
        val snap = SessionSnapshot(
            bookId = 1,
            groupIndex = 1,
            pending = listOf(SessionWordSnapshot(5, "banana", Gate.SPELL, 2, 1, false, attempts = 3)),
            current = SessionWordSnapshot(1, "abandon", Gate.CHOICE_MEANING, 1, 0, false),
            completed = listOf(SessionResult(3, Rating.HARD, 1, true, true, 4)),
            totalErrors = 2,
            cursorPosition = 4,
            savedAt = 12345L,
        )
        s.saveSessionSnapshot(snap)
        assertEquals(snap, s.loadSessionSnapshot())
        g.db.metaDao().put(com.personal.offlinevocab.core.database.MetaEntity(StudyRepositoryImpl.KEY_SESSION_SNAPSHOT, "{bad json"))
        assertNull(s.loadSessionSnapshot())
        s.saveSessionSnapshot(snap.copy(version = 99))
        assertNull(s.loadSessionSnapshot())
        s.saveSessionSnapshot(snap)
        s.clearSessionSnapshot()
        assertNull(s.loadSessionSnapshot())
    }

    @Test
    fun notebookRepository_syncsVirtualBookNetesAndWrongWords() = runBlocking {
        val n = g.notebook
        assertFalse(n.addToNotebook(999))
        assertTrue(n.addToNotebook(1))
        assertFalse(n.addToNotebook(1))
        var nbBook = g.books.getNotebookBook()
        assertEquals("notebook", nbBook.code)
        assertEquals(1, nbBook.total)
        assertEquals(listOf("abandon"), g.books.getBookWords(nbBook.id).map { it.word.spelling })
        assertEquals(listOf(1), g.books.getBookWords(nbBook.id).map { it.position })

        g.clock.current += 1000
        assertTrue(n.addToNotebook(3))
        assertEquals(2, n.observeNotebookCount().first())
        assertEquals(listOf("apple", "abandon"), n.observeNotebook().first().map { it.word.spelling }) // addedAt 倒序
        assertTrue(n.isInNotebook(3))
        assertTrue(n.observeIsInNotebook(3).first())
        nbBook = g.books.getNotebookBook()
        assertEquals(2, nbBook.total)
        assertEquals(2, g.books.getBookWords(nbBook.id).size)
        // 生词本虚拟词书出现在词书列表最后
        assertEquals(listOf("cet4", "zk", "notebook"), g.books.observeBooks().first().map { it.book.code })

        // 生词本词书可直接进入新词学习
        assertEquals(listOf("abandon", "apple"), g.study.getNextNewWords(nbBook.id, 10).map { it.spelling })
        val commit = g.study.commitLearnSession(nbBook.id, listOf(LearnOutcome(1, Rating.GOOD, 0)), durationMs = 100)
        assertEquals(1, commit.newCursor)

        assertTrue(n.removeFromNotebook(1))
        assertFalse(n.removeFromNotebook(1))
        assertEquals(1, n.observeNotebookCount().first())
        assertEquals(listOf("apple"), g.books.getBookWords(nbBook.id).map { it.word.spelling })
        assertEquals(1, g.books.getBook(nbBook.id)?.total)
        assertTrue(n.toggleNotebook(4))
        assertFalse(n.toggleNotebook(4))
        assertFalse(n.toggleNotebook(999))

        // 笔记
        val noteId = n.addNote(1, "  hello  ")
        assertEquals("hello", n.observeNotes(1).first().single().content)
        assertTrue(n.updateNote(noteId, " world "))
        assertEquals("world", n.observeNotes(1).first().single().content)
        assertEquals(noteId, n.observeAllNotes().first().single().note.id)
        assertEquals("abandon", n.observeAllNotes().first().single().word.spelling)
        assertFalse(n.updateNote(9999, "x"))
        var threw = false
        try {
            n.addNote(1, "   ")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(n.deleteNote(noteId))
        assertFalse(n.deleteNote(noteId))
        assertTrue(n.observeNotes(1).first().isEmpty())

        // 错词：最近 30 天 rating=AGAIN，按次数降序、最近时间降序
        val now = g.clock.now()
        g.reviewLogsHelper().insertAll(
            listOf(
                ReviewLogEntity(wordId = 1, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = now - DAY_MS),
                ReviewLogEntity(wordId = 1, sessionType = "REVIEW_VERIFY", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = now - 2 * DAY_MS),
                ReviewLogEntity(wordId = 1, sessionType = "REVIEW", rating = 3, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = now),
                ReviewLogEntity(wordId = 3, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = now - 40 * DAY_MS),
                ReviewLogEntity(wordId = 3, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = now - 3 * DAY_MS),
                ReviewLogEntity(wordId = 4, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = now - 3600_000L),
            )
        )
        val wrong = n.observeWrongWords().first()
        assertEquals(listOf(1L, 4L, 3L), wrong.map { it.word.id })
        assertEquals(listOf(2, 1, 1), wrong.map { it.wrongCount })
        assertEquals(listOf(now - DAY_MS, now - 3600_000L, now - 3 * DAY_MS), wrong.map { it.lastWrongAt })
        assertEquals("abandon", wrong.first().word.spelling)
    }

    @Test
    fun lookupRepository_dictsQueryHistoryFavoritesCache() = runBlocking {
        val l = g.lookup
        val metaA = DictSourceMeta(title = "词典A", description = "d", author = "me", copyright = "MIT")
        val r1 = l.importDictSource(
            metaA,
            listOf(
                DictEntryDraft("good", listOf("well", "best"), "<b>good</b>"),
                DictEntryDraft("   ", emptyList(), "bad"),
                DictEntryDraft("well", emptyList(), "A-well"),
            ),
        )
        assertTrue(r1.imported)
        assertFalse(r1.skipped)
        assertEquals(2, r1.entryCount)
        val sourceA = r1.sourceId!!
        val domA = l.getDictSource(sourceA)!!
        assertEquals("me", domA.author)
        assertEquals("MIT", domA.copyright)
        assertEquals(2, domA.entryCount)
        assertEquals(sourceA, l.findDictSourceByTitle(" 词典A ")?.id)

        // 同名 SKIP
        val skip = l.importDictSource(metaA, listOf(DictEntryDraft("x", emptyList(), "y")), DuplicateDictPolicy.SKIP)
        assertTrue(skip.skipped)
        assertFalse(skip.imported)
        assertEquals(sourceA, skip.sourceId)
        assertEquals(2, skip.entryCount)
        assertEquals(1, l.observeDictSources().first().size)

        val rB = l.importDictSource(DictSourceMeta(title = "词典B", author = "other"), listOf(DictEntryDraft("good", emptyList(), "B-good")))
        val sourceB = rB.sourceId!!
        assertEquals(1, rB.entryCount)
        assertEquals(listOf("词典A", "词典B"), l.observeDictSources().first().map { it.title })

        // 多词典查询：headword 精确优先于 aliases
        val wellHits = l.queryExtensionDicts("well")
        assertEquals(1, wellHits.size)
        assertEquals("well", wellHits.first().entry.headword)
        assertEquals("A-well", wellHits.first().entry.definition)
        val bestHits = l.queryExtensionDicts("BEST")
        assertEquals(listOf("词典A"), bestHits.map { it.source.title })
        assertEquals("good", bestHits.first().entry.headword)
        assertEquals(listOf("well", "best"), bestHits.first().entry.aliases)

        // 禁用词典不出结果；启用恢复；排序影响结果顺序
        l.setDictSourceEnabled(sourceA, false)
        assertTrue(l.queryExtensionDicts("best").isEmpty())
        assertEquals(listOf("词典B"), l.queryExtensionDicts("good").map { it.source.title })
        l.setDictSourceEnabled(sourceA, true)
        assertEquals(listOf("词典A", "词典B"), l.queryExtensionDicts("good").map { it.source.title })
        l.reorderDictSources(listOf(sourceB))
        assertEquals(listOf("词典B", "词典A"), l.observeDictSources().first().map { it.title })
        assertEquals(listOf("词典B", "词典A"), l.queryExtensionDicts("good").map { it.source.title })
        assertEquals(listOf("good"), l.queryExtensionPrefix("GO", 10))

        // OVERWRITE
        val over = l.importDictSource(metaA, listOf(DictEntryDraft("cancel", emptyList(), "取消")), DuplicateDictPolicy.OVERWRITE)
        assertTrue(over.imported)
        assertFalse(over.skipped)
        assertEquals(1, over.entryCount)
        assertTrue(l.queryExtensionDicts("best").isEmpty())
        assertEquals(listOf("cancel"), l.queryExtensionDicts("cancel").map { it.entry.headword })
        assertEquals(2, l.observeDictSources().first().size)

        // 删除
        l.deleteDictSource(sourceB)
        assertEquals(listOf("词典A"), l.observeDictSources().first().map { it.title })

        // 历史：同一 query 去重保留最新
        l.recordLookup("   ")
        l.recordLookup(" Apple ")
        val t1 = g.clock.now()
        g.clock.current += 1000
        l.recordLookup("apple")
        val t2 = g.clock.now()
        g.clock.current += 1000
        l.recordLookup("banana")
        var history = l.observeHistory(10).first()
        assertEquals(listOf("banana", "apple"), history.map { it.query })
        assertEquals(listOf(g.clock.now(), t2), history.map { it.lookedAt })
        assertTrue(t2 > t1)
        l.deleteHistory("banana")
        history = l.observeHistory(10).first()
        assertEquals(listOf("apple"), history.map { it.query })
        l.clearHistory()
        assertTrue(l.observeHistory(10).first().isEmpty())

        // 收藏
        assertFalse(l.addFavorite("  "))
        assertTrue(l.addFavorite(" apple "))
        assertFalse(l.addFavorite("apple"))
        assertTrue(l.observeIsFavorite("apple").first())
        assertFalse(l.observeIsFavorite("pear").first())
        assertEquals(listOf("apple"), l.observeFavorites().first().map { it.query })
        assertFalse(l.toggleFavorite("apple"))
        assertTrue(l.toggleFavorite("apple"))
        assertTrue(l.removeFavorite("apple"))
        assertFalse(l.removeFavorite("apple"))

        // 在线缓存
        l.putOnlineCache(OnlineCacheEntry("Cancel", "{\"x\":1}", 100L))
        val cached = l.getOnlineCache("CANCEL")!!
        assertEquals("cancel", cached.queryLc)
        assertEquals("{\"x\":1}", cached.resultJson)
        assertEquals(100L, cached.fetchedAt)
        l.clearOnlineCache()
        assertNull(l.getOnlineCache("cancel"))
    }

    private fun TestGraph.reviewLogsHelper() = db.reviewLogDao()
}
