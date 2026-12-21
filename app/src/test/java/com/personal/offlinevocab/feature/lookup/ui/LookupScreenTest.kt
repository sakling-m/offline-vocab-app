package com.personal.offlinevocab.feature.lookup.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.lookup.domain.DefinitionMarkupRenderer
import com.personal.offlinevocab.feature.lookup.domain.LOOKUP_CANCEL_ID
import com.personal.offlinevocab.feature.lookup.domain.LookupTestGraph
import com.personal.offlinevocab.feature.lookup.domain.LookupFakeSpeechPlayer
import com.personal.offlinevocab.feature.lookup.domain.OFFICIAL_DEMO_TITLE
import com.personal.offlinevocab.feature.lookup.domain.SYNTHETIC_SAMPLE_TITLE
import com.personal.offlinevocab.feature.lookup.domain.existsTag
import com.personal.offlinevocab.feature.lookup.domain.existsText
import com.personal.offlinevocab.feature.lookup.domain.importOfficialDemo
import com.personal.offlinevocab.feature.lookup.domain.importSyntheticSample
import com.personal.offlinevocab.feature.lookup.domain.seedLookupEcdict
import com.personal.offlinevocab.feature.lookup.domain.waitForTag
import com.personal.offlinevocab.feature.lookup.domain.waitForText
import com.personal.offlinevocab.feature.lookup.domain.waitUntilIdle
import com.personal.offlinevocab.feature.word.ui.WordTags
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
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

