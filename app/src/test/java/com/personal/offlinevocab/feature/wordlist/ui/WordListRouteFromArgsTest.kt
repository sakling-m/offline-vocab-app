package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.existsTag
import com.personal.offlinevocab.feature.wordlist.existsText
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitForTag
import com.personal.offlinevocab.feature.wordlist.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A13 路由参数入口测试：`WordListRouteFromArgs` 经 Routes.parseWordListMode / parseWordListScope 解析
 * `wordlist/{mode}/{scope}` 的 mode/scope 字符串；合法参数进入对应模式，非法参数显示稳定空态。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordListRouteFromArgsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private var backCount = 0
    private val openedWords = mutableListOf<Long>()

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
        backCount = 0
        openedWords.clear()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setFromArgs(modeArg: String?, scopeArg: String?) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    WordListRouteFromArgs(
                        modeArg = modeArg,
                        scopeArg = scopeArg,
                        wordRepository = g.words,
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        bookRepository = g.books,
                        settingsRepository = g.settings,
                        lookupRepository = g.lookup,
                        speechPlayer = TestSpeechPlayer(),
                        onBack = { backCount++ },
                        onOpenWord = { openedWords += it },
                        clock = g.clock,
                    )
                }
            }
        }
    }

    @Test
    fun fromArgs_validBrowseBook_rendersListView() {
        setFromArgs("browse", "book-1")
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.BROWSE_LIST) &&
                composeRule.existsText("已加载 4 / 共 4 词") &&
                composeRule.existsText("四级")
        }
        composeRule.onNodeWithTag(WordListTags.browseRow(1L)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L), openedWords) }
    }

    @Test
    fun fromArgs_validSpellNotebook_rendersSpellEmptyOrPractice() {
        // 生词本为空 → 拼写模式空态（验证 mode=spell / scope=notebook 解析生效）。
        setFromArgs("spell", "notebook")
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("暂无可练习的单词").assertExists()
        assertFalse(composeRule.existsTag(WordListTags.BROWSE_LIST))
    }

    @Test
    fun fromArgs_invalidArgs_showsStableEmptyState_andBackCallback() {
        setFromArgs("bogus", "book-1")
        composeRule.waitForTag(WordListTags.INVALID_ROUTE)
        composeRule.onNodeWithText("无效的词表链接").assertExists()
        composeRule.onNodeWithText("无法识别词表模式或范围参数，请返回重试。").assertExists()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertEquals(1, backCount) }
        composeRule.onNodeWithTag(WordListTags.BACK).performClick()
        composeRule.runOnIdle { assertEquals(2, backCount) }
    }

    @Test
    fun fromArgs_invalidScope_only_showsStableEmptyState() {
        setFromArgs("browse", "book-abc")
        composeRule.waitForTag(WordListTags.INVALID_ROUTE)
        composeRule.onNodeWithText("无效的词表链接").assertExists()
    }
}
