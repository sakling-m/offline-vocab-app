package com.personal.offlinevocab.feature.lookup.online

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.personal.offlinevocab.core.model.OnlineMeaning
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A12：[OnlineLookupSection] / [OnlineLookupResultCard] / [OnlineCacheClearButton] 无状态组件
 * Robolectric + Compose 测试：隐藏态不渲染、各阶段组件与回调、免责声明/来源标注、缓存标记与失败文案。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class OnlineLookupSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun textOf(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString("") { it.text }
    }

    private fun existsTag(tag: String): Boolean =
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun hiddenState_rendersNothing_andKeepsLocalAreaUntouched() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    Column {
                        Text("本地结果区域", modifier = Modifier.testTag("local_marker"))
                        OnlineLookupSection(
                            state = OnlineLookupUiState(),
                            onOnlineQueryClick = {},
                            onCancel = {},
                            onClearOnlineCache = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue(existsTag("local_marker"))
        assertFalse(existsTag(OnlineLookupTags.SECTION))
        assertFalse(existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(existsTag(OnlineLookupTags.CLEAR_CACHE))
        assertTrue(composeRule.onAllNodesWithText("在线查询").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun states_showExpectedControls_annotations_andInvokeCallbacks() {
        val uiState: MutableState<OnlineLookupUiState> = mutableStateOf(OnlineLookupUiState())
        var queryClicks = 0
        var cancelClicks = 0
        var clearClicks = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    Column {
                        Text("本地结果区域", modifier = Modifier.testTag("local_marker"))
                        OnlineLookupSection(
                            state = uiState.value,
                            onOnlineQueryClick = { queryClicks++ },
                            onCancel = { cancelClicks++ },
                            onClearOnlineCache = { clearClicks++ },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertFalse(existsTag(OnlineLookupTags.SECTION))

        // IDLE：只显示「在线查询」按钮 + 清空缓存入口。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                autoMode = false,
                phase = OnlineLookupPhase.IDLE,
                query = "serendipity",
            )
        }
        composeRule.waitForIdle()
        assertTrue(existsTag(OnlineLookupTags.SECTION))
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).assertTextEquals("在线查询")
        composeRule.onNodeWithTag(OnlineLookupTags.CLEAR_CACHE).assertTextEquals("清空在线缓存")
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.onNodeWithTag(OnlineLookupTags.CLEAR_CACHE).performClick()
        assertEquals(1, queryClicks)
        assertEquals(1, clearClicks)

        // LOADING：显示正在查询 + 取消按钮（清空缓存按钮在加载中隐藏）。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.LOADING,
                query = "serendipity",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnlineLookupTags.LOADING).assertTextEquals("正在查询在线词典…（超时 3 秒）")
        composeRule.onNodeWithTag(OnlineLookupTags.CANCEL_BUTTON).assertTextEquals("取消")
        assertFalse(existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(existsTag(OnlineLookupTags.CLEAR_CACHE))
        composeRule.onNodeWithTag(OnlineLookupTags.CANCEL_BUTTON).performClick()
        assertEquals(1, cancelClicks)

        // RESULT：标注「在线释义，仅供参考」+ 来源 + 音标 + 释义 + 缓存标记。
        val result = sampleOnlineResult(query = "serendipity", sourceName = "测试来源", fetchedAt = ONLINE_T0).copy(
            meanings = listOf(
                OnlineMeaning("noun", listOf("A greeting.")),
                OnlineMeaning("verb", listOf("To greet.")),
            ),
        )
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.RESULT,
                query = "serendipity",
                result = result,
                fromCache = true,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnlineLookupTags.RESULT_CARD).assertExists()
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
        composeRule.onNodeWithTag(OnlineLookupTags.SOURCE).assertTextEquals("来源：测试来源")
        composeRule.onNodeWithTag(OnlineLookupTags.HEADWORD).assertTextEquals("serendipity")
        composeRule.onNodeWithTag(OnlineLookupTags.PHONETIC).assertTextEquals("/həˈləʊ/")
        composeRule.onNodeWithTag(OnlineLookupTags.FROM_CACHE).assertTextEquals("来自本地在线缓存")
        composeRule.onNodeWithText("A greeting.").assertExists()
        composeRule.onNodeWithText("To greet.").assertExists()
        composeRule.onNodeWithTag(OnlineLookupTags.meaning(0)).assertExists()
        composeRule.onNodeWithTag(OnlineLookupTags.meaning(1)).assertExists()
        assertTrue(existsTag(OnlineLookupTags.CLEAR_CACHE))

        // 非缓存结果不显示缓存标记；空音标不渲染音标节点。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.RESULT,
                query = "serendipity",
                result = result.copy(phonetic = ""),
                fromCache = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
        assertFalse(existsTag(OnlineLookupTags.FROM_CACHE))
        assertFalse(existsTag(OnlineLookupTags.PHONETIC))

        // NO_ENTRY：空结果提示（无重试按钮）。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.NO_ENTRY,
                query = "zzzzqqqxx",
            )
        }
        composeRule.waitForIdle()
        assertTrue(textOf(OnlineLookupTags.NO_ENTRY).contains("在线词典未找到「zzzzqqqxx」"))
        assertTrue(textOf(OnlineLookupTags.NO_ENTRY).contains("已保留本地无结果提示"))
        assertFalse(existsTag(OnlineLookupTags.QUERY_BUTTON))

        // ERROR：失败提示 + 手动重试「在线查询」按钮。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.ERROR,
                query = "serendipity",
                errorMessage = "在线查询超时（3 秒），已保留本地结果",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnlineLookupTags.ERROR).assertTextEquals("在线查询超时（3 秒），已保留本地结果")
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).assertTextEquals("在线查询")
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        assertEquals(2, queryClicks)

        // 通知条（清空缓存等操作反馈）。
        composeRule.runOnUiThread {
            uiState.value = OnlineLookupUiState(
                visible = true,
                phase = OnlineLookupPhase.IDLE,
                query = "serendipity",
                notice = "已清空在线缓存",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OnlineLookupTags.NOTICE).assertExists()
        composeRule.onNodeWithText("已清空在线缓存").assertExists()

        // 再次隐藏：不渲染任何在线节点，本地区域仍在。
        composeRule.runOnUiThread { uiState.value = OnlineLookupUiState() }
        composeRule.waitForIdle()
        assertFalse(existsTag(OnlineLookupTags.SECTION))
        assertTrue(existsTag("local_marker"))
    }

    @Test
    fun standaloneCacheClearButton_showsLabelAndInvokesCallback() {
        var clicks = 0
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    OnlineCacheClearButton(onClearOnlineCache = { clicks++ })
                }
            }
        }
        composeRule.onNodeWithTag(OnlineLookupTags.CLEAR_CACHE).assertTextEquals("清空在线缓存")
        composeRule.onNodeWithTag(OnlineLookupTags.CLEAR_CACHE).performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun failureMessages_mapAllKinds_andMentionLocalPreserved() {
        assertEquals(
            "在线查询超时（3 秒），已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.TIMEOUT)),
        )
        assertEquals(
            "网络异常，在线查询失败，已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.NETWORK)),
        )
        assertEquals(
            "在线词典服务异常（HTTP 503），已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.HTTP, 503)),
        )
        assertEquals(
            "在线词典返回格式异常，已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.PARSE)),
        )
        assertEquals(
            "在线查词暂不可用，已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.UNAVAILABLE)),
        )
        assertEquals(
            "在线查询失败，已保留本地结果",
            onlineLookupErrorMessage(OnlineLookupFailure(OnlineLookupFailureKind.UNKNOWN)),
        )
    }
}