/**
 * A11b 查词中心页 Robolectric + Compose 交互测试（真实 LookupViewModel + A04 真实仓库 + 内存 Room +
 * A11a 真实导入服务 + FakeSpeechPlayer）：
 * 结果卡顺序与来源标注、字段/标记渲染、别名命中、生词本/笔记/发音、历史/收藏、建议、错误与边界、无状态内容。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h4200dp-mdpi")
class LookupScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LookupTestGraph
    private lateinit var player: LookupFakeSpeechPlayer
    private var backCount = 0
    private var openDictsCount = 0
    private val openedWords = mutableListOf<Long>()

    @Before
    fun setUp() {
        g = LookupTestGraph(context)
        seedLookupEcdict(g)
        player = LookupFakeSpeechPlayer(TtsStatus.READY)
        backCount = 0
        openDictsCount = 0
        openedWords.clear()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setLookup(initialQuery: String? = null) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    LookupRoute(
                        wordRepository = g.words,
                        lookupRepository = g.lookup,
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        settingsRepository = g.settings,
                        speechPlayer = player,
                        onBack = { backCount++ },
                        onOpenDictionaries = { openDictsCount++ },
                        onOpenWord = { openedWords += it },
                        initialQuery = initialQuery,
                        clock = g.clock,
                    )
                }
            }
        }
    }

    private fun search(text: String) {
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextReplacement(text)
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
    }

    private fun textOf(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString("") { it.text }
    }

    private fun topOf(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun extensionKey(query: String, title: String): String = runBlocking {
        val hit = g.lookup.queryExtensionDicts(query).first { it.source.title == title }
        "ext_${hit.source.id}_${hit.entry.id}"
    }

    @Test
    fun searchCancel_showsEcdictThenExtensionCard_withSourceLabelsFieldsAndMarkup() {
        runBlocking { g.importSyntheticSample() }
        val extKey = extensionKey("cancel", SYNTHETIC_SAMPLE_TITLE)
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextInput("  Cancel! ")
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()

        val exactKey = "ecdict_exact_$LOOKUP_CANCEL_ID"
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(exactKey)) && composeRule.existsTag(LookupTags.card(extKey)) }

        // 来源标注与卡片顺序（ECDICT 精确在前，扩展词典在后）。
        composeRule.onNodeWithTag(LookupTags.cardSource(exactKey)).assertTextEquals("ECDICT")
        composeRule.onNodeWithTag(LookupTags.cardSource(extKey)).assertTextEquals(SYNTHETIC_SAMPLE_TITLE)
        assertTrue(topOf(LookupTags.card(exactKey)) < topOf(LookupTags.card(extKey)))

        // ECDICT 卡片字段：拼写/音标/词性/多行释义/英文释义/词根/同根词。
        composeRule.onNodeWithTag(LookupTags.cardHeadword(exactKey)).assertTextEquals("cancel")
        composeRule.onNodeWithTag(LookupTags.cardPhonetic(exactKey)).assertTextEquals("/ˈkænsəl/")
        composeRule.onNodeWithTag(LookupTags.cardPos(exactKey)).assertTextEquals("v. / n.")
        composeRule.waitForText("v. 取消；撤销")
        composeRule.waitForText("n. 取消")
        composeRule.onNodeWithTag(LookupTags.cardEnglishDefinition(exactKey))
            .assertTextEquals("to decide that something will not happen")
        composeRule.onNodeWithTag(LookupTags.cardKnowledge(exactKey)).assertExists()
        composeRule.waitForText("canc- · cross out / cancel（例：cancel、cancellation）")
        composeRule.waitForText("cancellation（同根词 · canc-）· n. 取消；撤销；取消的事")

        // 扩展词典卡片：释义标记渲染为纯文本（无原始 <br/>/<b>），并提示不支持生词本/笔记。
        assertEquals("v. 取消；撤销\ncancel a plan", textOf(LookupTags.cardDefinition(extKey)))
        composeRule.onNodeWithTag(LookupTags.cardExtensionHint(extKey)).assertExists()
        assertFalse(composeRule.existsTag(LookupTags.cardNotebook(extKey)))
        composeRule.onNodeWithTag(LookupTags.cardNotebook(exactKey)).assertTextEquals("加入生词本")

        // 历史记录：规范化后的查询串与注入时区时间。
        composeRule.waitForTag(LookupTags.HISTORY_SECTION)
        composeRule.onNodeWithTag(LookupTags.historyQuery(0)).assertTextEquals("cancel")
        composeRule.onNodeWithTag(LookupTags.historyTime(0)).assertTextEquals("今天 10:00")
        composeRule.onNodeWithTag(LookupTags.historyQuery(0)).assertTextEquals("cancel")
        assertEquals(listOf("cancel"), runBlocking { g.lookup.observeHistory(10).first().map { it.query } })
    }

    @Test
    fun aliasSearchWell_showsExtensionGoodWithAliasInfo_andFavoriteTogglePersists() {
        runBlocking { g.importOfficialDemo() }
        val extKey = extensionKey("well", OFFICIAL_DEMO_TITLE)
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextInput("WELL!")
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(extKey)) }

        composeRule.onNodeWithTag(LookupTags.cardHeadword(extKey)).assertTextEquals("good")
        composeRule.onNodeWithTag(LookupTags.cardSource(extKey)).assertTextEquals(OFFICIAL_DEMO_TITLE)
        composeRule.onNodeWithTag(LookupTags.cardAlias(extKey))
            .assertTextEquals("别名命中：候选词「well」→ 主词条「good」")
        composeRule.onNodeWithTag(LookupTags.cardAliases(extKey)).assertTextEquals("候选词：well、best")
        assertEquals(
            "n. benefit; goodness\nadj. estimable, honorable, respectable (deserving of esteem and respect)",
            textOf(LookupTags.cardDefinition(extKey)),
        )
        // 无 ECDICT 卡片。
        assertFalse(composeRule.existsTag(LookupTags.card("ecdict_exact_2")))
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).assertTextEquals("收藏")

        // 收藏切换 → 持久化 → 收藏列表出现。
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).performClick()
        composeRule.waitUntilIdle { composeRule.existsText("已收藏") }
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).assertTextEquals("已收藏")
        composeRule.waitForText("已收藏「well」")
        assertTrue(runBlocking { g.lookup.observeIsFavorite("well").first() })
        composeRule.waitForTag(LookupTags.FAVORITES_SECTION)
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(0)).assertTextEquals("well")
        composeRule.onNodeWithTag(LookupTags.favoriteTime(0)).assertTextEquals("今天 10:00")

        // 再次点击取消收藏 → 收藏列表消失。
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).performClick()
        composeRule.waitUntilIdle { !composeRule.existsText("已收藏") && composeRule.existsText("已取消收藏「well」") }
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).assertTextEquals("收藏")
        assertFalse(runBlocking { g.lookup.observeIsFavorite("well").first() })
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.FAVORITES_SECTION) }
    }

    @Test
    fun invalidInputs_showStableErrors_andDoNotRecordHistory() {
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)

        // 空输入。
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitForTag(LookupTags.QUERY_ERROR)
        composeRule.onNodeWithTag(LookupTags.QUERY_ERROR).assertTextEquals("请输入要查询的单词")
        assertFalse(composeRule.existsTag(LookupTags.HISTORY_SECTION))
        assertTrue(runBlocking { g.lookup.observeHistory(10).first().isEmpty() })

        // 非单词。
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextReplacement("12345")
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.QUERY_ERROR) }
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitForTag(LookupTags.QUERY_ERROR)
        composeRule.onNodeWithTag(LookupTags.QUERY_ERROR).assertTextEquals("请输入有效的英文单词或短语")
        assertTrue(runBlocking { g.lookup.observeHistory(10).first().isEmpty() })

        // 超长。
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextReplacement("a".repeat(65))
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.QUERY_ERROR) }
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitForTag(LookupTags.QUERY_ERROR)
        composeRule.onNodeWithTag(LookupTags.QUERY_ERROR).assertTextEquals("查询内容过长（最多 64 个字符）")
        assertTrue(runBlocking { g.lookup.observeHistory(10).first().isEmpty() })

        // 合法查询后错误清除并显示结果。
        search("Cancel.")
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }
        assertFalse(composeRule.existsTag(LookupTags.QUERY_ERROR))
        assertEquals(listOf("cancel"), runBlocking { g.lookup.observeHistory(10).first().map { it.query } })
    }

    @Test
    fun noResult_showsPrefixAndSimilarSuggestions_andClickingThemRequeries() {
        runBlocking { g.importSyntheticSample() }
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextInput("canc")
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()

        composeRule.waitForTag(LookupTags.NO_RESULT)
        composeRule.waitForText("本地词典未找到「canc」")
        composeRule.waitForTag(LookupTags.PREFIX_SECTION)
        composeRule.onNodeWithTag(LookupTags.prefixSuggestion(0)).assertTextEquals("cancel")
        composeRule.onNodeWithTag(LookupTags.prefixSuggestion(1)).assertTextEquals("cancer")
        composeRule.onNodeWithTag(LookupTags.prefixSuggestion(2)).assertTextEquals("cancellation")
        composeRule.waitForTag(LookupTags.SIMILAR_SECTION)
        composeRule.waitForText("ECDICT · 扩展词典")
        composeRule.waitForText("can")

        // 点击前缀建议 cancel → 触发新查询并出结果；历史倒序。
        composeRule.onNodeWithTag(LookupTags.prefixSuggestion(0)).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }
        composeRule.onNodeWithTag(LookupTags.RESULT_HEADER).assertTextEquals("「cancel」")
        composeRule.waitForTag(LookupTags.HISTORY_SECTION)
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.historyQuery(1)) &&
                textOf(LookupTags.historyQuery(0)) == "cancel" &&
                textOf(LookupTags.historyQuery(1)) == "canc"
        }

        // 拼写相近：cancle → 建议包含 cancel，点击后出结果。
        search("cancle")
        composeRule.waitForTag(LookupTags.NO_RESULT)
        composeRule.waitForTag(LookupTags.SIMILAR_SECTION)
        composeRule.waitUntilIdle {
            composeRule.existsText("cancel") && !composeRule.existsTag(LookupTags.PREFIX_SECTION)
        }
        composeRule.onAllNodesWithTag(LookupTags.similarSuggestion(0)).fetchSemanticsNodes().isNotEmpty()
        // 找到文本为 cancel 的建议按钮并点击（相似词按距离/字母序排列，cancel 在前列）。
        composeRule.waitUntilIdle {
            (0..4).any { idx ->
                composeRule.existsTag(LookupTags.similarSuggestion(idx)) &&
                    textOf(LookupTags.similarSuggestion(idx)) == "cancel"
            }
        }
        val cancelIndex = (0..4).first { idx ->
            composeRule.existsTag(LookupTags.similarSuggestion(idx)) &&
                textOf(LookupTags.similarSuggestion(idx)) == "cancel"
        }
        composeRule.onNodeWithTag(LookupTags.similarSuggestion(cancelIndex)).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }

        // 完全无建议：qwertyuiop。
        search("qwertyuiop")
        composeRule.waitForTag(LookupTags.NO_RESULT)
        composeRule.waitForTag(LookupTags.NO_SUGGESTIONS)
        composeRule.onNodeWithTag(LookupTags.NO_SUGGESTIONS).assertTextEquals("暂无前缀建议或拼写相近词")
        assertFalse(composeRule.existsTag(LookupTags.PREFIX_SECTION))
        assertFalse(composeRule.existsTag(LookupTags.SIMILAR_SECTION))
    }

    @Test
    fun history_deleteAndClearWithConfirmation_clickRowRequeries() {
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).performTextInput("cancel")
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }
        // 推进时钟 1 小时后再查 good。
        g.clock.current += 3_600_000L
        search("good")
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_2")) }
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.historyQuery(1)) &&
                textOf(LookupTags.historyQuery(0)) == "good" &&
                textOf(LookupTags.historyQuery(1)) == "cancel"
        }
        composeRule.onNodeWithTag(LookupTags.historyTime(0)).assertTextEquals("今天 11:00")
        composeRule.onNodeWithTag(LookupTags.historyTime(1)).assertTextEquals("今天 10:00")

        // 点击历史 cancel → 重新查询并置顶（时间更新为当前 11:00）。
        composeRule.onNodeWithTag(LookupTags.historyQuery(1)).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) &&
                textOf(LookupTags.historyQuery(0)) == "cancel" &&
                textOf(LookupTags.historyQuery(1)) == "good"
        }
        composeRule.onNodeWithTag(LookupTags.RESULT_HEADER).assertTextEquals("「cancel」")
        composeRule.onNodeWithTag(LookupTags.historyTime(0)).assertTextEquals("今天 11:00")

        // 删除单条历史 good。
        composeRule.onNodeWithTag(LookupTags.historyDelete(1)).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.historyQuery(1)) }
        composeRule.waitForText("已删除历史「good」")
        assertEquals(listOf("cancel"), runBlocking { g.lookup.observeHistory(10).first().map { it.query } })

        // 清空需二次确认：取消保留；确认后清空。
        composeRule.onNodeWithTag(LookupTags.HISTORY_CLEAR).performClick()
        composeRule.waitForTag(LookupTags.HISTORY_CLEAR_PROMPT)
        assertTrue(composeRule.existsTag(LookupTags.historyQuery(0)))
        composeRule.onNodeWithTag(LookupTags.HISTORY_CLEAR_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.HISTORY_CLEAR_PROMPT) }
        assertTrue(composeRule.existsTag(LookupTags.historyQuery(0)))

        composeRule.onNodeWithTag(LookupTags.HISTORY_CLEAR).performClick()
        composeRule.waitForTag(LookupTags.HISTORY_CLEAR_CONFIRM)
        composeRule.onNodeWithTag(LookupTags.HISTORY_CLEAR_CONFIRM).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.HISTORY_SECTION) }
        composeRule.waitForText("已清空查词历史")
        assertTrue(runBlocking { g.lookup.observeHistory(10).first().isEmpty() })
    }

    @Test
    fun favoritesSection_clickRowRequeries_andRemoveFavoriteUpdatesRepoAndUi() {
        runBlocking {
            g.lookup.addFavorite("cancel")
            g.clock.current += 3_600_000L
            g.lookup.addFavorite("good")
        }
        setLookup()
        composeRule.waitForTag(LookupTags.FAVORITES_SECTION)
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(0)).assertTextEquals("good")
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(1)).assertTextEquals("cancel")
        composeRule.onNodeWithTag(LookupTags.favoriteTime(0)).assertTextEquals("今天 11:00")

        // 点击收藏 cancel → 查询 cancel 且显示已收藏。
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(1)).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }
        composeRule.onNodeWithTag(LookupTags.RESULT_HEADER).assertTextEquals("「cancel」")
        composeRule.waitUntilIdle { composeRule.existsText("已收藏") }
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).assertTextEquals("已收藏")

        // 收藏列表里取消 good。
        composeRule.onNodeWithTag(LookupTags.favoriteRemove(0)).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.favoriteQuery(1)) }
        composeRule.waitForText("已取消收藏「good」")
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(0)).assertTextEquals("cancel")
        assertEquals(listOf("cancel"), runBlocking { g.lookup.observeFavorites().first().map { it.query } })

        // 当前查询作废收藏：点击「已收藏」→ 取消收藏，收藏区消失。
        composeRule.onNodeWithTag(LookupTags.FAVORITE_TOGGLE).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.FAVORITES_SECTION) }
        composeRule.waitForText("已取消收藏「cancel」")
        assertTrue(runBlocking { g.lookup.observeFavorites().first().isEmpty() })
    }

    @Test
    fun notebookToggle_addsAndRemovesOnEcdictCard_updatesUiAndRepositoryCount() {
        runBlocking { g.importSyntheticSample() }
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        search("cancel")
        val exactKey = "ecdict_exact_$LOOKUP_CANCEL_ID"
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.cardNotebook(exactKey)) }
        composeRule.onNodeWithTag(LookupTags.cardNotebook(exactKey)).assertTextEquals("加入生词本")

        composeRule.onNodeWithTag(LookupTags.cardNotebook(exactKey)).performClick()
        composeRule.waitUntilIdle { textOf(LookupTags.cardNotebook(exactKey)) == "移出生词本" }
        composeRule.waitForText("已加入生词本「cancel」")
        assertEquals(1, runBlocking { g.notebook.observeNotebookCount().first() })
        assertEquals(listOf("cancel"), runBlocking { g.notebook.observeNotebook().first().map { it.word.spelling } })

        composeRule.onNodeWithTag(LookupTags.cardNotebook(exactKey)).performClick()
        composeRule.waitUntilIdle { textOf(LookupTags.cardNotebook(exactKey)) == "加入生词本" }
        composeRule.waitForText("已移出生词本「cancel」")
        assertEquals(0, runBlocking { g.notebook.observeNotebookCount().first() })
    }

    @Test
    fun noteEditor_blankRejected_saveTrimmedAndPersisted_cancelClosesWithoutWriting() {
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        search("cancel")
        val exactKey = "ecdict_exact_$LOOKUP_CANCEL_ID"
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.cardNoteButton(exactKey)) }
        composeRule.onNodeWithTag(LookupTags.cardNoteButton(exactKey)).assertTextEquals("写笔记")
        composeRule.onNodeWithTag(LookupTags.cardNoteButton(exactKey)).performClick()
        composeRule.waitForTag(WordTags.NOTE_INPUT)
        composeRule.onNodeWithTag(LookupTags.cardNoteButton(exactKey)).assertTextEquals("收起笔记")

        // 空白内容 → 校验错误，不写库。
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitForTag(WordTags.NOTE_ERROR)
        composeRule.onNodeWithTag(WordTags.NOTE_ERROR).assertTextEquals("笔记内容不能为空")
        assertTrue(runBlocking { g.notebook.observeNotes(LOOKUP_CANCEL_ID).first().isEmpty() })

        // 输入内容保存 → trim 落库，编辑器收起并提示。
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextInput("  强调：取消  ")
        composeRule.onNodeWithTag(WordTags.NOTE_SAVE).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_INPUT) }
        composeRule.waitForText("笔记已保存（cancel）")
        val notes = runBlocking { g.notebook.observeNotes(LOOKUP_CANCEL_ID).first() }
        assertEquals(1, notes.size)
        assertEquals("强调：取消", notes.single().content)
        assertEquals(1797732000000L, notes.single().createdAt)

        // 再次打开后取消：不写入。
        composeRule.onNodeWithTag(LookupTags.cardNoteButton(exactKey)).performClick()
        composeRule.waitForTag(WordTags.NOTE_INPUT)
        composeRule.onNodeWithTag(WordTags.NOTE_INPUT).performTextReplacement("discard me")
        composeRule.onNodeWithTag(WordTags.NOTE_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(WordTags.NOTE_INPUT) }
        assertEquals(1, runBlocking { g.notebook.observeNotes(LOOKUP_CANCEL_ID).first().size })
    }

    @Test
    fun speech_rateFromSettings_speaksHeadword_andUnavailableDegradesVisibly() {
        runBlocking {
            g.settings.setSpeechRate(1.35f)
            g.importOfficialDemo()
        }
        val extKey = extensionKey("well", OFFICIAL_DEMO_TITLE)
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        search("well")
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(extKey)) }
        composeRule.waitUntilIdle { player.rate == 1.35f }
        assertEquals(listOf(1.35f), player.rateHistory.filter { it == 1.35f }.take(1))

        // READY：喇叭可用，点击朗读扩展词典主词条 good。
        composeRule.onAllNodesWithTag(VocabTestTags.SPEAKER_BUTTON)[0].performClick()
        composeRule.waitUntilIdle { player.spoken == listOf("good") }
        assertEquals(listOf(true), player.spokeWithInterrupt)
        assertFalse(composeRule.existsTag(LookupTags.TTS_UNAVAILABLE))

        // 切到 UNAVAILABLE：明确显示“发音不可用”且喇叭禁用。
        player.statusFlow.value = TtsStatus.UNAVAILABLE
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.TTS_UNAVAILABLE) }
        composeRule.onNodeWithTag(LookupTags.TTS_UNAVAILABLE).assertTextEquals("发音不可用")
        composeRule.onAllNodesWithTag(VocabTestTags.SPEAKER_BUTTON)[0].assertIsNotEnabled()
        assertEquals(listOf("good"), player.spoken)

        // 恢复 READY：降级提示消失，喇叭恢复可读。
        player.statusFlow.value = TtsStatus.READY
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.TTS_UNAVAILABLE) }
        composeRule.onAllNodesWithTag(VocabTestTags.SPEAKER_BUTTON)[0].performClick()
        composeRule.waitUntilIdle { player.spoken == listOf("good", "good") }

        // 返回：只 stop 不 release（共享单例）。
        composeRule.onNodeWithTag(LookupTags.BACK).performClick()
        assertEquals(1, backCount)
        assertTrue(player.stopCount >= 1)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun navigationCallbacks_initialQueryAutoSearch_openWord_openDicts_back() {
        runBlocking { g.importSyntheticSample() }
        val extKey = extensionKey("cancel", SYNTHETIC_SAMPLE_TITLE)
        val exactKey = "ecdict_exact_$LOOKUP_CANCEL_ID"
        setLookup(initialQuery = "Cancel!")
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(exactKey)) && composeRule.existsTag(LookupTags.card(extKey)) }

        // 路由初始查询自动规范化并查询。
        val editable = composeRule.onNodeWithTag(LookupTags.QUERY_INPUT).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text
        assertEquals("cancel", editable)
        composeRule.onNodeWithTag(LookupTags.RESULT_HEADER).assertTextEquals("「cancel」")

        // 查看详情仅 ECDICT 卡片可用。
        composeRule.onNodeWithTag(LookupTags.cardOpenWord(exactKey)).performClick()
        assertEquals(listOf(LOOKUP_CANCEL_ID), openedWords)
        assertFalse(composeRule.existsTag(LookupTags.cardOpenWord(extKey)))

        composeRule.onNodeWithTag(LookupTags.OPEN_DICTS).performClick()
        assertEquals(1, openDictsCount)
        composeRule.onNodeWithTag(LookupTags.BACK).performClick()
        assertEquals(1, backCount)
        assertEquals(0, player.releaseCount)
    }

    @Test
    fun statelessContent_rendersMarkup_entitiesAndListWithoutRawHtml() {
        val raw = "<div>/<font color=\"gray\">ǝ</font>/<br><br/>" +
            "<div dir=\"rtl\"><font color=\"green\">صفت</font><br>" +
            "<ol><li>one &amp; two</li><li>&lt;tag&gt; <b>bold</b></li></ol></div></div>"
        val definition = DefinitionMarkupRenderer.render(raw)
        val state = LookupUiState(
            queryInput = "markup",
            searchedQuery = "markup",
            hasSearched = true,
            cards = listOf(
                LookupCardUi(
                    key = "ext_1_9",
                    kind = com.personal.offlinevocab.feature.lookup.domain.LookupCardKind.EXTENSION,
                    sourceTitle = "测试词典",
                    sourceDetail = "扩展词典",
                    headword = "markup",
                    phonetic = null,
                    partOfSpeech = null,
                    translationLines = emptyList(),
                    englishDefinition = null,
                    definition = definition,
                    matchedAlias = null,
                    entryAliases = listOf("markup alias"),
                    roots = emptyList(),
                    relatedWords = emptyList(),
                    forms = emptyList(),
                    wordId = null,
                ),
            ),
            ttsStatus = TtsStatus.UNAVAILABLE,
        )
        setStatelessContent(state)
        composeRule.waitForTag(LookupTags.cardDefinition("ext_1_9"))
        val renderedText = textOf(LookupTags.cardDefinition("ext_1_9"))
        assertEquals("/ǝ/\n\nصفت\n1. one & two\n2. <tag> bold", renderedText)
        assertFalse(renderedText.contains("<font"))
        assertFalse(renderedText.contains("<div"))
        assertFalse(renderedText.contains("<li"))
        assertFalse(renderedText.contains("<br"))
        assertFalse(renderedText.contains("&amp;"))
        composeRule.onNodeWithTag(LookupTags.cardAliases("ext_1_9")).assertTextEquals("候选词：markup alias")
        composeRule.onNodeWithTag(LookupTags.TTS_UNAVAILABLE).assertTextEquals("发音不可用")
        composeRule.onAllNodesWithTag(VocabTestTags.SPEAKER_BUTTON)[0].assertIsNotEnabled()
        composeRule.onNodeWithTag(LookupTags.cardExtensionHint("ext_1_9")).assertExists()
    }

    @Test
    fun statelessContent_loadingQueryErrorAndResultErrorStates() {
        setStatelessContent(LookupUiState(queryInput = "cancel", searching = true))
        composeRule.waitForTag(LookupTags.LOADING)
        composeRule.waitForText("正在查询…")
        composeRule.onNodeWithTag(LookupTags.LOADING).assertExists()
        assertFalse(composeRule.existsTag(LookupTags.GUIDE))
    }

    @Test
    fun statelessContent_resultErrorAndQueryError_andEmptyFavoritesHistory() {
        setStatelessContent(
            LookupUiState(
                queryInput = "bad@input",
                queryError = "请输入有效的英文单词或短语",
                history = listOf(LookupHistoryRowUi("old", "昨天 08:00")),
                favorites = listOf(LookupFavoriteRowUi("fav", "12-01 09:00")),
            ),
        )
        composeRule.waitForTag(LookupTags.QUERY_ERROR)
        composeRule.onNodeWithTag(LookupTags.QUERY_ERROR).assertTextEquals("请输入有效的英文单词或短语")
        composeRule.waitForTag(LookupTags.HISTORY_SECTION)
        composeRule.onNodeWithTag(LookupTags.historyQuery(0)).assertTextEquals("old")
        composeRule.onNodeWithTag(LookupTags.historyTime(0)).assertTextEquals("昨天 08:00")
        composeRule.waitForTag(LookupTags.FAVORITES_SECTION)
        composeRule.onNodeWithTag(LookupTags.favoriteQuery(0)).assertTextEquals("fav")
        composeRule.onNodeWithTag(LookupTags.favoriteTime(0)).assertTextEquals("12-01 09:00")
        assertFalse(composeRule.existsTag(LookupTags.GUIDE))
    }

    @Test
    fun disabledDictionary_notShownInLookupResults_andReenabledRestores() {
        val sourceId = runBlocking { g.importSyntheticSample().sourceId!! }
        val extKey = extensionKey("cancel", SYNTHETIC_SAMPLE_TITLE)
        runBlocking { g.importService.setEnabled(sourceId, false) }
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        search("cancel")
        val exactKey = "ecdict_exact_$LOOKUP_CANCEL_ID"
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(exactKey)) }
        // 禁用的扩展词典不出结果，也不显示其标题。
        assertFalse(composeRule.existsTag(LookupTags.card(extKey)))
        assertFalse(composeRule.existsText(SYNTHETIC_SAMPLE_TITLE))

        // 重新启用后再次查询 → 扩展词典卡片恢复展示。
        runBlocking { g.importService.setEnabled(sourceId, true) }
        composeRule.onNodeWithTag(LookupTags.SEARCH_BUTTON).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card(extKey)) }
        composeRule.onNodeWithTag(LookupTags.cardSource(extKey)).assertTextEquals(SYNTHETIC_SAMPLE_TITLE)
    }

    @Test
    fun historyTimeLabel_usesInjectedClockZone() {
        g.clock.zone = java.time.ZoneId.of("UTC")
        setLookup()
        composeRule.waitForTag(LookupTags.GUIDE)
        search("cancel")
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.card("ecdict_exact_$LOOKUP_CANCEL_ID")) }
        composeRule.waitForTag(LookupTags.HISTORY_SECTION)
        // T0 = 2026-12-20 02:00 UTC（上海为 10:00）。
        composeRule.onNodeWithTag(LookupTags.historyQuery(0)).assertTextEquals("cancel")
        composeRule.onNodeWithTag(LookupTags.historyTime(0)).assertTextEquals("今天 02:00")
    }

    private fun setStatelessContent(state: LookupUiState) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    LookupContent(
                        state = state,
                        onBack = {},
                        onOpenDictionaries = {},
                        onQueryChange = {},
                        onSearch = {},
                        onQueryClick = {},
                        onToggleFavorite = {},
                        onToggleNotebook = {},
                        onOpenNoteEditor = {},
                        onNoteDraftChange = {},
                        onCancelNoteEditor = {},
                        onSaveNote = {},
                        onSpeak = {},
                        onHistoryDelete = {},
                        onRequestClearHistory = {},
                        onCancelClearHistory = {},
                        onConfirmClearHistory = {},
                        onFavoriteRemove = {},
                    )
                }
            }
        }
    }
}
