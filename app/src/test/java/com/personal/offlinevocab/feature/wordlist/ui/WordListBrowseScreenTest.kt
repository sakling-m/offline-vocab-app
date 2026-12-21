package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.lookup.ui.LookupEntryTags
import com.personal.offlinevocab.feature.lookup.ui.LookupTags
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.domain.ListenDelay
import com.personal.offlinevocab.feature.wordlist.existsTag
import com.personal.offlinevocab.feature.wordlist.existsText
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitForTag
import com.personal.offlinevocab.feature.wordlist.waitForText
import com.personal.offlinevocab.feature.wordlist.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A13 浏览模式 Robolectric + Compose 交互测试（真实 WordListRoute/BrowseViewModel + A04 仓库 + 内存 Room）：
 * 列表/顺序/数量、英文释义设置、A11c 点词浮层（按钮与 ClickableEnglishText）、A10 WordActions 标熟/恢复/生词本、
 * 详情回调、空态与错误重试、模式标签。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordListBrowseScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private lateinit var player: TestSpeechPlayer
    private var backCount = 0
    private val openedWords = mutableListOf<Long>()
    private val selectedModes = mutableListOf<WordListMode>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
        player = TestSpeechPlayer()
        backCount = 0
        openedWords.clear()
        selectedModes.clear()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setRoute(
        mode: WordListMode,
        scope: WordListScope,
        showState: MutableState<Boolean>? = null,
        randomSource: RandomSource = SeededRandomSource(7L),
        listenDelay: ListenDelay = ListenDelay.Default,
        repository: WordRepository = g.words,
    ) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    if (showState == null || showState.value) {
                        WordListRoute(
                            mode = mode,
                            scope = scope,
                            wordRepository = repository,
                            notebookRepository = g.notebook,
                            studyRepository = g.study,
                            bookRepository = g.books,
                            settingsRepository = g.settings,
                            lookupRepository = g.lookup,
                            speechPlayer = player,
                            onBack = { backCount++ },
                            onOpenWord = { openedWords += it },
                            onSelectMode = { selectedModes += it },
                            clock = g.clock,
                            randomSource = randomSource,
                            listenDelay = listenDelay,
                        )
                    }
                }
            }
        }
    }

    private fun rowTop(wordId: Long): Float =
        composeRule.onNodeWithTag(WordListTags.browseRow(wordId)).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun browse_displaysListOrderCountPhoneticTranslation_englishDefinitionFollowsSetting() {
        setRoute(WordListMode.BROWSE, WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.BROWSE_LIST) &&
                composeRule.existsText("已加载 4 / 共 4 词") &&
                composeRule.existsText("四级")
        }
        composeRule.onNodeWithText("词表浏览").assertExists()
        composeRule.onNodeWithTag(WordListTags.BROWSE_COUNT).assertTextEquals("已加载 4 / 共 4 词")

        // 顺序 = book_word.position（1: abandon, 2: abandoned, 3: apply, 4: banana）。
        assertTrue(rowTop(1L) < rowTop(2L))
        assertTrue(rowTop(2L) < rowTop(4L))
        assertTrue(rowTop(4L) < rowTop(5L))

        // 拼写 / 音标 / 释义。
        composeRule.waitForText("abandon")
        composeRule.waitForText("/əˈbændən/")
        assertTrue(composeRule.existsText("v. 放弃；抛弃", substring = true))
        assertTrue(composeRule.existsText("n. 香蕉"))
        composeRule.waitUntilIdle {
            composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS, useUnmergedTree = true)
                .fetchSemanticsNodes().size == 4
        }
        composeRule.onNodeWithTag(WordListTags.browseStatus(1L), useUnmergedTree = true).assertTextEquals("未学习")

        // 英文释义默认隐藏（showEnglishDefinition=false）。
        assertFalse(composeRule.existsText("to leave someone or something behind"))

        // 设置开启 → 即时显示；关闭 → 隐藏。
        runBlocking { g.settings.setShowEnglishDefinition(true) }
        composeRule.waitUntilIdle { composeRule.existsText("to leave someone or something behind") }
        runBlocking { g.settings.setShowEnglishDefinition(false) }
        composeRule.waitUntilIdle { !composeRule.existsText("to leave someone or something behind") }

        // 模式标签：当前浏览选中；点击听音回调 onSelectMode。
        composeRule.onNodeWithTag(WordListTags.modeTab(WordListMode.BROWSE)).assertIsSelected()
        composeRule.onNodeWithTag(WordListTags.modeTab(WordListMode.LISTEN)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(WordListMode.LISTEN), selectedModes) }
    }

    @Test
    fun browse_lookupButtonAndClickableEnglishText_reuseA11cOverlay() {
        setRoute(WordListMode.BROWSE, WordListScope.Book(1L))
        composeRule.waitUntilIdle { composeRule.existsTag(WordListTags.BROWSE_LIST) && composeRule.existsText("四级") }

        // 1) 「查词」按钮 → A11c LookupOverlayHost 查询该词（A11b LocalLookupService 写入历史）。
        composeRule.onNodeWithTag(WordListTags.browseLookupButton(1L), useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT) }
        composeRule.waitForTag(LookupEntryTags.OVERLAY_PANEL)
        composeRule.waitForTag(LookupTags.SCREEN)
        composeRule.waitUntilIdle {
            runBlocking { g.lookup.observeHistory(10).first() }.any { it.query == "abandon" }
        }
        // 查词不触发详情回调。
        composeRule.runOnIdle { assertTrue(openedWords.isEmpty()) }
        // 浮层内返回箭头关闭浮层（复用 A11c/A11b 返回逻辑）。
        composeRule.onNodeWithTag(LookupTags.BACK, useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT) }

        // 2) 点击拼写（ClickableEnglishText 点词入口）→ 以被点单词打开浮层。
        composeRule.onNode(
            hasTestTag(LookupEntryTags.CLICKABLE_TEXT) and hasText("banana"),
            useUnmergedTree = true,
        ).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT) }
        composeRule.waitUntilIdle {
            runBlocking { g.lookup.observeHistory(10).first() }.any { it.query == "banana" }
        }
        composeRule.runOnIdle { assertTrue(openedWords.isEmpty()) }
        composeRule.onNodeWithTag(LookupTags.BACK, useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT) }

        // 3) 开启英文释义后，释义文本同样可点词打开浮层（点击的英文单词被查询）。
        runBlocking { g.settings.setShowEnglishDefinition(true) }
        composeRule.waitUntilIdle { composeRule.existsText("to leave someone or something behind") }
        composeRule.onNode(
            hasTestTag(LookupEntryTags.CLICKABLE_TEXT) and hasText("to leave someone or something behind"),
            useUnmergedTree = true,
        ).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT) }
        composeRule.waitUntilIdle {
            runBlocking { g.lookup.observeHistory(20).first() }.size >= 3
        }
        composeRule.runOnIdle { assertTrue(openedWords.isEmpty()) }
    }

    @Test
    fun browse_markMasteredResumeAndNotebook_reuseWordActions_refreshUiAndDatabase() {
        setRoute(WordListMode.BROWSE, WordListScope.Book(1L))
        composeRule.waitUntilIdle { composeRule.existsTag(WordListTags.BROWSE_LIST) && composeRule.existsText("abandon") }

        // 标熟 → WordActions.markMastered → MASTERED / MANUAL；UI 立即刷新状态/圆点/按钮。
        composeRule.onNodeWithTag(WordListTags.browseMasteredButton(1L), useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("已标熟「abandon」，不再参与学习与复习") &&
                composeRule.existsTag(WordListTags.browseResumeButton(1L))
        }
        composeRule.onNodeWithTag(WordListTags.NOTICE).assertExists()
        composeRule.onNodeWithTag(WordListTags.browseStatus(1L), useUnmergedTree = true).assertTextEquals("已掌握")
        val mastered = runBlocking { g.study.getStudyState(1L) }
        assertEquals(CardStatus.MASTERED, mastered?.status)
        assertEquals(MasteredBy.MANUAL, mastered?.masteredBy)
        assertTrue(runBlocking { g.study.getDueWords(100) }.none { it.word.id == 1L })
        composeRule.onNodeWithTag(WordListTags.browseMasteredButton(1L), useUnmergedTree = true).assertDoesNotExist()

        // 恢复学习 → REVIEW / dueAt=now；按钮切回「标熟」。
        composeRule.onNodeWithTag(WordListTags.browseResumeButton(1L), useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsText("已恢复学习：「abandon」重新加入到期复习") &&
                composeRule.existsTag(WordListTags.browseMasteredButton(1L))
        }
        composeRule.onNodeWithTag(WordListTags.browseStatus(1L), useUnmergedTree = true).assertTextEquals("复习中")
        val resumed = runBlocking { g.study.getStudyState(1L) }
        assertEquals(CardStatus.REVIEW, resumed?.status)
        assertEquals(g.clock.now(), resumed?.dueAt)
        assertTrue(runBlocking { g.study.getDueWords(100) }.any { it.word.id == 1L })

        // 加入生词本 → 同步虚拟词书；再次点击移出。
        composeRule.onNodeWithTag(WordListTags.browseNotebookButton(1L), useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle { composeRule.existsText("已加入生词本「abandon」") }
        assertTrue(runBlocking { g.notebook.isInNotebook(1L) })
        assertEquals(1, runBlocking { g.books.getNotebookBook().total })
        composeRule.waitForText("移出生词本")
        composeRule.onNodeWithTag(WordListTags.browseNotebookButton(1L), useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag(WordListTags.browseNotebookButton(1L), useUnmergedTree = true).performClick()
        composeRule.waitUntilIdle { composeRule.existsText("已移出生词本「abandon」") }
        assertFalse(runBlocking { g.notebook.isInNotebook(1L) })
        assertEquals(0, runBlocking { g.books.getNotebookBook().total })

        // 整行点击 → onOpenWord 查看详情（不触发查词浮层）。
        composeRule.onNodeWithTag(WordListTags.browseRow(2L)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(2L), openedWords) }
        assertFalse(composeRule.existsTag(LookupEntryTags.OVERLAY_ROOT))
    }

    @Test
    fun browse_emptyAndErrorStates_areStableAndRetryable() {
        // 空词书 → 稳定空态 + 返回。
        setRoute(WordListMode.BROWSE, WordListScope.Book(3L))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("暂无单词").assertIsDisplayed()
        composeRule.onNodeWithText("该词书暂无单词。").assertExists()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertEquals(1, backCount) }
    }

    @Test
    fun browse_errorState_retryLoadsList() {
        val fail = AtomicBoolean(true)
        val flaky = object : WordRepository by g.words {
            override suspend fun countWordList(query: WordListQuery): Int {
                if (fail.get()) throw IllegalStateException("db down")
                return g.words.countWordList(query)
            }
        }
        setRoute(WordListMode.BROWSE, WordListScope.Book(1L), repository = flaky)
        composeRule.waitForTag(WordListTags.ERROR)
        composeRule.onNodeWithText("加载失败").assertExists()
        composeRule.onNodeWithText("db down").assertExists()

        fail.set(false)
        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.BROWSE_LIST) && composeRule.existsText("已加载 4 / 共 4 词")
        }
        assertFalse(composeRule.existsTag(WordListTags.ERROR))
    }

    @Test
    fun browse_wrongScopeWithoutLogs_showsEmptyMessage() {
        g.close()
        g = WordListGraph(context)
        seedWordListGraph(g)
        setRoute(WordListMode.BROWSE, WordListScope.WrongWords)
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("最近 30 天没有错词记录。").assertExists()
    }

    @Test
    fun browse_scrollToBottom_autoLoadsNextPage() {
        runBlocking {
            g.db.wordDao().insertWords(
                (1..55).map { index ->
                    val id = 1000L + index
                    WordEntity(
                        id = id,
                        spelling = "bulk${index.toString().padStart(3, '0')}",
                        sw = "bulk",
                        translation = "n. 批量$index",
                    )
                },
            )
            g.db.bookDao().insertBooks(
                listOf(BookEntity(4, "bulk", "批量词书", 55, false, "ecdict", null)),
            )
            g.db.bookDao().insertBookWords(
                (1..55).map { index -> BookWordEntity(4, 1000L + index, index) },
            )
        }
        setRoute(WordListMode.BROWSE, WordListScope.Book(4L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.BROWSE_LIST) &&
                composeRule.existsText("已加载 50 / 共 55 词") &&
                composeRule.existsText("批量词书")
        }
        // 滚动到底部（第 51 项为底部的「加载更多」）使其进入组合 → 自动加载第二页（getWordList offset=50）。
        composeRule.onNodeWithTag(WordListTags.BROWSE_LIST).performScrollToIndex(50)
        composeRule.waitUntilIdle { composeRule.existsText("已加载 55 / 共 55 词") }
        composeRule.waitUntilIdle { !composeRule.existsTag(WordListTags.LOAD_MORE) }
    }
}
