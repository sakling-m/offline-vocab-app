package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.core.model.WordFilter
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.existsTag
import com.personal.offlinevocab.feature.wordlist.existsText
import com.personal.offlinevocab.feature.wordlist.seedFilterScenario
import com.personal.offlinevocab.feature.wordlist.waitForTag
import com.personal.offlinevocab.feature.wordlist.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A13 筛选模式 Robolectric + Compose 交互测试（真实 WordListRoute/FilterViewModel + A04 仓库 + 内存 Room）：
 * WordFilter 切换刷新数量与列表、单元范围切换、Notebook/WrongWords 复合条件、空态、只读不改学习状态、详情回调。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordListFilterScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private val openedWords = mutableListOf<Long>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedFilterScenario(g)
        openedWords.clear()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setFilterRoute(scope: WordListScope) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    WordListRoute(
                        mode = WordListMode.FILTER,
                        scope = scope,
                        wordRepository = g.words,
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        bookRepository = g.books,
                        settingsRepository = g.settings,
                        lookupRepository = g.lookup,
                        speechPlayer = TestSpeechPlayer(),
                        onBack = {},
                        onOpenWord = { openedWords += it },
                        onSelectMode = {},
                        clock = g.clock,
                    )
                }
            }
        }
    }

    private fun clickChip(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test
    fun filter_bookScope_switchesAllWordFilters_refreshesCountAndRows() {
        setFilterRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.FILTER_LIST) && composeRule.existsText("共 4 词")
        }
        composeRule.onNodeWithTag(WordListTags.filterChip(WordFilter.ALL)).assertIsSelected()
        assertTrue(composeRule.existsTag(WordListTags.filterRow(1L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(2L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(4L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
        composeRule.onNodeWithTag(WordListTags.FILTER_UNIT_INFO).assertTextEquals("未设置单元范围（整本书）")

        // MASTERED → abandoned(2) + banana(5)。
        clickChip(WordListTags.filterChip(WordFilter.MASTERED))
        composeRule.waitUntilIdle { composeRule.existsText("共 2 词") && !composeRule.existsTag(WordListTags.filterRow(1L)) }
        composeRule.onNodeWithTag(WordListTags.filterChip(WordFilter.MASTERED)).assertIsSelected()
        assertTrue(composeRule.existsTag(WordListTags.filterRow(2L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
        assertFalse(composeRule.existsTag(WordListTags.filterRow(4L)))

        // WRONG → 仅 banana(5)。
        clickChip(WordListTags.filterChip(WordFilter.WRONG))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") && !composeRule.existsTag(WordListTags.filterRow(2L)) }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))

        // RELEARNING → 仅 apply(4)。
        clickChip(WordListTags.filterChip(WordFilter.RELEARNING))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") && composeRule.existsTag(WordListTags.filterRow(4L)) }
        assertFalse(composeRule.existsTag(WordListTags.filterRow(5L)))

        // NEW → 空态（cet4 4 词均已有状态）。
        clickChip(WordListTags.filterChip(WordFilter.NEW))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("没有符合条件的单词").assertIsDisplayed()
        assertTrue(composeRule.existsText("「四级」当前范围 下没有满足「未学习」的单词，请切换筛选条件或范围。"))
        composeRule.onNodeWithTag(WordListTags.FILTER_COUNT).assertTextEquals("共 0 词")
        assertFalse(composeRule.existsTag(WordListTags.FILTER_LIST))

        // 空态下仍可切换筛选条件恢复列表（IN_STUDY → abandon(1) + apply(4)）。
        clickChip(WordListTags.filterChip(WordFilter.IN_STUDY))
        composeRule.waitUntilIdle { composeRule.existsText("共 2 词") && composeRule.existsTag(WordListTags.filterRow(1L)) }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(4L)))
        assertFalse(composeRule.existsTag(WordListTags.filterRow(2L)))

        // 点击行 → onOpenWord 详情回调。
        composeRule.onNodeWithTag(WordListTags.filterRow(1L)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L), openedWords) }
    }

    @Test
    fun filter_bookScope_unitRangeToggle_switchesRangeAndRefreshes() {
        runBlocking { g.books.setUnitRange(1L, UnitRange(3, 4)) } // positions 3,4 = apply(4), banana(5)
        setFilterRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.FILTER_LIST) &&
                composeRule.existsText("共 4 词") &&
                composeRule.existsTag(WordListTags.UNIT_RANGE_BOOK)
        }
        composeRule.onNodeWithTag(WordListTags.UNIT_RANGE_ALL).assertIsSelected()
        composeRule.onNodeWithTag(WordListTags.FILTER_UNIT_INFO)
            .assertTextEquals("范围：整本书（已设置单元范围 第 3–4 词）")

        // 切到单元范围 3–4 → 只剩 apply(4), banana(5)。
        clickChip(WordListTags.UNIT_RANGE_BOOK)
        composeRule.waitUntilIdle {
            composeRule.existsText("共 2 词") && !composeRule.existsTag(WordListTags.filterRow(1L))
        }
        composeRule.onNodeWithTag(WordListTags.UNIT_RANGE_BOOK).assertIsSelected()
        composeRule.onNodeWithTag(WordListTags.FILTER_UNIT_INFO).assertTextEquals("单元范围：第 3–4 词")
        assertTrue(composeRule.existsTag(WordListTags.filterRow(4L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
        assertFalse(composeRule.existsTag(WordListTags.filterRow(2L)))

        // 单元范围内筛选 MASTERED → 仅 banana(5)。
        clickChip(WordListTags.filterChip(WordFilter.MASTERED))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") && !composeRule.existsTag(WordListTags.filterRow(4L)) }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))

        // 切回整本（保留 MASTERED）→ abandoned(2) + banana(5)。
        clickChip(WordListTags.UNIT_RANGE_ALL)
        composeRule.waitUntilIdle {
            composeRule.existsText("共 2 词") && composeRule.existsTag(WordListTags.filterRow(2L))
        }
        composeRule.onNodeWithTag(WordListTags.UNIT_RANGE_ALL).assertIsSelected()
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
    }

    @Test
    fun filter_notebookAndWrongScopes_compositeFiltersAndEmptyState() {
        // Notebook scope：{apple(3), banana(5), dog(7)}。
        setFilterRoute(WordListScope.Notebook)
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.FILTER_LIST) &&
                composeRule.existsText("共 3 词") &&
                composeRule.existsTag(WordListTags.filterRow(3L))
        }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
        assertTrue(composeRule.existsTag(WordListTags.filterRow(7L)))
        assertFalse(composeRule.existsTag(WordListTags.UNIT_RANGE_BOOK))
        assertFalse(composeRule.existsTag(WordListTags.FILTER_UNIT_INFO))

        clickChip(WordListTags.filterChip(WordFilter.MASTERED))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") && !composeRule.existsTag(WordListTags.filterRow(3L)) }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))

        clickChip(WordListTags.filterChip(WordFilter.LEARNING))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithTag(WordListTags.FILTER_COUNT).assertTextEquals("共 0 词")
        assertTrue(composeRule.existsText("生词本", substring = true))
    }

    @Test
    fun filter_wrongScope_compositeFilter_andDetailCallback() {
        setFilterRoute(WordListScope.WrongWords)
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.FILTER_LIST) &&
                composeRule.existsText("共 2 词") &&
                composeRule.existsTag(WordListTags.filterRow(5L))
        }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(6L)))
        assertFalse(composeRule.existsTag(WordListTags.filterRow(3L)))

        // 错词 ∩ 生词本 → 仅 banana(5)。
        clickChip(WordListTags.filterChip(WordFilter.NOTEBOOK))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") && !composeRule.existsTag(WordListTags.filterRow(6L)) }
        assertTrue(composeRule.existsTag(WordListTags.filterRow(5L)))
        composeRule.onNodeWithTag(WordListTags.filterRow(5L)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(5L), openedWords) }

        // 错词 ∩ 在学中 → 空态。
        clickChip(WordListTags.filterChip(WordFilter.IN_STUDY))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("没有符合条件的单词").assertExists()
    }

    @Test
    fun filter_readOnly_doesNotModifyStudyStatesOrLogs_andShowsEnglishDefinitionWhenEnabled() {
        val statesBefore = runBlocking { g.db.studyDao().getAllStates() }
        val logsBefore = runBlocking { g.db.reviewLogDao().getAll() }
        val dailyBefore = runBlocking { g.db.dailyStatDao().getAll() }
        runBlocking { g.settings.setShowEnglishDefinition(true) }
        setFilterRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.FILTER_LIST) &&
                composeRule.existsText("to leave someone or something behind")
        }
        clickChip(WordListTags.filterChip(WordFilter.ALL))
        clickChip(WordListTags.filterChip(WordFilter.MASTERED))
        composeRule.waitUntilIdle { composeRule.existsText("共 2 词") }
        clickChip(WordListTags.filterChip(WordFilter.WRONG))
        composeRule.waitUntilIdle { composeRule.existsText("共 1 词") }

        assertEquals(statesBefore, runBlocking { g.db.studyDao().getAllStates() })
        assertEquals(logsBefore, runBlocking { g.db.reviewLogDao().getAll() })
        assertEquals(dailyBefore, runBlocking { g.db.dailyStatDao().getAll() })
    }
}
