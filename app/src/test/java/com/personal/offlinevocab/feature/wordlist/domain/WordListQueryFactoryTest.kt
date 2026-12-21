package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.ui.nav.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A13 纯 JVM：统一词表查询映射、四模式共享选择、路由参数代理、文案辅助。 */
class WordListQueryFactoryTest {

    private val sampleWord = Word(id = 1, spelling = "apple", translation = "n. 苹果")

    private fun item(
        id: Long = 1,
        inNotebook: Boolean = false,
        wrongCount: Int = 0,
        status: CardStatus? = null,
    ): WordListItem = WordListItem(
        word = sampleWord.copy(id = id),
        studyState = status?.let {
            StudyState(
                wordId = id, status = it, stability = 1.0, difficulty = 5.0,
                dueAt = 0L, lastReviewAt = 0L, reps = 0, lapses = 0,
            )
        },
        inNotebook = inNotebook,
        wrongCount = wrongCount,
    )

    @Test
    fun selectionFor_allModesShareSameSelectionAndQuery() {
        val scopes = listOf(
            WordListScope.All,
            WordListScope.Book(42L),
            WordListScope.Notebook,
            WordListScope.WrongWords,
        )
        for (scope in scopes) {
            val expected = WordListQueryFactory.selectionFor(scope)
            assertEquals(WordFilter.ALL, expected.filter)
            assertNull(expected.unitRange)
            val queries = WordListMode.entries.map { mode ->
                val selection = WordListQueryFactory.selectionFor(mode, scope)
                assertEquals(expected, selection)
                WordListQueryFactory.queryFor(selection)
            }
            assertEquals(1, queries.distinct().size)
        }
    }

