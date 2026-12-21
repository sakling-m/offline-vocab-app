package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.domain.WordListGateway
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.WordListSelection
import com.personal.offlinevocab.feature.wordlist.seedFilterScenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A13 词表数据网关集成测试（Robolectric + 内存 Room + A04 真实 WordRepositoryImpl）：
 * 验证四模式共享同一份词表数据、范围/单元范围/筛选语义与仓库 observeWordList 完全一致。
 */
@RunWith(RobolectricTestRunner::class)
class WordListGatewayTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private lateinit var gateway: WordListGateway

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedFilterScenario(g)
        gateway = WordListGateway(g.words, Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun selection(
        scope: WordListScope,
        filter: WordFilter = WordFilter.ALL,
        unitRange: UnitRange? = null,
    ) = WordListSelection(scope, filter, unitRange)

    private fun ids(selection: WordListSelection): List<Long> = runBlocking {
        gateway.all(selection).map { it.word.id }
    }

    private fun spellings(selection: WordListSelection): List<String> = runBlocking {
        gateway.all(selection).map { it.word.spelling }
    }

    @Test
    fun fourModesShareSameSelectionAndData_forSameScope() = runBlocking {
        // 同一 scope 下四个模式的初始 Selection 与查询完全相同。
        val scope = WordListScope.Book(1L)
        val selections = WordListMode.entries.map { WordListQueryFactory.selectionFor(it, scope) }
        assertEquals(1, selections.distinct().size)
        val baseline = gateway.all(selections.first()).map { it.word.id }
        assertEquals(listOf(1L, 2L, 4L, 5L), baseline)
        for (selection in selections) {
            assertEquals(baseline, gateway.all(selection).map { it.word.id })
        }
        // 与仓库 observeWordList 首次发射完全一致（共享同一查询语义）。
        val query = WordListQueryFactory.queryFor(selections.first())
        assertEquals(baseline, g.words.observeWordList(query).first().map { it.word.id })
    }

    @Test
    fun scopeSemantics_allBookNotebookWrongWords() = runBlocking {
        // Book(1)：按 book_word.position 升序。
        assertEquals(listOf(1L, 2L, 4L, 5L), ids(selection(WordListScope.Book(1L))))
        assertEquals(
            listOf("abandon", "abandoned", "apply", "banana"),
            spellings(selection(WordListScope.Book(1L))),
        )
        // All：按拼写字母序（bookId = null）。
        val allSpellings = spellings(selection(WordListScope.All))
        assertEquals(
            listOf("abandon", "abandoned", "apple", "apply", "banana", "cat", "dog", "egg", "fish"),
            allSpellings,
        )
        assertEquals(9, gateway.count(selection(WordListScope.All)))
        // Notebook：生词本集合 {apple, banana, dog}，字母序。
        assertEquals(listOf("apple", "banana", "dog"), spellings(selection(WordListScope.Notebook)))
        assertEquals(3, gateway.count(selection(WordListScope.Notebook)))
        // WrongWords：最近 30 天错词 {banana, cat}（40 天前的 fish 与 GOOD 日志排除）。
        assertEquals(listOf("banana", "cat"), spellings(selection(WordListScope.WrongWords)))
        assertEquals(2, gateway.count(selection(WordListScope.WrongWords)))

        // 分页 offset/limit 与仓库一致。
        assertEquals(listOf(2L, 4L), gateway.page(selection(WordListScope.Book(1L)), limit = 2, offset = 1).map { it.word.id })
        assertEquals(listOf("apple", "apply", "banana"), gateway.page(selection(WordListScope.All), limit = 3, offset = 2).map { it.word.spelling })
        assertEquals(emptyList<Long>(), gateway.page(selection(WordListScope.All), limit = 0, offset = 0).map { it.word.id })
        // 省略 page 的 word 字段 richness：WordListItem 带出状态/生词本/错词数/笔记数。
        val banana = gateway.all(selection(WordListScope.All)).first { it.word.id == 5L }
        assertEquals(true, banana.inNotebook)
        assertEquals(2, banana.wrongCount)
        assertEquals("MASTERED", banana.studyState?.status?.name)
        assertEquals(MasteredBy.GRADUATED, banana.studyState?.masteredBy)
    }

    @Test
    fun bookScope_allWordFilters_matchRepositorySemantics() = runBlocking {
        val book = WordListScope.Book(1L)
        val expected = mapOf(
            WordFilter.ALL to listOf(1L, 2L, 4L, 5L),
            WordFilter.NEW to emptyList(),
            WordFilter.LEARNING to listOf(1L),
            WordFilter.REVIEW to emptyList(),
            WordFilter.RELEARNING to listOf(4L),
            WordFilter.MASTERED to listOf(2L, 5L),
            WordFilter.IN_STUDY to listOf(1L, 4L),
            WordFilter.NOTEBOOK to listOf(5L),
            WordFilter.WRONG to listOf(5L),
        )
        for ((filter, expectedIds) in expected) {
            val sel = selection(book, filter)
            assertEquals("filter=$filter", expectedIds, ids(sel))
            assertEquals("count filter=$filter", expectedIds.size, gateway.count(sel))
            assertFalse("no secondary for book/$filter", gateway.needsSecondaryFilter(sel))
            assertEquals(
                expectedIds,
                g.words.observeWordList(WordListQueryFactory.queryFor(sel)).first().map { it.word.id },
            )
        }
    }

    @Test
    fun allScope_allWordFilters_matchRepositorySemantics() = runBlocking {
        val all = WordListScope.All
        assertEquals(listOf("cat", "dog", "egg", "fish"), spellings(selection(all, WordFilter.NEW)))
        assertEquals(listOf("abandon"), spellings(selection(all, WordFilter.LEARNING)))
        assertEquals(listOf("apple"), spellings(selection(all, WordFilter.REVIEW)))
        assertEquals(listOf("apply"), spellings(selection(all, WordFilter.RELEARNING)))
        assertEquals(listOf("abandoned", "banana"), spellings(selection(all, WordFilter.MASTERED)))
        assertEquals(listOf("abandon", "apple", "apply"), spellings(selection(all, WordFilter.IN_STUDY)))
        assertEquals(listOf("apple", "banana", "dog"), spellings(selection(all, WordFilter.NOTEBOOK)))
        assertEquals(listOf("banana", "cat"), spellings(selection(all, WordFilter.WRONG)))
    }

    @Test
    fun unitRange_onlyAffectsBookScope() = runBlocking {
        val range = UnitRange(3, 4) // cet4 positions 3,4 = apply(4), banana(5)
        val bookRange = selection(WordListScope.Book(1L), WordFilter.ALL, range)
        assertEquals(listOf(4L, 5L), ids(bookRange))
        assertEquals(2, gateway.count(bookRange))
        assertEquals(listOf(5L), ids(selection(WordListScope.Book(1L), WordFilter.MASTERED, range)))
        assertEquals(listOf(4L), ids(selection(WordListScope.Book(1L), WordFilter.RELEARNING, range)))
        assertEquals(emptyList<Long>(), ids(selection(WordListScope.Book(1L), WordFilter.NEW, range)))
        assertEquals(listOf(5L), ids(selection(WordListScope.Book(1L), WordFilter.WRONG, range)))
        assertEquals(listOf(5L), ids(selection(WordListScope.Book(1L), WordFilter.NOTEBOOK, range)))
        assertEquals(listOf(4L), ids(selection(WordListScope.Book(1L), WordFilter.IN_STUDY, range)))

        // 非词书范围忽略 unitRange。
        assertEquals(
            spellings(selection(WordListScope.All)),
            spellings(selection(WordListScope.All, WordFilter.ALL, range)),
        )
        assertEquals(
            spellings(selection(WordListScope.Notebook)),
            spellings(selection(WordListScope.Notebook, WordFilter.ALL, range)),
        )
    }

    @Test
    fun notebookScope_compositeFiltersIntersectWithNotebook() = runBlocking {
        val notebook = WordListScope.Notebook
        assertEquals(listOf("apple", "banana", "dog"), spellings(selection(notebook, WordFilter.ALL)))
        assertEquals(listOf("apple", "banana", "dog"), spellings(selection(notebook, WordFilter.NOTEBOOK)))
        assertEquals(listOf("dog"), spellings(selection(notebook, WordFilter.NEW)))
        assertEquals(listOf("banana"), spellings(selection(notebook, WordFilter.MASTERED)))
        assertEquals(listOf("banana"), spellings(selection(notebook, WordFilter.WRONG)))
        assertEquals(listOf("apple"), spellings(selection(notebook, WordFilter.IN_STUDY)))
        assertEquals(emptyList<String>(), spellings(selection(notebook, WordFilter.LEARNING)))
        assertTrue(gateway.needsSecondaryFilter(selection(notebook, WordFilter.MASTERED)))
        assertFalse(gateway.needsSecondaryFilter(selection(notebook, WordFilter.NOTEBOOK)))
        assertFalse(gateway.needsSecondaryFilter(selection(notebook, WordFilter.ALL)))
        // 复合条件分页/计数。
        val sel = selection(notebook, WordFilter.MASTERED)
        assertEquals(1, gateway.count(sel))
        assertEquals(listOf(5L), gateway.page(sel, limit = 1, offset = 0).map { it.word.id })
        assertEquals(emptyList<Long>(), gateway.page(sel, limit = 1, offset = 1).map { it.word.id })
        assertEquals(
            ids(sel),
            g.words.observeWordList(WordListQueryFactory.queryFor(sel)).first()
                .filter { it.inNotebook }
                .map { it.word.id },
        )
    }

    @Test
    fun wrongWordsScope_compositeFiltersIntersectWithWrongSet() = runBlocking {
        val wrong = WordListScope.WrongWords
        assertEquals(listOf("banana", "cat"), spellings(selection(wrong, WordFilter.ALL)))
        assertEquals(listOf("banana", "cat"), spellings(selection(wrong, WordFilter.WRONG)))
        assertEquals(listOf("banana"), spellings(selection(wrong, WordFilter.NOTEBOOK)))
        assertEquals(listOf("banana"), spellings(selection(wrong, WordFilter.MASTERED)))
        assertEquals(listOf("cat"), spellings(selection(wrong, WordFilter.NEW)))
        assertEquals(emptyList<String>(), spellings(selection(wrong, WordFilter.IN_STUDY)))
        assertTrue(gateway.needsSecondaryFilter(selection(wrong, WordFilter.NOTEBOOK)))
        assertFalse(gateway.needsSecondaryFilter(selection(wrong, WordFilter.WRONG)))
        val sel = selection(wrong, WordFilter.NOTEBOOK)
        assertEquals(1, gateway.count(sel))
        assertEquals(listOf(5L), gateway.page(sel, limit = 10, offset = 0).map { it.word.id })
        assertEquals(
            ids(sel),
            g.words.observeWordList(WordListQueryFactory.queryFor(sel)).first()
                .filter { it.wrongCount > 0 }
                .map { it.word.id },
        )
    }
}
