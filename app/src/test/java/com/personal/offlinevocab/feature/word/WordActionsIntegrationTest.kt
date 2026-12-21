package com.personal.offlinevocab.feature.word

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.StudyStateEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.practice.Proficiency
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.word.ui.WORD_UI_DAY_MS
import com.personal.offlinevocab.feature.word.ui.WORD_UI_HOUR_MS
import com.personal.offlinevocab.feature.word.ui.WORD_UI_T0
import com.personal.offlinevocab.feature.word.ui.WordUiGraph
import com.personal.offlinevocab.feature.word.ui.seedWordUiGraph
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

/**
 * A10 集成测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler）：
 * WordActions 生词本/虚拟词书同步、笔记 CRUD 与详情刷新、标熟/恢复学习、基于真实日志的 30 天错词窗口与排序、
 * word 不存在/详情稀疏数据的仓库口径。
 */
@RunWith(RobolectricTestRunner::class)
class WordActionsIntegrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordUiGraph
    private lateinit var actions: WordActions

    @Before
    fun setUp() {
        g = WordUiGraph(context)
        seedWordUiGraph(g)
        actions = WordActions(g.notebook, g.study)
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun wordActions_notebookAddToggleRemove_syncsObserversAndVirtualBook() = runBlocking {
        assertFalse(actions.isInNotebook(1))
        assertTrue(actions.addToNotebook(1))
        assertFalse(actions.addToNotebook(1)) // 幂等
        assertTrue(actions.isInNotebook(1))
        assertTrue(g.notebook.observeIsInNotebook(1).first())
        assertEquals(1, g.notebook.observeNotebookCount().first())
        val notebookEntries = g.notebook.observeNotebook().first()
        assertEquals(listOf("abandon"), notebookEntries.map { it.word.spelling })
        assertEquals(WORD_UI_T0, notebookEntries.single().addedAt)
        assertNull(notebookEntries.single().studyState)

        // 同步生词本虚拟词书：book.total / book_word / 详情 bookCodes 与 inNotebook。
        var book = g.books.getNotebookBook()
        assertEquals("notebook", book.code)
        assertEquals(1, book.total)
        var rows = g.books.getBookWords(book.id)
        assertEquals(listOf("abandon"), rows.map { it.word.spelling })
        assertEquals(listOf(1), rows.map { it.position })
        var detail = g.words.getWordDetail(1)!!
        assertTrue(detail.inNotebook)
        assertTrue(detail.bookCodes.contains("notebook"))

        // 加入 apple（时钟推进 1 秒 → addedAt 倒序在前）。
        g.clock.current += 1000
        assertTrue(actions.addToNotebook(3))
        assertEquals(2, g.notebook.observeNotebookCount().first())
        assertEquals(listOf("apple", "abandon"), g.notebook.observeNotebook().first().map { it.word.spelling })
        book = g.books.getNotebookBook()
        assertEquals(2, book.total)
        rows = g.books.getBookWords(book.id)
        assertEquals(listOf("abandon", "apple"), rows.map { it.word.spelling })
        assertEquals(listOf(1, 2), rows.map { it.position })

        // 切换：apple 已在 → 移出返回 false。
        assertFalse(actions.toggleNotebook(3))
        assertFalse(actions.isInNotebook(3))
        assertEquals(1, g.notebook.observeNotebookCount().first())
        assertEquals(1, g.books.getNotebookBook().total)
        assertEquals(listOf("abandon"), g.books.getBookWords(book.id).map { it.word.spelling })
        assertFalse(g.words.getWordDetail(3)!!.inNotebook)
        assertFalse(g.words.getWordDetail(3)!!.bookCodes.contains("notebook"))

        // 再切换：apple 加入 → 返回 true。
        assertTrue(actions.toggleNotebook(3))
        assertTrue(actions.isInNotebook(3))
        assertEquals(2, g.books.getNotebookBook().total)

        // 移出 abandon。
        assertTrue(actions.removeFromNotebook(1))
        assertFalse(actions.removeFromNotebook(1))
        assertEquals(1, g.notebook.observeNotebookCount().first())
        assertEquals(listOf("apple"), g.notebook.observeNotebook().first().map { it.word.spelling })
        book = g.books.getNotebookBook()
        assertEquals(1, book.total)
        assertEquals(listOf("apple"), g.books.getBookWords(book.id).map { it.word.spelling })
        detail = g.words.getWordDetail(1)!!
        assertFalse(detail.inNotebook)
        assertFalse(detail.bookCodes.contains("notebook"))

        // 不存在的词：不写入。
        assertFalse(actions.addToNotebook(999))
        assertFalse(actions.removeFromNotebook(999))
        assertFalse(actions.toggleNotebook(999))
        assertEquals(1, g.notebook.observeNotebookCount().first())
        // 生词本操作不写 study_state。
        assertNull(g.study.getStudyState(1))
        assertNull(g.study.getStudyState(3))
    }

    @Test
    fun wordActions_notesCrud_blankValidationAndDetailRefresh() = runBlocking {
        // 空/空白校验：不调用仓库，不写库。
        assertEquals(NoteActionResult.BlankContent, actions.addNote(1, ""))
        assertEquals(NoteActionResult.BlankContent, actions.addNote(1, "   \n  "))
        assertTrue(g.notebook.observeNotes(1).first().isEmpty())
        assertTrue(g.words.getWordDetail(1)!!.notes.isEmpty())

        // 新增。
        val r1 = actions.addNote(1, "  first note  ")
        assertTrue(r1 is NoteActionResult.Saved)
        val id1 = (r1 as NoteActionResult.Saved).noteId
        assertTrue(id1 > 0)
        var notes = g.notebook.observeNotes(1).first()
        assertEquals(listOf("first note"), notes.map { it.content })
        assertEquals(WORD_UI_T0, notes.single().createdAt)
        assertEquals(WORD_UI_T0, notes.single().updatedAt)
        assertEquals(listOf("first note"), g.words.getWordDetail(1)!!.notes.map { it.content })

        // 第二条（时钟推进 → createdAt 更新，排在前面）。
        g.clock.current += 1000
        val r2 = actions.addNote(1, "second note")
        val id2 = (r2 as NoteActionResult.Saved).noteId
        assertEquals(listOf("second note", "first note"), g.notebook.observeNotes(1).first().map { it.content })
        assertEquals(listOf("second note", "first note"), g.words.getWordDetail(1)!!.notes.map { it.content })

        // 更新：空白被拦截；正常更新刷新 updatedAt 与全部笔记排序（updatedAt 降序）。
        assertEquals(NoteActionResult.BlankContent, actions.updateNote(id1, "   "))
        assertEquals("first note", g.notebook.observeNotes(1).first().first { it.id == id1 }.content)
        g.clock.current += 1000
        assertEquals(NoteActionResult.Saved(id1), actions.updateNote(id1, "  first edited  "))
        notes = g.notebook.observeNotes(1).first()
        val edited = notes.first { it.id == id1 }
        assertEquals("first edited", edited.content)
        assertEquals(WORD_UI_T0 + 2000, edited.updatedAt)
        assertEquals(WORD_UI_T0, edited.createdAt)
        // createdAt 降序：second(id2, T0+1000) 在 first edited(id1, T0) 之前。
        assertEquals(listOf(id2, id1), notes.map { it.id })
        assertEquals("first edited", g.words.getWordDetail(1)!!.notes.first { it.id == id1 }.content)
        // 全部笔记按 updatedAt 降序：first edited(T0+2000) 在前。
        val all = g.notebook.observeAllNotes().first()
        assertEquals(listOf(id1, id2), all.map { it.note.id })
        assertEquals(listOf("abandon", "abandon"), all.map { it.word.spelling })

        // 目标不存在。
        assertEquals(NoteActionResult.NotFound, actions.updateNote(9999, "ghost"))

        // 删除：详情 notes 与 observeNotes 即时刷新；不存在的删除返回 false。
        assertTrue(actions.deleteNote(id2))
        assertFalse(actions.deleteNote(id2))
        assertEquals(listOf(id1), g.notebook.observeNotes(1).first().map { it.id })
        assertEquals(listOf(id1), g.words.getWordDetail(1)!!.notes.map { it.id })
        assertEquals(listOf(id1), g.notebook.observeAllNotes().first().map { it.note.id })

        // 其他词笔记互不影响。
        assertTrue(actions.addNote(2, "abandoned note") is NoteActionResult.Saved)
        assertEquals(listOf(id1), g.notebook.observeNotes(1).first().map { it.id })
        assertEquals(listOf("abandoned note"), g.notebook.observeNotes(2).first().map { it.content })
    }

    @Test
    fun wordActions_markMasteredAndResumeLearning_contract() = runBlocking {
        // 未学习词标熟：新建 MASTERED/MANUAL 行（dueAt 不参与排期），L7。
        val mastered = actions.markMastered(1)
        assertEquals(CardStatus.MASTERED, mastered.status)
        assertEquals(MasteredBy.MANUAL, mastered.masteredBy)
        assertEquals(WORD_UI_T0, mastered.masteredAt)
        assertEquals(0, mastered.reps)
        assertEquals(0, mastered.lapses)
        assertEquals(7, Proficiency.dotLevel(mastered))
        assertTrue(g.study.getDueWords(10).isEmpty())
        assertEquals(0, g.study.observeDueCount().first())
        val detailAfterMaster = g.words.getWordDetail(1)!!
        assertEquals(CardStatus.MASTERED, detailAfterMaster.studyState?.status)
        assertEquals(MasteredBy.MANUAL, detailAfterMaster.studyState?.masteredBy)

        // 幂等：masteredAt 不变。
        g.clock.current += 5000
        val again = actions.markMastered(1)
        assertEquals(mastered, again)
        assertEquals(WORD_UI_T0, again.masteredAt)

        // 恢复学习：REVIEW / dueAt=now / 清空 mastered 字段 / 从未复习过的词 lastReviewAt=now。
        val resumeNow = g.clock.now()
        val resumed = actions.resumeLearning(1)!!
        assertEquals(CardStatus.REVIEW, resumed.status)
        assertEquals(resumeNow, resumed.dueAt)
        assertNull(resumed.masteredAt)
        assertNull(resumed.masteredBy)
        assertEquals(resumeNow, resumed.lastReviewAt)
        val due = g.study.getDueWords(10)
        assertEquals(listOf(1L), due.map { it.word.id })
        assertEquals(1, g.study.observeDueCount().first())
        // 已不是 MASTERED → 再次恢复返回 null 且不改数据。
        assertNull(actions.resumeLearning(1))
        assertEquals(resumed, g.study.getStudyState(1))

        // 已学习词：先学（昨日 HARD），resume 对非 MASTERED 无效；标熟保留状态字段；恢复保留 lastReviewAt。
        g.clock.current = WORD_UI_T0 - WORD_UI_DAY_MS
        val commit = g.study.commitLearnSession(
            bookId = 1L,
            outcomes = listOf(LearnOutcome(wordId = 3, rating = Rating.HARD, errors = 1, mastered = true)),
            durationMs = 1200L,
        )
        val learned = commit.states.single()
        assertFalse(learned.isMastered)
        g.clock.current = WORD_UI_T0
        assertNull(actions.resumeLearning(3))
        assertEquals(learned, g.study.getStudyState(3))

        val masteredLearned = actions.markMastered(3)
        assertEquals(CardStatus.MASTERED, masteredLearned.status)
        assertEquals(MasteredBy.MANUAL, masteredLearned.masteredBy)
        assertEquals(WORD_UI_T0, masteredLearned.masteredAt)
        assertEquals(learned.stability, masteredLearned.stability, 0.0)
        assertEquals(learned.reps, masteredLearned.reps)

        g.clock.current += 10_000
        val resumedLearned = actions.resumeLearning(3)!!
        assertEquals(CardStatus.REVIEW, resumedLearned.status)
        assertEquals(g.clock.now(), resumedLearned.dueAt)
        assertNull(resumedLearned.masteredAt)
        assertNull(resumedLearned.masteredBy)
        assertEquals(learned.lastReviewAt, resumedLearned.lastReviewAt)
        assertTrue(g.study.getDueWords(10).any { it.word.id == 3L })

        // 预置 GRADUATED：标熟幂等返回 GRADUATED；恢复同样清空 mastered 字段。
        g.db.studyDao().upsertState(
            StudyStateEntity(
                wordId = 2,
                status = CardStatus.MASTERED.dbValue,
                stability = 12.0,
                difficulty = 5.0,
                dueAt = Long.MAX_VALUE,
                lastReviewAt = WORD_UI_T0 - 5 * WORD_UI_DAY_MS,
                reps = 3,
                lapses = 0,
                masteredAt = WORD_UI_T0 - 1000,
                masteredBy = MasteredBy.GRADUATED.dbValue,
            ),
        )
        val idempotentGraduated = actions.markMastered(2)
        assertEquals(CardStatus.MASTERED, idempotentGraduated.status)
        assertEquals(MasteredBy.GRADUATED, idempotentGraduated.masteredBy)
        assertEquals(WORD_UI_T0 - 1000, idempotentGraduated.masteredAt)
        val resumedGraduated = actions.resumeLearning(2)!!
        assertEquals(CardStatus.REVIEW, resumedGraduated.status)
        assertNull(resumedGraduated.masteredBy)
        assertEquals(WORD_UI_T0 - 5 * WORD_UI_DAY_MS, resumedGraduated.lastReviewAt)
    }

    @Test
    fun wrongWords_realReviewLogs_30DayWindowOrderingAndSessionTypes() = runBlocking {
        val t0 = WORD_UI_T0
        // apple(id=1): 窗口内 3 次 AGAIN（10 天前、5 天前、1 天前）+ 1 次 GOOD（不计）。
        g.clock.current = t0 - 10 * WORD_UI_DAY_MS
        g.study.applyReview(1, Rating.AGAIN)
        g.clock.current = t0 - 5 * WORD_UI_DAY_MS
        g.study.applyReview(1, Rating.AGAIN)
        g.clock.current = t0 - WORD_UI_DAY_MS
        g.study.applyReview(1, Rating.AGAIN)
        g.clock.current = t0 - WORD_UI_HOUR_MS
        g.study.applyReview(1, Rating.GOOD)

        // banana(id=5): LEARN AGAIN（2 天前）+ REVIEW_VERIFY AGAIN（2 小时前）→ 2 次。
        g.clock.current = t0 - 2 * WORD_UI_DAY_MS
        g.study.commitLearnSession(
            bookId = 1L,
            outcomes = listOf(LearnOutcome(wordId = 5, rating = Rating.AGAIN, errors = 1, mastered = false)),
            durationMs = 900L,
        )
        g.clock.current = t0 - 2 * WORD_UI_HOUR_MS
        g.study.logReviewVerify(5, correct = false)

        // apply(id=4): 1 次 AGAIN（36 小时前）。
        g.clock.current = t0 - 36 * WORD_UI_HOUR_MS
        g.study.applyReview(4, Rating.AGAIN)

        // dog(id=7): 40 天前（窗口外）+ 20 天前（窗口内）→ 1 次。
        g.clock.current = t0 - 40 * WORD_UI_DAY_MS
        g.study.applyReview(7, Rating.AGAIN)
        g.clock.current = t0 - 20 * WORD_UI_DAY_MS
        g.study.applyReview(7, Rating.AGAIN)

        // cat(id=6): 仅 31 天前 → 窗口外，不出现。
        g.clock.current = t0 - 31 * WORD_UI_DAY_MS
        g.study.applyReview(6, Rating.AGAIN)

        // egg(id=8): 恰好 30 天前（>= cutoff）→ 计入。
        g.clock.current = t0 - 30 * WORD_UI_DAY_MS
        g.study.applyReview(8, Rating.AGAIN)

        // fish(id=9): 30 天前前 1ms（< cutoff）→ 不计入。
        g.clock.current = t0 - 30 * WORD_UI_DAY_MS - 1
        g.study.applyReview(9, Rating.AGAIN)

        g.clock.current = t0
        val wrong = g.notebook.observeWrongWords().first()
        assertEquals(listOf(1L, 5L, 4L, 7L, 8L), wrong.map { it.word.id })
        assertEquals(listOf("abandon", "banana", "apply", "dog", "egg"), wrong.map { it.word.spelling })
        assertEquals(listOf(3, 2, 1, 1, 1), wrong.map { it.wrongCount })
        assertEquals(
            listOf(
                t0 - WORD_UI_DAY_MS,
                t0 - 2 * WORD_UI_HOUR_MS,
                t0 - 36 * WORD_UI_HOUR_MS,
                t0 - 20 * WORD_UI_DAY_MS,
                t0 - 30 * WORD_UI_DAY_MS,
            ),
            wrong.map { it.lastWrongAt },
        )
        wrong.forEach { item ->
            assertNotNull("studyState should be joined for ${item.word.spelling}", item.studyState)
            assertFalse(item.studyState!!.isMastered)
        }
        // REVIEW_VERIFY 日志不改变 study_state（banana 状态来自 LEARN AGAIN）。
        assertEquals(CardStatus.RELEARNING, wrong.first { it.word.id == 5L }.studyState!!.status)

        // 新 AGAIN（cat，当前时刻）即时进入错词列表，且同次数下按最近时间排在前面。
        g.study.applyReview(6, Rating.AGAIN)
        val updated = g.notebook.observeWrongWords().first()
        assertEquals(listOf(1L, 5L, 6L, 4L, 7L, 8L), updated.map { it.word.id })
        assertEquals(listOf(3, 2, 1, 1, 1, 1), updated.map { it.wrongCount })
        assertEquals(t0, updated.first { it.word.id == 6L }.lastWrongAt)
    }

    @Test
    fun wordRepository_missingWordEmitsNull_andSparseDetailDefaults() = runBlocking {
        assertNull(g.words.getWordDetail(999))
        assertNull(g.words.observeWordDetail(999).first())

        // apple(id=3): 无词形/原型词/词根/相关词/学习状态/笔记/生词本；仅 zk 词书。
        val apple = g.words.getWordDetail(3)!!
        assertEquals("apple", apple.word.spelling)
        assertTrue(apple.forms.isEmpty())
        assertTrue(apple.lemmas.isEmpty())
        assertTrue(apple.roots.isEmpty())
        assertTrue(apple.relatedWords.isEmpty())
        assertNull(apple.studyState)
        assertFalse(apple.inNotebook)
        assertTrue(apple.notes.isEmpty())
        assertEquals(listOf("zk"), apple.bookCodes)

        // abandon(id=1): 完整数据。
        val abandon = g.words.getWordDetail(1)!!
        assertEquals(listOf("p", "d", "i"), abandon.forms.map { it.kind })
        assertEquals(listOf("abandoned", "abandoned", "abandoning"), abandon.forms.map { it.form })
        assertTrue(abandon.lemmas.isEmpty())
        assertEquals(listOf("ab-"), abandon.roots.map { it.root })
        assertEquals(listOf("away"), abandon.roots.map { it.meaning })
        assertEquals(listOf("abandon", "abandoned"), abandon.roots.single().examples)
        val related = abandon.relatedWords.single()
        assertEquals("abandoned", related.word.spelling)
        assertEquals("same-root", related.relation)
        assertEquals("ab-", related.root)
        assertEquals(listOf("cet4", "zk"), abandon.bookCodes)

        // abandoned(id=2): 原型词为 abandon。
        val abandoned = g.words.getWordDetail(2)!!
        assertEquals(listOf("abandon"), abandoned.lemmas.map { it.spelling })
    }

    @Test
    fun systemAppClock_smoke() {
        val clock = SystemAppClock()
        assertTrue(clock.now() > 0L)
        assertNotNull(clock.zoneId())
    }
}