    @Test
    fun queryFor_allAndBook_preserveFilterAndOnlyBookUsesUnitRange() {
        val range = UnitRange(3, 7)
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.REVIEW, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.All, WordFilter.REVIEW, range)),
        )
        assertEquals(
            WordListQuery(bookId = 9L, filter = WordFilter.MASTERED, unitRange = range),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Book(9L), WordFilter.MASTERED, range)),
        )
        assertEquals(
            WordListQuery(bookId = 9L, filter = WordFilter.ALL, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Book(9L), WordFilter.ALL, null)),
        )
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.All, WordFilter.WRONG)))
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.Book(1L), WordFilter.NOTEBOOK)))
    }

    @Test
    fun queryFor_notebookScope_mapsBaseFilterAndCompositeFilters() {
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.NOTEBOOK, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Notebook, WordFilter.ALL, UnitRange(1, 2))),
        )
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.NOTEBOOK, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Notebook, WordFilter.NOTEBOOK)),
        )
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.MASTERED, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Notebook, WordFilter.MASTERED)),
        )
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.WRONG, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.Notebook, WordFilter.WRONG)),
        )
        // 基础筛选（ALL / NOTEBOOK）无需二次谓词；其余条件需要 inNotebook 交集谓词。
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.Notebook, WordFilter.ALL)))
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.Notebook, WordFilter.NOTEBOOK)))
        val predicate = WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.Notebook, WordFilter.MASTERED))
        assertNotNull(predicate)
        assertTrue(predicate!!.invoke(item(inNotebook = true)))
        assertFalse(predicate.invoke(item(inNotebook = false)))
    }

    @Test
    fun queryFor_wrongWordsScope_mapsBaseFilterAndCompositeFilters() {
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.WRONG, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.WrongWords, WordFilter.ALL)),
        )
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.IN_STUDY, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.WrongWords, WordFilter.IN_STUDY)),
        )
        assertEquals(
            WordListQuery(bookId = null, filter = WordFilter.NOTEBOOK, unitRange = null),
            WordListQueryFactory.queryFor(WordListSelection(WordListScope.WrongWords, WordFilter.NOTEBOOK)),
        )
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.WrongWords, WordFilter.ALL)))
        assertNull(WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.WrongWords, WordFilter.WRONG)))
        val predicate = WordListQueryFactory.secondaryPredicate(WordListSelection(WordListScope.WrongWords, WordFilter.NOTEBOOK))
        assertNotNull(predicate)
        assertTrue(predicate!!.invoke(item(wrongCount = 2)))
        assertFalse(predicate.invoke(item(wrongCount = 0)))
    }

    @Test
    fun applySecondary_filtersOnlyWhenComposite() {
        val items = listOf(
            item(id = 1, inNotebook = true, wrongCount = 0),
            item(id = 2, inNotebook = false, wrongCount = 3),
            item(id = 3, inNotebook = true, wrongCount = 1),
        )
        assertEquals(
            items,
            WordListQueryFactory.applySecondary(items, WordListSelection(WordListScope.All, WordFilter.WRONG)),
        )
        assertEquals(
            listOf(1L, 3L),
            WordListQueryFactory.applySecondary(items, WordListSelection(WordListScope.Notebook, WordFilter.MASTERED)).map { it.word.id },
        )
        assertEquals(
            listOf(2L, 3L),
            WordListQueryFactory.applySecondary(items, WordListSelection(WordListScope.WrongWords, WordFilter.MASTERED)).map { it.word.id },
        )
    }

    @Test
    fun routeArgs_roundTripAllModesAndScopes_viaFrozenRoutes() {
        val scopes = listOf(
            WordListScope.All,
            WordListScope.Book(1L),
            WordListScope.Book(123456L),
            WordListScope.Notebook,
            WordListScope.WrongWords,
        )
        for (mode in WordListMode.entries) {
            for (scope in scopes) {
                val route = WordListRouteArgs.route(mode, scope)
                assertEquals(Routes.wordList(mode, scope), route)
                val parts = route.split("/")
                assertEquals("wordlist", parts[0])
                assertEquals(mode, WordListRouteArgs.parseMode(parts[1]))
                assertEquals(scope, WordListRouteArgs.parseScope(parts[2]))
            }
            assertEquals(Routes.wordListForBook(mode, 8L), WordListRouteArgs.routeForBook(mode, 8L))
            assertEquals(WordListScope.Book(8L), WordListRouteArgs.parseScope(WordListRouteArgs.routeForBook(mode, 8L).split("/")[2]))
        }
        assertEquals("wordlist/listen/book-5", WordListRouteArgs.route(WordListMode.LISTEN, WordListScope.Book(5L)))
    }

    @Test
    fun routeArgs_invalidValuesReturnNull() {
        assertNull(WordListRouteArgs.parseMode(null))
        assertNull(WordListRouteArgs.parseMode(""))
        assertNull(WordListRouteArgs.parseMode("unknown"))
        assertNull(WordListRouteArgs.parseScope(null))
        assertNull(WordListRouteArgs.parseScope(""))
        assertNull(WordListRouteArgs.parseScope("book-x"))
        assertNull(WordListRouteArgs.parseScope("book-"))
        assertNull(WordListRouteArgs.parseScope("everything"))
    }

    @Test
    fun labels_coverModesFiltersScopesAndEmptyMessages() {
        assertEquals(listOf("浏览", "听音", "筛选", "拼写"), WordListMode.entries.map { wordListModeLabel(it) })
        assertEquals(
            listOf("词表浏览", "听音模式", "筛选词表", "拼写练习"),
            WordListMode.entries.map { wordListModeTitle(it) },
        )
        assertEquals(9, WordFilter.entries.size)
        assertEquals("全部", wordFilterLabel(WordFilter.ALL))
        assertEquals("未学习", wordFilterLabel(WordFilter.NEW))
        assertEquals("学习中", wordFilterLabel(WordFilter.LEARNING))
        assertEquals("复习中", wordFilterLabel(WordFilter.REVIEW))
        assertEquals("重学中", wordFilterLabel(WordFilter.RELEARNING))
        assertEquals("已掌握", wordFilterLabel(WordFilter.MASTERED))
        assertEquals("在学中", wordFilterLabel(WordFilter.IN_STUDY))
        assertEquals("生词本", wordFilterLabel(WordFilter.NOTEBOOK))
        assertEquals("错词", wordFilterLabel(WordFilter.WRONG))

        assertEquals("全部单词", wordListScopeLabel(WordListScope.All))
        assertEquals("四级", wordListScopeLabel(WordListScope.Book(1L), "四级"))
        assertEquals("词书 #7", wordListScopeLabel(WordListScope.Book(7L), "  "))
        assertEquals("词书 #7", wordListScopeLabel(WordListScope.Book(7L), null))
        assertEquals("生词本", wordListScopeLabel(WordListScope.Notebook))
        assertEquals("错词", wordListScopeLabel(WordListScope.WrongWords))

        assertEquals("已加载 10 / 共 25 词", browseCountLabel(10, 25))
        assertEquals("共 0 词", filterCountLabel(-3))
        assertTrue(browseEmptyMessage(WordListScope.Notebook).contains("生词本"))
        assertTrue(browseEmptyMessage(WordListScope.WrongWords).contains("错词"))
        val message = filterEmptyMessage(WordListScope.Book(1L), WordFilter.MASTERED, UnitRange(2, 3))
        assertTrue(message.contains("第 2–3 词"))
        assertTrue(message.contains("已掌握"))
        assertTrue(filterEmptyMessage(WordListScope.All, WordFilter.NEW, null).contains("全部单词"))

        assertEquals("第 2 / 5 词", spellProgressLabel(1, 5))
        assertEquals("第 5 / 5 词", spellProgressLabel(99, 5))
        assertEquals("共 0 词", spellProgressLabel(0, 0))
        assertEquals("第 1 / 4 词", listenPositionLabel(1, 4, PlayOrder.SEQUENTIAL, 1))
        assertEquals("第 1 / 4 词 · 第 2 轮", listenPositionLabel(1, 4, PlayOrder.RANDOM, 2))
        assertEquals("播放中", listenPhaseLabel(com.personal.offlinevocab.feature.wordlist.domain.ListenPhase.PLAYING))
    }
}
