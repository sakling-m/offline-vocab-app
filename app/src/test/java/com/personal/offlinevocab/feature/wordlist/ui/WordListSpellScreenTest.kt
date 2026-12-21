package com.personal.offlinevocab.feature.wordlist.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.feature.wordlist.TestSpeechPlayer
import com.personal.offlinevocab.feature.wordlist.WordListGraph
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.spellOrder
import com.personal.offlinevocab.feature.wordlist.existsTag
import com.personal.offlinevocab.feature.wordlist.isSelectedSemantics
import com.personal.offlinevocab.feature.wordlist.existsText
import com.personal.offlinevocab.feature.wordlist.seedWordListGraph
import com.personal.offlinevocab.feature.wordlist.waitForTag
import com.personal.offlinevocab.feature.wordlist.waitForText
import com.personal.offlinevocab.feature.wordlist.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.components.VocabTestTags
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
 * A13 拼写模式 Robolectric + Compose 交互测试（真实 WordListRoute/SpellViewModel + A04 仓库 + A05 SpellJudge）：
 * Exact/Close/Wrong 反馈（含正确拼写/错位高亮文本）、进度/下一词/结果统计/重来/随机顺序（固定种子）、
 * 不写学习状态与复习日志、空态。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h3200dp-mdpi")
class WordListSpellScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: WordListGraph
    private var backCount = 0

    @Before
    fun setUp() {
        g = WordListGraph(context)
        seedWordListGraph(g)
        backCount = 0
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setSpellRoute(
        scope: WordListScope,
        randomSource: RandomSource = SeededRandomSource(2026L),
        repository: WordRepository = g.words,
    ) {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    WordListRoute(
                        mode = WordListMode.SPELL,
                        scope = scope,
                        wordRepository = repository,
                        notebookRepository = g.notebook,
                        studyRepository = g.study,
                        bookRepository = g.books,
                        settingsRepository = g.settings,
                        lookupRepository = g.lookup,
                        speechPlayer = TestSpeechPlayer(),
                        onBack = { backCount++ },
                        onOpenWord = {},
                        onSelectMode = {},
                        clock = g.clock,
                        randomSource = randomSource,
                    )
                }
            }
        }
    }

    private fun submit(input: String) {
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput(input)
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).performClick()
        composeRule.waitForTag(VocabTestTags.SPELLING_FEEDBACK)
    }

    @Test
    fun spell_fullFlow_exactCloseWrong_feedbackResultStatsRestart() {
        setSpellRoute(WordListScope.Book(1L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.SPELL_PRACTICE) &&
                composeRule.existsText("v. 放弃；抛弃", substring = true) &&
                composeRule.existsText("四级")
        }
        composeRule.onNodeWithTag(WordListTags.SPELL_PROGRESS).assertTextEquals("第 1 / 4 词")
        composeRule.onNodeWithTag(WordListTags.SPELL_SCORE).assertTextEquals("已答对 0 词 / 已答 0 词")
        assertFalse(composeRule.existsText("abandon"))

        // 第 1 词 abandon：Exact。
        submit("abandon")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写正确")
        composeRule.onNodeWithTag(WordListTags.SPELL_SCORE).assertTextEquals("已答对 1 词 / 已答 1 词")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).assertTextEquals("下一词")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).performClick()

        // 第 2 词 abandoned：Close(1) 算对，显示「正确拼写」对照。
        composeRule.waitUntilIdle {
            composeRule.existsText("第 2 / 4 词") && composeRule.existsText("a. 被抛弃的；废弃的")
        }
        submit("abandond")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK)
            .assertTextEquals("拼写正确（与正确拼写相差 1 个字母）")
        composeRule.waitForText("正确拼写：abandoned")
        composeRule.waitForText("你的拼写：abandond")
        composeRule.onNodeWithTag(WordListTags.SPELL_SCORE).assertTextEquals("已答对 2 词 / 已答 2 词")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).performClick()

        // 第 3 词 apply：Wrong，显示错误与正确拼写。
        composeRule.waitUntilIdle {
            composeRule.existsText("第 3 / 4 词") && composeRule.existsText("v. 申请；应用")
        }
        submit("aplla")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写错误")
        composeRule.waitForText("正确拼写：apply")
        composeRule.waitForText("你的拼写：aplla")
        composeRule.onNodeWithTag(WordListTags.SPELL_SCORE).assertTextEquals("已答对 2 词 / 已答 3 词")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).performClick()

        // 第 4 词 banana：Exact，最后一词按钮为「查看结果」。
        composeRule.waitUntilIdle {
            composeRule.existsText("第 4 / 4 词") && composeRule.existsText("n. 香蕉")
        }
        submit("banana")
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FEEDBACK).assertTextEquals("拼写正确")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).assertTextEquals("查看结果")
        composeRule.onNodeWithTag(WordListTags.SPELL_NEXT).performClick()

        // 结果统计与逐词记录。
        composeRule.waitForTag(WordListTags.SPELL_RESULT)
        composeRule.onNodeWithTag(WordListTags.SPELL_STATS)
            .assertTextEquals("共 4 词 · 答对 3 词（完全正确 2 · 近似正确 1）· 错误 1 词 · 正确率 75%")
        assertTrue(composeRule.existsTag(WordListTags.spellResultRow(1L)))
        assertTrue(composeRule.existsTag(WordListTags.spellResultRow(2L)))
        assertTrue(composeRule.existsTag(WordListTags.spellResultRow(4L)))
        assertTrue(composeRule.existsTag(WordListTags.spellResultRow(5L)))
        composeRule.waitForText("拼写错误 · 正确拼写：apply")
        composeRule.waitForText("你的拼写：aplla")

        // 重来：清空记录、回到第 1 词。
        composeRule.onNodeWithTag(WordListTags.SPELL_RESTART).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.SPELL_PRACTICE) &&
                !composeRule.existsTag(WordListTags.SPELL_RESULT) &&
                composeRule.existsText("第 1 / 4 词") &&
                composeRule.existsText("已答对 0 词 / 已答 0 词")
        }

        // 不写学习状态/复习日志/每日统计/词书进度。
        assertEquals(0, runBlocking { g.db.studyDao().countStates() })
        assertEquals(0, runBlocking { g.db.reviewLogDao().count() })
        assertEquals(0, runBlocking { g.db.dailyStatDao().count() })
        assertEquals(null, runBlocking { g.db.bookDao().getProgress(1L) })
    }

    @Test
    fun spell_randomOrderToggle_usesInjectedRandomSource_deterministic() {
        val words: List<Word> = runBlocking {
            g.words.getWordList(
                WordListQueryFactory.queryFor(WordListQueryFactory.selectionFor(WordListMode.SPELL, WordListScope.Book(1L))),
                limit = Int.MAX_VALUE,
                offset = 0,
            ).map { it.word }
        }
        val expectedFirst = spellOrder(words, randomOrder = true, random = SeededRandomSource(2026L)).first()
        setSpellRoute(WordListScope.Book(1L), randomSource = SeededRandomSource(2026L))
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.SPELL_PRACTICE) && composeRule.existsText("第 1 / 4 词")
        }
        // 初始未选中随机顺序；点击后选中、重置进度并展示洗牌后的首个词释义。
        composeRule.onNodeWithTag(WordListTags.SPELL_RANDOM_TOGGLE).performClick()
        composeRule.waitUntilIdle {
            composeRule.onNodeWithTag(WordListTags.SPELL_RANDOM_TOGGLE).isSelectedSemantics() &&
                composeRule.existsText("第 1 / 4 词") &&
                composeRule.existsText(expectedFirst.translation.trim())
        }
        composeRule.onNodeWithTag(WordListTags.SPELL_RANDOM_TOGGLE).assertTextEquals("随机顺序：开")
        // 再次关闭 → 恢复原顺序（abandon 在首位）。
        composeRule.onNodeWithTag(WordListTags.SPELL_RANDOM_TOGGLE).performClick()
        composeRule.waitUntilIdle {
            !composeRule.onNodeWithTag(WordListTags.SPELL_RANDOM_TOGGLE).isSelectedSemantics() &&
                composeRule.existsText("v. 放弃；抛弃", substring = true)
        }
        assertTrue(expectedFirst.id in setOf(1L, 2L, 4L, 5L))
    }

    @Test
    fun spell_emptyScope_andErrorRetry() {
        setSpellRoute(WordListScope.Book(3L))
        composeRule.waitForTag(WordListTags.EMPTY)
        composeRule.onNodeWithText("暂无可练习的单词").assertExists()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.runOnIdle { assertEquals(1, backCount) }
    }

    @Test
    fun spell_errorState_retryLoadsPractice() {
        var fail = true
        val flaky = object : WordRepository by g.words {
            override suspend fun getWordList(
                query: com.personal.offlinevocab.core.model.WordListQuery,
                limit: Int,
                offset: Int,
            ): List<com.personal.offlinevocab.core.model.WordListItem> {
                if (fail) throw IllegalStateException("spell error")
                return g.words.getWordList(query, limit, offset)
            }
        }
        setSpellRoute(WordListScope.Book(1L), repository = flaky)
        composeRule.waitForTag(WordListTags.ERROR)
        composeRule.onNodeWithText("加载失败").assertExists()
        composeRule.onNodeWithText("spell error").assertExists()
        fail = false
        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(WordListTags.SPELL_PRACTICE) && composeRule.existsText("第 1 / 4 词")
        }
    }
}
