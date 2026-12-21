package com.personal.offlinevocab.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SpellVerdict
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * 共享组件真实渲染/交互测试（电脑端 Robolectric + Compose UI Test）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentsComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun progressDots_semanticsReflectClampedLevel() {
        composeRule.setContent {
            OfflineVocabTheme {
                Column {
                    ProgressDots(level = -3)
                    ProgressDots(level = 3)
                    ProgressDots(level = 99)
                }
            }
        }
        val nodes = composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS)
        nodes[0].assertContentDescriptionEquals("熟练度 L0")
        nodes[1].assertContentDescriptionEquals("熟练度 L3")
        nodes[2].assertContentDescriptionEquals("熟练度 L7")
    }

    @Test
    fun progressDots_stateOverloadsReuseProficiencyMapping() {
        val mastered = StudyState(
            wordId = 1,
            status = CardStatus.MASTERED,
            stability = 0.5,
            difficulty = 5.0,
            dueAt = 0,
            lastReviewAt = 0,
            reps = 1,
            lapses = 0,
        )
        composeRule.setContent {
            OfflineVocabTheme {
                Column {
                    ProgressDots(state = null)
                    ProgressDots(state = mastered)
                    ProgressDots(status = CardStatus.REVIEW, stability = 14.0)
                }
            }
        }
        val nodes = composeRule.onAllNodesWithTag(VocabTestTags.PROGRESS_DOTS)
        nodes[0].assertContentDescriptionEquals("熟练度 L0")
        nodes[1].assertContentDescriptionEquals("熟练度 L7")
        nodes[2].assertContentDescriptionEquals("熟练度 L4")
    }

    @Test
    fun wordCard_rendersSpellingPhoneticTranslationDots_andInvokesSpeak() {
        var speakClicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                WordCard(
                    spelling = "apple",
                    phonetic = "ˈæpl",
                    translation = "n. 苹果",
                    dotLevel = 4,
                    onSpeak = { speakClicks++ },
                )
            }
        }
        composeRule.onNodeWithTag(VocabTestTags.WORD_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("apple").assertIsDisplayed()
        composeRule.onNodeWithText("/ˈæpl/").assertIsDisplayed()
        composeRule.onNodeWithText("n. 苹果").assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.PROGRESS_DOTS).assertContentDescriptionEquals("熟练度 L4")
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).performClick()
        composeRule.runOnIdle { assertEquals(1, speakClicks) }
    }

    @Test
    fun wordCard_wordOverload_revealsTranslationFromState_andShowsEnglishDefinition() {
        var showTranslation by mutableStateOf(false)
        val word = Word(
            id = 1,
            spelling = "apple",
            phonetic = "ˈæpl",
            definition = "a round fruit",
            translation = "n. 苹果\nn. 苹果树",
        )
        composeRule.setContent {
            OfflineVocabTheme {
                WordCard(
                    word = word,
                    showTranslation = showTranslation,
                    showEnglishDefinition = true,
                )
            }
        }
        composeRule.onNodeWithText("a round fruit").assertIsDisplayed()
        composeRule.onNodeWithText("n. 苹果", substring = true).assertDoesNotExist()
        // 没有 onSpeak 时不显示喇叭按钮
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertDoesNotExist()

        composeRule.runOnIdle { showTranslation = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("n. 苹果\nn. 苹果树").assertIsDisplayed()
    }

    @Test
    fun wordCard_clickTriggersOnClick_andDisabledSpeakerIsNotEnabled() {
        var cardClicks = 0
        var speakClicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                WordCard(
                    spelling = "banana",
                    onSpeak = { speakClicks++ },
                    speakEnabled = false,
                    onClick = { cardClicks++ },
                )
            }
        }
        composeRule.onNodeWithTag(VocabTestTags.SPEAKER_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(VocabTestTags.WORD_CARD).performClick()
        composeRule.runOnIdle {
            assertEquals(1, cardClicks)
            assertEquals(0, speakClicks)
        }
    }

    @Test
    fun ratingBar_reportsAllFourRatings_andRevealCallback() {
        val clicks = mutableListOf<Rating>()
        var reveals = 0
        composeRule.setContent {
            OfflineVocabTheme {
                RatingBar(
                    onRating = { clicks += it },
                    revealLabel = "看答案",
                    onReveal = { reveals++ },
                )
            }
        }
        composeRule.onNodeWithText("忘记了").assertIsDisplayed()
        composeRule.onNodeWithText("模糊").assertIsDisplayed()
        composeRule.onNodeWithText("认识").assertIsDisplayed()
        composeRule.onNodeWithText("很简单").assertIsDisplayed()

        composeRule.onNodeWithTag(VocabTestTags.RATING_AGAIN).performClick()
        composeRule.onNodeWithTag(VocabTestTags.RATING_HARD).performClick()
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).performClick()
        composeRule.onNodeWithTag(VocabTestTags.RATING_EASY).performClick()
        composeRule.onNodeWithTag(VocabTestTags.RATING_REVEAL).performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(Rating.AGAIN, Rating.HARD, Rating.GOOD, Rating.EASY), clicks)
            assertEquals(1, reveals)
        }
    }

    @Test
    fun ratingBar_showEasyFalseAndDisabled_hideAndBlockButtons() {
        var clicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                RatingBar(
                    onRating = { clicks++ },
                    showEasy = false,
                    enabled = false,
                )
            }
        }
        composeRule.onNodeWithTag(VocabTestTags.RATING_EASY).assertDoesNotExist()
        composeRule.onNodeWithTag(VocabTestTags.RATING_REVEAL).assertDoesNotExist()
        composeRule.onNodeWithTag(VocabTestTags.RATING_GOOD).assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(0, clicks) }
    }

    @Test
    fun spellingField_typingSubmitButtonAndImeAction() {
        var value by mutableStateOf("")
        var submits = 0
        composeRule.setContent {
            OfflineVocabTheme {
                SpellingField(
                    value = value,
                    onValueChange = { value = it },
                    onSubmit = { submits++ },
                    hint = "首字母 a，共 5 个字母",
                )
            }
        }
        composeRule.onNodeWithText("首字母 a，共 5 个字母").assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).assertIsNotEnabled()

        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performClick()
        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performTextInput("apple")
        composeRule.runOnIdle { assertEquals("apple", value) }

        composeRule.onNodeWithTag(VocabTestTags.SPELLING_SUBMIT).assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, submits) }

        composeRule.onNodeWithTag(VocabTestTags.SPELLING_FIELD).performImeAction()
        composeRule.runOnIdle { assertEquals(2, submits) }
    }

    @Test
    fun spellingField_verdictsRenderFeedbackAndExpectedHighlight() {
        composeRule.setContent {
            OfflineVocabTheme {
                Column {
                    SpellingField(
                        value = "applf",
                        onValueChange = {},
                        onSubmit = {},
                        verdict = SpellVerdict.Close(1),
                        expected = "apple",
                        showSubmitButton = false,
                    )
                    SpellingField(
                        value = "applf",
                        onValueChange = {},
                        onSubmit = {},
                        verdict = SpellVerdict.Wrong(4),
                        expected = "apple",
                        showSubmitButton = false,
                    )
                    SpellingField(
                        value = "apple",
                        onValueChange = {},
                        onSubmit = {},
                        verdict = SpellVerdict.Exact,
                        showSubmitButton = false,
                    )
                }
            }
        }
        composeRule.onNodeWithText("拼写正确（与正确拼写相差 1 个字母）").assertIsDisplayed()
        composeRule.onNodeWithText("拼写错误").assertIsDisplayed()
        composeRule.onNodeWithText("拼写正确").assertIsDisplayed()
        // Close 与 Wrong 两个组件都展示正确拼写对照；Exact 不重复展示
        val expectedLines = composeRule.onAllNodesWithText("正确拼写：apple", substring = true)
        expectedLines.assertCountEquals(2)
        expectedLines[0].assertIsDisplayed()
        composeRule.onAllNodesWithText("你的拼写：applf")[0].assertIsDisplayed()
    }

    @Test
    fun speakerButton_enabledStateClicksAndDescription() {
        var clicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                Row {
                    SpeakerButton(onClick = { clicks++ }, enabled = false, contentDescription = "朗读（不可用）")
                    SpeakerButton(onClick = { clicks++ }, enabled = true, contentDescription = "朗读单词")
                }
            }
        }
        val buttons = composeRule.onAllNodesWithTag(VocabTestTags.SPEAKER_BUTTON)
        buttons[0].assertIsNotEnabled()
        buttons[1].assertIsEnabled().performClick()
        composeRule.onNodeWithContentDescription("朗读单词").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("朗读（不可用）").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun meaningList_andEmptyState_renderContentAndAction() {
        var actionClicks = 0
        composeRule.setContent {
            OfflineVocabTheme {
                Column {
                    MeaningList(lines = listOf("n. 苹果", "n. 苹果树"))
                    EmptyState(
                        title = "生词本还是空的",
                        message = "查词或学习时点收藏加入生词本",
                        actionLabel = "去查词",
                        onAction = { actionClicks++ },
                    )
                }
            }
        }
        composeRule.onNodeWithTag(VocabTestTags.MEANING_LIST).assertIsDisplayed()
        composeRule.onNodeWithText("n. 苹果").assertIsDisplayed()
        composeRule.onNodeWithText("n. 苹果树").assertIsDisplayed()
        composeRule.onNodeWithTag(VocabTestTags.EMPTY_STATE).assertIsDisplayed()
        composeRule.onNodeWithText("生词本还是空的").assertIsDisplayed()
        composeRule.onNodeWithText("去查词").performClick()
        composeRule.runOnIdle { assertEquals(1, actionClicks) }
    }
}
