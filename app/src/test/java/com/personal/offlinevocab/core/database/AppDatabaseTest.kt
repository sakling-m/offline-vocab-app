package com.personal.offlinevocab.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RobolectricTestRunner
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

@RunWith(RobolectricTestRunner::class)
class AppDatabaseTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun word(id: Long, spelling: String = "word$id", source: String = "ecdict") = WordEntity(
        id = id,
        spelling = spelling,
        sw = spelling.lowercase(),
        translation = "n. 释义$id",
        source = source,
    )

    private fun state(
        wordId: Long,
        status: String,
        dueAt: Long,
        masteredAt: Long? = null,
        masteredBy: String? = null,
    ) = StudyStateEntity(
        wordId = wordId,
        status = status,
        stability = 3.0,
        difficulty = 5.0,
        dueAt = dueAt,
        lastReviewAt = 1000L,
        reps = 1,
        lapses = 0,
        masteredAt = masteredAt,
        masteredBy = masteredBy,
    )

    @Test
    fun wordSpelling_isCaseInsensitiveUnique() = runBlocking {
        db.wordDao().insertWords(listOf(word(1, "Apple"), word(2, "apple"), word(3, "banana")))
        assertEquals(2, db.wordDao().countWords())
        assertEquals(1L, db.wordDao().findBySpelling("aPpLe")?.id)
        assertNull(db.wordDao().findBySpelling("APPLE ")?.takeIf { it.id == 2L })
    }

    @Test
    fun foreignKeys_cascadeAndRestrict() = runBlocking {
        db.wordDao().insertWords(listOf(word(1, "run"), word(2, "runs")))
        db.wordDao().insertWordForms(listOf(WordFormEntity(1, 1, "3", "runs")))
        db.wordDao().insertWordRoots(listOf(WordRootEntity(1, "test", "test", "root", "", "", "", "[]")))
        db.wordDao().insertWordRootRels(listOf(WordRootRelEntity(1, 1)))
        db.bookDao().upsertBook(BookEntity(1, "cet4", "四级", 2, false, "ecdict", null))
        db.bookDao().insertBookWords(listOf(BookWordEntity(1, 1, 1), BookWordEntity(1, 2, 2)))
        db.studyDao().upsertState(state(1, "REVIEW", 5000L))
        db.reviewLogDao().insert(ReviewLogEntity(wordId = 1, sessionType = "REVIEW", rating = 3, elapsedDays = 1.0, scheduledDays = 2.0, reviewedAt = 1000L))
        db.notebookDao().insert(NotebookItemEntity(1, 1000L))
        db.noteDao().insert(NoteEntity(wordId = 1, content = "note", createdAt = 1, updatedAt = 1))

        // 1) word_form FK：不存在的 word_id 被拒绝
        var fkThrew = false
        try {
            db.wordDao().insertWordForms(listOf(WordFormEntity(9, 999, "p", "ghost")))
        } catch (_: SQLiteConstraintException) {
            fkThrew = true
        }
        assertTrue(fkThrew)

        // 2) book_word 引用 word 且无 CASCADE：删除被书引用的 word 被拒绝
        var restrictThrew = false
        try {
            db.wordDao().clearWords()
        } catch (_: SQLiteConstraintException) {
            restrictThrew = true
        }
        assertTrue(restrictThrew)

        // 3) 先删 book_word；随后删除 word 触发 CASCADE
        db.bookDao().deleteBookWords(1)
        db.wordDao().clearWordForms()
        db.wordDao().clearWordRootRels()
        db.wordDao().clearWords()
        assertEquals(0, db.wordDao().countWords())
        assertNull(db.studyDao().getState(1))
        assertEquals(0, db.reviewLogDao().count())
        assertEquals(0, db.notebookDao().count())
        assertEquals(0, db.noteDao().count())

        // 4) 删除词根级联关联
        db.wordDao().upsertWord(word(5, "solo"))
        db.wordDao().insertWordRootRels(listOf(WordRootRelEntity(5, 1)))
        db.wordDao().clearWordRoots()
        assertEquals(0, db.wordDao().countRootRels())

        // 5) 删除词书级联 book_progress / book_unit_range
        db.bookDao().upsertBook(BookEntity(2, "custom", "自定义", 0, true, "import", 1L))
        db.bookDao().upsertProgress(BookProgressEntity(2, 10, 100L))
        db.bookDao().upsertUnitRange(BookUnitRangeEntity(2, 1, 5))
        db.bookDao().deleteBook(2)
        assertNull(db.bookDao().getProgress(2))
        assertNull(db.bookDao().getUnitRange(2))
    }

    @Test
    fun dueQueries_excludeMasteredAndRespectBoundary() = runBlocking {
        db.wordDao().insertWords((1L..6L).map { word(it) })
        val endOfToday = 10_000L
        db.studyDao().upsertStates(
            listOf(
                state(1, "REVIEW", 9_999L),          // 到期（今天最后一毫秒）
                state(2, "RELEARNING", 5_000L),      // 到期
                state(3, "REVIEW", 10_000L),         // 边界：等于次日本地零点 → 不到期
                state(4, "REVIEW", 3_000L, masteredAt = 1L, masteredBy = "MANUAL").copy(status = "MASTERED"), // MASTERED 不到期
                state(5, "LEARNING", 4_000L),        // 到期（学习课结算后的 LEARNING 次日起进入复习）
                state(6, "REVIEW", 11_000L),         // 未来到期
            )
        )
        // 即使 mastered 行写入了过去的 due_at，也必须被排除
        db.studyDao().upsertState(state(4, "MASTERED", 1L, masteredAt = 1L, masteredBy = "GRADUATED"))

        val due = db.studyDao().getDueWordRows(endOfToday, 10)
        assertEquals(listOf(5L, 2L, 1L), due.map { it.state.wordId }) // due_at 升序：4000, 5000, 9999
        assertEquals("word5", due[0].word.spelling)
        assertEquals(3, db.studyDao().countDue(endOfToday))
        assertEquals(1, db.studyDao().countMastered())

        val limited = db.studyDao().getDueWordRows(endOfToday, 1)
        assertEquals(listOf(5L), limited.map { it.state.wordId })
    }

    @Test
    fun nextNewWords_respectsCursorRangeAndStudyState() = runBlocking {
        db.wordDao().insertWords((1L..6L).map { word(it) })
        db.bookDao().upsertBook(BookEntity(1, "zk", "中考", 5, false, "ecdict", null))
        db.bookDao().insertBookWords((1..5).map { BookWordEntity(1, it.toLong(), it) })
        db.studyDao().upsertState(state(2, "LEARNING", 100_000L))

        // cursor=0：跳过已学的 word2 → 1,3,4
        assertEquals(listOf(1L, 3L, 4L), db.studyDao().getNextNewWords(1, 0, null, null, 3).map { it.id })
        // cursor=3：只剩 4,5（word2 已学）
        assertEquals(listOf(4L, 5L), db.studyDao().getNextNewWords(1, 3, null, null, 10).map { it.id })
        // 范围 2..4：word2 已学、word3 在 cursor 后、word4
        assertEquals(listOf(3L, 4L), db.studyDao().getNextNewWords(1, 0, 2, 4, 10).map { it.id })
        assertEquals(2, db.studyDao().countNextNewWords(1, 0, 2, 4))
    }

    @Test
    fun resetBookState_onlyDeletesStatesOwnedByThatBook() = runBlocking {
        db.wordDao().insertWords((1L..3L).map { word(it) })
        db.bookDao().upsertBook(BookEntity(1, "a", "A", 2, false, "ecdict", null))
        db.bookDao().upsertBook(BookEntity(2, "b", "B", 2, false, "ecdict", null))
        db.bookDao().insertBookWords(listOf(BookWordEntity(1, 1, 1), BookWordEntity(1, 2, 2)))
        db.bookDao().insertBookWords(listOf(BookWordEntity(2, 2, 1), BookWordEntity(2, 3, 2)))
        db.studyDao().upsertStates(
            listOf(
                state(1, "REVIEW", 1L), state(2, "REVIEW", 1L), state(3, "REVIEW", 1L),
            )
        )
        db.studyDao().deleteExclusiveStatesInBook(1)
        assertNull(db.studyDao().getState(1))      // 仅属于书 1 → 删除
        assertNotNull(db.studyDao().getState(2))   // 同属书 1、书 2 的共有词 → 保留（蓝图 F6）
        assertNotNull(db.studyDao().getState(3))   // 仅属于书 2 → 不受影响
    }

    @Test
    fun wrongWordsQuery_usesRecentThirtyDaysAndOrdersByCount() = runBlocking {
        db.wordDao().insertWords(listOf(word(1), word(2), word(3)))
        val cutoff = 1_000_000L
        val logs = listOf(
            // word1: 2 次近期 AGAIN
            ReviewLogEntity(wordId = 1, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = cutoff + 10),
            ReviewLogEntity(wordId = 1, sessionType = "REVIEW_VERIFY", rating = 1, elapsedDays = 0.0, scheduledDays = 0.0, reviewedAt = cutoff + 20),
            // word2: 3 次近期 AGAIN（一次为 LEARN）
            ReviewLogEntity(wordId = 2, sessionType = "LEARN", rating = 1, elapsedDays = 0.0, scheduledDays = 1.0, reviewedAt = cutoff + 5),
            ReviewLogEntity(wordId = 2, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = cutoff + 6),
            ReviewLogEntity(wordId = 2, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = cutoff + 7),
            // word3: 3 次 AGAIN 但全部早于 30 天 → 不统计
            ReviewLogEntity(wordId = 3, sessionType = "REVIEW", rating = 1, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = cutoff - 1),
            // 非 AGAIN 不计
            ReviewLogEntity(wordId = 3, sessionType = "REVIEW", rating = 3, elapsedDays = 1.0, scheduledDays = 1.0, reviewedAt = cutoff + 30),
        )
        db.reviewLogDao().insertAll(logs)
        val rows = db.reviewLogDao().getWrongCounts(cutoff)
        assertEquals(listOf(2L, 1L), rows.map { it.wordId })
        assertEquals(listOf(3, 2), rows.map { it.wrongCount })
        assertEquals(cutoff + 20, rows[1].lastWrongAt)
        assertEquals(rows, db.reviewLogDao().observeWrongCounts(cutoff).first())
    }

    @Test
    fun extensionDict_matchingPriorityAliasesOrderAndCascade() = runBlocking {
        val sourceA = db.dictDao().insertSource(DictSourceEntity(title = "词典A", sortOrder = 0, createdAt = 1L))
        val sourceB = db.dictDao().insertSource(DictSourceEntity(title = "词典B", sortOrder = 1, enabled = false, createdAt = 2L))
        val sourceC = db.dictDao().insertSource(DictSourceEntity(title = "词典C", sortOrder = 2, createdAt = 3L))
        db.dictDao().insertEntries(
            listOf(
                DictEntryEntity(sourceId = sourceA, headword = "good", headwordLc = "good", aliases = "well\nbest", definition = "A-good"),
                DictEntryEntity(sourceId = sourceA, headword = "well", headwordLc = "well", aliases = null, definition = "A-well"),
                DictEntryEntity(sourceId = sourceB, headword = "good", headwordLc = "good", aliases = "well", definition = "B-good"),
                DictEntryEntity(sourceId = sourceC, headword = "good", headwordLc = "good", aliases = null, definition = "C-good"),
            )
        )
        val enabled = db.dictDao().getEnabledSources()
        assertEquals(listOf("词典A", "词典C"), enabled.map { it.source.title })
        assertEquals(listOf(2, 1), enabled.map { it.entryCount })

        // headword 精确优先于别名
        assertEquals("A-well", db.dictDao().findMatchingEntry(sourceA, "well", "\nwell\n")?.definition)
        // 别名命中
        assertEquals("A-good", db.dictDao().findMatchingEntry(sourceA, "best", "\nbest\n")?.definition)
        // 无命中
        assertNull(db.dictDao().findMatchingEntry(sourceC, "best", "\nbest\n"))

        // 前缀建议只来自启用词典
        assertEquals(listOf("good", "well"), db.dictDao().suggestPrefix("g%", 10) + db.dictDao().suggestPrefix("w%", 10))
        assertTrue(db.dictDao().suggestPrefix("goo%", 10) == listOf("good"))

        // 关闭启用、排序、按标题查重
        db.dictDao().setEnabled(sourceB, true)
        assertEquals(3, db.dictDao().getEnabledSources().size)
        db.dictDao().setSortOrder(sourceC, -1)
        assertEquals(listOf("词典C", "词典A", "词典B"), db.dictDao().getEnabledSources().map { it.source.title })
        assertEquals(sourceA, db.dictDao().findByTitle("词典A")?.source?.id)

        // updateSource 不触发级联删除词条
        val row = db.dictDao().getSourceWithCount(sourceA)!!.source
        db.dictDao().updateSource(row.copy(copyright = "MIT"))
        assertEquals(2, db.dictDao().countEntries(sourceA))

        // 删除词典级联删除词条
        db.dictDao().deleteSource(sourceA)
        assertEquals(0, db.dictDao().countEntries(sourceA))
        assertEquals(2, db.dictDao().countAllEntries())
    }

    @Test
    fun notebookNoteHistoryFavoriteCache_basicCrud() = runBlocking {
        db.wordDao().insertWords(listOf(word(1, "alpha"), word(2, "beta")))
        // notebook
        db.notebookDao().insert(NotebookItemEntity(1, 100L))
        db.notebookDao().insert(NotebookItemEntity(1, 200L)) // IGNORE duplicate
        db.notebookDao().insert(NotebookItemEntity(2, 300L))
        assertEquals(2, db.notebookDao().count())
        assertEquals(listOf(2L, 1L), db.notebookDao().observeItems().first().map { it.wordId })
        assertEquals(1, db.notebookDao().delete(1))
        assertEquals(1, db.notebookDao().count())

        // notes
        val noteId = db.noteDao().insert(NoteEntity(wordId = 1, content = "c1", createdAt = 10, updatedAt = 10))
        db.noteDao().insert(NoteEntity(wordId = 1, content = "c2", createdAt = 20, updatedAt = 20))
        assertEquals(1, db.noteDao().updateContent(noteId, "c1-edited", 30))
        assertEquals("c1-edited", db.noteDao().observeNotes(1).first().last().content)
        assertEquals(2, db.noteDao().observeAllNotes().first().size)
        assertEquals(1, db.noteDao().delete(noteId))
        assertEquals(1, db.noteDao().count())

        // lookup history (composite PK query+looked_at)
        db.lookupHistoryDao().insert(LookupHistoryEntity("apple", 100L))
        db.lookupHistoryDao().deleteByQuery("apple")
        db.lookupHistoryDao().insert(LookupHistoryEntity("apple", 200L))
        assertEquals(listOf(200L), db.lookupHistoryDao().observeHistory(10).first().map { it.lookedAt })
        assertTrue(db.lookupHistoryDao().deleteByQuery("apple") == 1)

        // favorites
        assertTrue(db.lookupFavoriteDao().insert(LookupFavoriteEntity("apple", 1L)) > 0)
        // OnConflictStrategy.IGNORE 冲突时返回 -1（不是 0）
        assertEquals(-1L, db.lookupFavoriteDao().insert(LookupFavoriteEntity("apple", 2L)))
        assertEquals(1, db.lookupFavoriteDao().observeIsFavorite("apple").first())
        assertEquals(1, db.lookupFavoriteDao().delete("apple"))
        assertFalse(db.lookupFavoriteDao().countFavorite("apple") > 0)

        // online cache
        assertNull(db.onlineCacheDao().get("cancel"))
        db.onlineCacheDao().upsert(OnlineLookupCacheEntity("cancel", "{\"k\":1}", 500L))
        assertEquals("{\"k\":1}", db.onlineCacheDao().get("cancel")?.result)
        db.onlineCacheDao().clear()
        assertEquals(0, db.onlineCacheDao().count())
    }

    @Test
    fun wordFormsAndRoots_supportDetailQueries() = runBlocking {
        db.wordDao().insertWords(listOf(word(1, "abandon"), word(2, "abandoned"), word(3, "abandoning"), word(4, "abandonment")))
        db.wordDao().insertWordForms(
            listOf(
                WordFormEntity(1, 1, "p", "abandoned"),
                WordFormEntity(2, 1, "d", "abandoned"),
                WordFormEntity(3, 1, "i", "abandoning"),
                // 即使形式词不在 word 表，也能通过 form 反查主词
                WordFormEntity(4, 1, "s", "abandons"),
            )
        )
        db.wordDao().insertWordRoots(listOf(WordRootEntity(1, "test-root", "test meaning", "root", "Latin", "", "", "[\"abandon\"]")))
        db.wordDao().insertWordRootRels(listOf(WordRootRelEntity(1, 1), WordRootRelEntity(4, 1)))

        assertEquals(listOf(1L), db.wordDao().findWordsByForm("ABANDONED").map { it.id })
        assertEquals(listOf(1L), db.wordDao().findWordsByForm("abandons").map { it.id })
        assertEquals(listOf(1L), db.wordDao().findLemmasByForm("abandoned", 2).map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), db.wordDao().getForms(1).map { it.id })
        assertEquals(listOf(1L), db.wordDao().getRootsForWord(4).map { it.id })
        assertEquals(listOf(4L), db.wordDao().getRootRelations(listOf(1L), 1L).map { it.wordId })
        assertEquals(listOf(2L), db.wordDao().searchByPrefix("abandone%", 10).map { it.id })
        val sw = db.wordDao().getAllWordSpellings()
        assertEquals(4, sw.size)
    }
}
