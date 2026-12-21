package com.personal.offlinevocab.feature.lookup.online

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.network.AndroidNetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupDataSourceFactory
import com.personal.offlinevocab.core.network.OnlineLookupFailure
import com.personal.offlinevocab.core.network.OnlineLookupFailureKind
import com.personal.offlinevocab.core.network.OnlineLookupJson
import com.personal.offlinevocab.core.network.OnlineLookupOutcome
import com.personal.offlinevocab.feature.lookup.domain.LOOKUP_T0
import com.personal.offlinevocab.feature.lookup.domain.LookupTestGraph
import com.personal.offlinevocab.feature.lookup.domain.existsTag
import com.personal.offlinevocab.feature.lookup.domain.existsText
import com.personal.offlinevocab.feature.lookup.domain.waitForTag
import com.personal.offlinevocab.feature.lookup.domain.waitUntilIdle
import com.personal.offlinevocab.feature.lookup.ui.LookupCardUi
import com.personal.offlinevocab.feature.lookup.ui.LookupUiState
import com.personal.offlinevocab.feature.lookup.domain.LookupCardKind
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A12：[OnlineLookupHost] / [OnlineLookupViewModel] Robolectric + Compose 集成测试：
 * 真实 A04 SettingsRepositoryImpl / LookupRepositoryImpl（内存 Room）+ A12 真实 ViewModel + 替身在线数据源/网络状态。
 *
 * 覆盖：手动 vs 自动模式、断网隐藏与恢复、onlineLookupEnabled=false 隐藏、本地命中完全隐藏、
 * 卡片免责声明与来源标注、附加区域不遮挡本地区域、取消、超时/HTTP/坏 JSON/空结果降级、
 * 缓存写入与命中不重复请求、清空缓存后重新请求、默认禁用数据源隐藏入口。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h2400dp-mdpi")
class OnlineLookupScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LookupTestGraph
    private lateinit var network: OnlineFakeNetworkStatusProvider
    private lateinit var dataSource: OnlineFakeDataSource
    private lateinit var localState: MutableState<LookupUiState>

    @Before
    fun setUp() {
        g = LookupTestGraph(context)
        network = OnlineFakeNetworkStatusProvider(initialOnline = true)
        dataSource = OnlineFakeDataSource(responder = { onlineSuccessOutcome() })
        localState = mutableStateOf(LookupUiState())
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setHost(dataSourceOverride: OnlineLookupDataSource? = null) {
        val source: OnlineLookupDataSource = dataSourceOverride ?: dataSource
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(text = LOCAL_MARKER_TEXT, modifier = Modifier.testTag(LOCAL_MARKER_TAG))
                        OnlineLookupHost(
                            localState = localState.value,
                            lookupRepository = g.lookup,
                            settingsRepository = g.settings,
                            dataSource = source,
                            networkStatusProvider = network,
                            clock = g.clock,
                            viewModelKey = "online_host_test",
                        )
                    }
                }
            }
        }
    }

    private fun setLocalState(state: LookupUiState) {
        composeRule.runOnUiThread { localState.value = state }
    }

    private fun localMiss(query: String = "serendipity"): LookupUiState =
        LookupUiState(queryInput = query, searchedQuery = query, hasSearched = true)

    private fun localHit(query: String = "cancel"): LookupUiState = LookupUiState(
        queryInput = query,
        searchedQuery = query,
        hasSearched = true,
        cards = listOf(
            LookupCardUi(
                key = "ecdict_exact_1",
                kind = LookupCardKind.ECDICT_EXACT,
                sourceTitle = "ECDICT",
                sourceDetail = "主词典 · 精确匹配",
                headword = query,
                phonetic = "ˈkænsəl",
                partOfSpeech = "v.",
                translationLines = listOf("v. 取消"),
                englishDefinition = null,
                definition = null,
                matchedAlias = null,
                entryAliases = emptyList(),
                roots = emptyList(),
                relatedWords = emptyList(),
                forms = emptyList(),
                wordId = 1L,
            ),
        ),
    )

    private fun textOf(tag: String): String {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        return node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString("") { it.text }
    }

    private fun topOf(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun bottomOf(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.bottom

    // ---------- 1. 手动模式：按钮 → 点击 → 标注卡片，追加在本地区域下方 ----------

    @Test
    fun manualMode_localMiss_showsButtonOnlyAfterClick_resultCardAnnotatedAndBelowLocalArea() {
        setHost()
        setLocalState(localMiss())
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.waitForIdle()

        // 手动模式（onlineLookupAuto=false）：只显示按钮，不自动发请求。
        assertTrue(dataSource.calls.isEmpty())
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).assertTextEquals("在线查询")
        assertFalse(composeRule.existsTag(OnlineLookupTags.RESULT_CARD))

        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsText("A greeting.") }

        // 仅发送被查单词文本（规范化后的 queryLc）。
        assertEquals(listOf("serendipity"), dataSource.calls)
        // 必备标注：在线释义，仅供参考；来源 sourceName；查询词/音标/释义。
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
        composeRule.onNodeWithTag(OnlineLookupTags.SOURCE).assertTextEquals("来源：测试在线词典")
        composeRule.onNodeWithTag(OnlineLookupTags.HEADWORD).assertTextEquals("serendipity")
        composeRule.onNodeWithTag(OnlineLookupTags.PHONETIC).assertTextEquals("/həˈləʊ/")
        composeRule.onNodeWithTag(OnlineLookupTags.meaning(0)).assertExists()
        assertFalse(composeRule.existsTag(OnlineLookupTags.FROM_CACHE))
        // 本地区域保留，且在线区域作为附加区域位于本地区域下方（不遮挡本地结果）。
        composeRule.onNodeWithTag(LOCAL_MARKER_TAG).assertExists()
        assertTrue(
            "online section must be appended below local area",
            bottomOf(LOCAL_MARKER_TAG) <= topOf(OnlineLookupTags.SECTION),
        )

        // 结果写入 online_lookup_cache：queryLc、resultJson 为该结果序列化、fetchedAt 用注入 AppClock。
        val entry = runBlocking { g.lookup.getOnlineCache("serendipity") }
        assertNotNull(entry)
        assertEquals("serendipity", entry!!.queryLc)
        assertEquals(LOOKUP_T0, entry.fetchedAt)
        val decoded = OnlineLookupJson.decode(entry.resultJson)
        assertNotNull(decoded)
        assertEquals("serendipity", decoded!!.query)
        assertEquals("测试在线词典", decoded.sourceName)
        assertEquals(LOOKUP_T0, decoded.fetchedAt)
        assertEquals("həˈləʊ", decoded.phonetic)
        assertEquals(listOf("A greeting."), decoded.meanings.single().definitions)
    }

    // ---------- 2. 本地命中：完全不出现在线入口，并隐藏已有在线结果 ----------

    @Test
    fun localHit_rendersNoOnlineEntry_andHidesExistingOnlineResult() {
        setHost()
        setLocalState(localHit("cancel"))
        composeRule.waitForIdle()

        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(composeRule.existsText("在线查询"))
        assertTrue(dataSource.calls.isEmpty())

        // 先本地未命中并展示在线结果，再切换为本地命中 → 在线区域整体消失，数据源不再被调用。
        setLocalState(localMiss("serendipity"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        assertEquals(1, dataSource.calls.size)

        setLocalState(localHit("cancel"))
        composeRule.waitUntilIdle {
            !composeRule.existsTag(OnlineLookupTags.SECTION) &&
                !composeRule.existsTag(OnlineLookupTags.RESULT_CARD)
        }
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertEquals(listOf("serendipity"), dataSource.calls)
    }

    // ---------- 3. 自动模式：本地未命中自动查询一次，后续设置更新不重复请求 ----------

    @Test
    fun autoMode_localMiss_autoQueriesOnce_andDoesNotRetryOnSettingsUpdates() {
        runBlocking { g.settings.setOnlineLookupAuto(true) }
        setHost()
        setLocalState(localMiss("serendipity"))

        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsText("A greeting.") }
        assertEquals(listOf("serendipity"), dataSource.calls)
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
        composeRule.onNodeWithTag(OnlineLookupTags.SOURCE).assertTextEquals("来源：测试在线词典")

        // 触发设置流重新发射：结果态保持，不重复发起请求（不重试轰炸）。
        runBlocking { g.settings.setSpeechRate(1.25f) }
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertTrue(composeRule.existsTag(OnlineLookupTags.RESULT_CARD))
        assertEquals(1, dataSource.calls.size)
    }

    // ---------- 4. 自动模式超时失败：提示一次、保留本地、不自动重试；手动重试可成功 ----------

    @Test
    fun autoMode_timeoutFailure_showsErrorOnce_keepsLocalArea_andManualRetryWorks() {
        runBlocking { g.settings.setOnlineLookupAuto(true) }
        dataSource.responder = {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.TIMEOUT))
        }
        setHost()
        setLocalState(localMiss("serendipity"))

        composeRule.waitForTag(OnlineLookupTags.ERROR)
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertTrue(textOf(OnlineLookupTags.ERROR).contains("超时"))
        assertTrue(textOf(OnlineLookupTags.ERROR).contains("已保留本地结果"))
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).assertTextEquals("在线查询")

        // 设置流重新发射不会触发自动重试。
        runBlocking { g.settings.setSpeechRate(0.9f) }
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertEquals(1, dataSource.calls.size)
        assertTrue(composeRule.existsTag(OnlineLookupTags.ERROR))

        // 断网再恢复也不会自动重试同一查询上下文（避免重试轰炸）：恢复后只显示手动按钮。
        network.setOnline(false)
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        network.setOnline(true)
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertEquals(1, dataSource.calls.size)

        // 用户手动点重试 → 只发一次新请求并展示结果。
        dataSource.responder = { onlineSuccessOutcome() }
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { dataSource.calls.size == 2 }
        assertEquals(listOf("serendipity", "serendipity"), dataSource.calls)
        assertTrue(composeRule.existsTag(OnlineLookupTags.DISCLAIMER))
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
    }

    // ---------- 5. onlineLookupEnabled=false：不显示任何在线入口，切换即时生效 ----------

    @Test
    fun onlineLookupEnabledFalse_hidesEntry_evenWhenAutoAndOnline_andReactsToToggle() {
        runBlocking {
            g.settings.setOnlineLookupAuto(true)
            g.settings.setOnlineLookupEnabled(false)
        }
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }

        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(composeRule.existsText("在线查询"))
        assertTrue(dataSource.calls.isEmpty())

        // 打开开关（auto=true）：自动发起一次查询并展示在线卡片。
        runBlocking { g.settings.setOnlineLookupEnabled(true) }
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")

        // 再次关闭：在线区域与结果立即隐藏，本地仍保留；不再发请求。
        runBlocking { g.settings.setOnlineLookupEnabled(false) }
        composeRule.waitUntilIdle {
            !composeRule.existsTag(OnlineLookupTags.SECTION) &&
                !composeRule.existsTag(OnlineLookupTags.RESULT_CARD)
        }
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertEquals(1, dataSource.calls.size)
    }

    // ---------- 6. 断网隐藏 → 恢复联网 → 手动按钮 → 在线结果 → 再次查询命中缓存（验收 31 数据/UI 面） ----------

    @Test
    fun offline_hidesOnlineEntry_reconnectShowsButton_andRepeatQueryHitsCache() {
        network.setOnline(false)
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForIdle()

        // 断网：不显示在线入口、不发请求、本地仍保留。
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(composeRule.existsText("在线查询"))
        assertTrue(dataSource.calls.isEmpty())

        // 恢复联网：手动模式只显示按钮（不自动发请求）。
        network.setOnline(true)
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.waitForIdle()
        assertTrue(dataSource.calls.isEmpty())
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsText("A greeting.") }
        assertEquals(listOf("serendipity"), dataSource.calls)
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
        composeRule.onNodeWithTag(OnlineLookupTags.SOURCE).assertTextEquals("来源：测试在线词典")
        val cached = runBlocking { g.lookup.getOnlineCache("serendipity") }
        assertNotNull(cached)
        assertEquals(LOOKUP_T0, cached!!.fetchedAt)

        // 再次查询同一词（模拟新的本地查询：先回到空闲态再未命中）：点击在线查询 → 命中缓存，不发重复请求。
        setLocalState(LookupUiState())
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        setLocalState(localMiss("serendipity"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsTag(OnlineLookupTags.FROM_CACHE) }
        assertEquals(1, dataSource.calls.size)
        composeRule.onNodeWithTag(OnlineLookupTags.FROM_CACHE).assertTextEquals("来自本地在线缓存")
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")

        // 展示结果后再断网：在线区域隐藏；恢复联网后手动按钮重新出现，点击仍命中缓存（不重复请求）。
        network.setOnline(false)
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        network.setOnline(true)
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.waitForIdle()
        assertEquals(1, dataSource.calls.size)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsTag(OnlineLookupTags.FROM_CACHE) }
        assertEquals(1, dataSource.calls.size)
    }

    // ---------- 7. 取消：进行中的请求被取消，回到按钮状态，无结果/错误残留 ----------

    @Test
    fun cancelLoading_stopsRequest_andReturnsToQueryButton() {
        dataSource.responder = {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            }
        }
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.LOADING_PANEL)
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }

        assertTrue(composeRule.existsTag(OnlineLookupTags.CANCEL_BUTTON))
        composeRule.onNodeWithTag(OnlineLookupTags.CANCEL_BUTTON).assertTextEquals("取消")
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))

        composeRule.onNodeWithTag(OnlineLookupTags.CANCEL_BUTTON).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON) &&
                !composeRule.existsTag(OnlineLookupTags.LOADING_PANEL) &&
                dataSource.cancelledCount == 1
        }
        assertEquals(listOf("serendipity"), dataSource.calls)
        assertEquals(1, dataSource.cancelledCount)
        assertFalse(composeRule.existsTag(OnlineLookupTags.RESULT_CARD))
        assertFalse(composeRule.existsTag(OnlineLookupTags.ERROR_PANEL))
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertNull(runBlocking { g.lookup.getOnlineCache("serendipity") })
    }

    // ---------- 8. HTTP 非成功 / 坏 JSON / 空结果：降级提示，保留本地空态，不缓存不重试 ----------

    @Test
    fun httpParseAndEmptyFailures_degradeGracefully_keepLocalArea_noRetrySpam() {
        dataSource.responder = {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.HTTP, httpStatus = 503))
        }
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.ERROR)
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertTrue(textOf(OnlineLookupTags.ERROR).contains("HTTP 503"))
        assertTrue(textOf(OnlineLookupTags.ERROR).contains("已保留本地结果"))
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertEquals(1, dataSource.calls.size)

        // 坏 JSON → PARSE 失败提示；用户手动重试一次只多一次请求。
        dataSource.responder = {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.PARSE))
        }
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(OnlineLookupTags.ERROR) &&
                textOf(OnlineLookupTags.ERROR).contains("格式异常")
        }
        assertEquals(2, dataSource.calls.size)
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))

        // 空结果 → 在线未找到提示，不写缓存，保留本地无结果区域。
        dataSource.responder = { OnlineLookupOutcome.NoEntry }
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.NO_ENTRY)
        composeRule.waitUntilIdle { dataSource.calls.size == 3 }
        assertTrue(textOf(OnlineLookupTags.NO_ENTRY).contains("在线词典未找到「serendipity」"))
        assertTrue(textOf(OnlineLookupTags.NO_ENTRY).contains("已保留本地无结果提示"))
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertNull(runBlocking { g.lookup.getOnlineCache("serendipity") })

        // 网络异常（新查询）：提示保留本地结果，只发一次请求。
        dataSource.responder = {
            OnlineLookupOutcome.Failure(OnlineLookupFailure(OnlineLookupFailureKind.NETWORK))
        }
        setLocalState(LookupUiState())
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        setLocalState(localMiss("another"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(OnlineLookupTags.ERROR) &&
                textOf(OnlineLookupTags.ERROR).contains("网络异常")
        }
        assertEquals(4, dataSource.calls.size)
        assertEquals("another", dataSource.calls.last())
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
    }

    // ---------- 9. 清空在线缓存：调用 clearOnlineCache，重置结果，再次查询重新请求 ----------

    @Test
    fun clearOnlineCache_clearsRepository_resetsResult_andAllowsRefetch() {
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { runBlocking { g.lookup.getOnlineCache("serendipity") } != null }

        composeRule.onNodeWithTag(OnlineLookupTags.CLEAR_CACHE).performClick()
        composeRule.waitForTag(OnlineLookupTags.NOTICE)
        composeRule.waitUntilIdle {
            composeRule.existsText("已清空在线缓存") &&
                !composeRule.existsTag(OnlineLookupTags.RESULT_CARD) &&
                composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON)
        }
        assertNull(runBlocking { g.lookup.getOnlineCache("serendipity") })
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))

        // 清空后再次查询：缓存不存在 → 重新请求数据源一次。
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { dataSource.calls.size == 2 && !composeRule.existsTag(OnlineLookupTags.NOTICE) }
        assertEquals(listOf("serendipity", "serendipity"), dataSource.calls)
        assertNotNull(runBlocking { g.lookup.getOnlineCache("serendipity") })
        assertFalse(composeRule.existsTag(OnlineLookupTags.FROM_CACHE))
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")
    }

    // ---------- 10. 默认生产数据源禁用：即使设置开启且联网也隐藏在线入口 ----------

    @Test
    fun defaultDisabledDataSource_hidesOnlineEntry_withoutAnyRequest() {
        val defaultSource = OnlineLookupDataSourceFactory.createDefault()
        assertFalse(defaultSource.isAvailable)
        setHost(dataSourceOverride = defaultSource)
        setLocalState(localMiss("serendipity"))
        composeRule.waitForIdle()

        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))
        assertFalse(composeRule.existsTag(OnlineLookupTags.SECTION))
        assertFalse(composeRule.existsTag(OnlineLookupTags.QUERY_BUTTON))
        assertFalse(composeRule.existsText("在线查询"))
    }

    // ---------- 11. 自动模式断网时本地未命中：恢复联网自动查询一次；之后重连不重复自动请求 ----------

    @Test
    fun autoMode_offlineAtLocalMiss_queriesOnceOnReconnect_andDoesNotAutoRetryLater() {
        runBlocking { g.settings.setOnlineLookupAuto(true) }
        network.setOnline(false)
        setHost()
        setLocalState(localMiss("serendipity"))
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        assertTrue(dataSource.calls.isEmpty())
        assertTrue(composeRule.existsTag(LOCAL_MARKER_TAG))

        network.setOnline(true)
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        assertEquals(listOf("serendipity"), dataSource.calls)
        composeRule.onNodeWithTag(OnlineLookupTags.DISCLAIMER).assertTextEquals("在线释义，仅供参考")

        // 已自动查询成功后断网再恢复：不再自动发请求（同一上下文只自动查询一次）；手动点击命中缓存。
        network.setOnline(false)
        composeRule.waitUntilIdle { !composeRule.existsTag(OnlineLookupTags.SECTION) }
        network.setOnline(true)
        composeRule.waitForTag(OnlineLookupTags.QUERY_BUTTON)
        composeRule.waitForIdle()
        composeRule.waitUntilIdle { dataSource.calls.size == 1 }
        composeRule.onNodeWithTag(OnlineLookupTags.QUERY_BUTTON).performClick()
        composeRule.waitForTag(OnlineLookupTags.RESULT_CARD)
        composeRule.waitUntilIdle { composeRule.existsTag(OnlineLookupTags.FROM_CACHE) }
        assertEquals(1, dataSource.calls.size)
    }

    // ---------- 12. 依赖工厂默认禁用（条款未核实）且网络提供者使用 Android 实现 ----------

    @Test
    fun dependencies_createDefault_disabledDataSource_andAndroidNetworkProvider() {
        val dependencies = OnlineLookupDependencies.createDefault(context)
        assertFalse(dependencies.dataSource.isAvailable)
        assertTrue(dependencies.networkStatusProvider is AndroidNetworkStatusProvider)
        val config = dependencies.config
        assertNotNull(config)
        assertFalse(config!!.enabled)
        assertTrue(config.isValidEndpoint())
    }

    companion object {
        private const val LOCAL_MARKER_TAG = "local_area_marker"
        private const val LOCAL_MARKER_TEXT = "本地结果区域"
    }
}
