package com.personal.offlinevocab.feature.lookup.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportRejection
import com.personal.offlinevocab.feature.lookup.data.LingoesTxtParser
import com.personal.offlinevocab.feature.lookup.domain.LOOKUP_T0
import com.personal.offlinevocab.feature.lookup.domain.LookupTestGraph
import com.personal.offlinevocab.feature.lookup.domain.OFFICIAL_DEMO_TITLE
import com.personal.offlinevocab.feature.lookup.domain.SYNTHETIC_SAMPLE_TITLE
import com.personal.offlinevocab.feature.lookup.domain.badLinesSampleBytes
import com.personal.offlinevocab.feature.lookup.domain.existsTag
import com.personal.offlinevocab.feature.lookup.domain.existsText
import com.personal.offlinevocab.feature.lookup.domain.importSyntheticSample
import com.personal.offlinevocab.feature.lookup.domain.mapImportFailure
import com.personal.offlinevocab.feature.lookup.domain.officialDemoUtf16LeBomBytes
import com.personal.offlinevocab.feature.lookup.domain.seedLookupEcdict
import com.personal.offlinevocab.feature.lookup.domain.syntheticSampleBytes
import com.personal.offlinevocab.feature.lookup.domain.waitForTag
import com.personal.offlinevocab.feature.lookup.domain.waitForText
import com.personal.offlinevocab.feature.lookup.domain.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.OfflineVocabTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream

/**
 * A11b 扩展词典导入页 Robolectric + Compose 交互测试（真实 DictionaryImportViewModel +
 * A11a 真实 ExtensionDictionaryImportService + 内存 Room + A04 真实 LookupRepositoryImpl）：
 * 预览信息/失败行/统计/编码与坏字节、手动切换编码重新预览、拒绝态禁用导入、同名重复策略与结果反馈、
 * 空文件/仅头/全坏行/无标题边界、路由入口与 ContentResolver 字节读取。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h5200dp-mdpi")
class DictionaryImportScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LookupTestGraph
    private var backCount = 0

    @Before
    fun setUp() {
        g = LookupTestGraph(context)
        seedLookupEcdict(g)
        backCount = 0
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setImportHost(
        bytesQueue: ArrayDeque<ByteArray>,
        documentName: String? = "sample.txt",
        onBack: () -> Unit = { backCount++ },
    ) {
        composeRule.setContent {
            val vm = remember {
                DictionaryImportViewModel(service = g.importService, clock = g.clock)
            }
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    val state by vm.state.collectAsState()
                    DictionaryImportContent(
                        state = state,
                        onBack = onBack,
                        onPickFile = {
                            val next = bytesQueue.removeFirstOrNull() ?: ByteArray(0)
                            vm.onBytesLoaded(next, documentName)
                        },
                        onEncodingSelected = vm::onEncodingSelected,
                        onDuplicatePolicySelected = vm::onDuplicatePolicySelected,
                        onConfirmImport = vm::onConfirmImport,
                        onReset = vm::onReset,
                    )
                }
            }
        }
    }

    private fun textOf(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config.getOrElse(SemanticsProperties.Text) { emptyList() }
            .joinToString("") { it.text }

    private fun pickFile() {
        composeRule.onNodeWithTag(LookupTags.IMPORT_PICK_FILE).performClick()
    }

    @Test
    fun preview_displaysMetadataFailuresStatsEncodingTime_andImportOutcome() {
        setImportHost(ArrayDeque(listOf(badLinesSampleBytes())), documentName = "bad_sample.txt")
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        pickFile()
        composeRule.waitForTag(LookupTags.IMPORT_TITLE)
        composeRule.waitForText("bad_sample.txt")
        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：坏行样例词典")
        composeRule.onNodeWithTag(LookupTags.IMPORT_DESCRIPTION).assertTextEquals("描述：未填写")
        composeRule.onNodeWithTag(LookupTags.IMPORT_AUTHOR).assertTextEquals("作者：A11a")
        composeRule.onNodeWithTag(LookupTags.IMPORT_EMAIL).assertTextEquals("邮箱：未填写")
        composeRule.onNodeWithTag(LookupTags.IMPORT_WEBSITE).assertTextEquals("网站：未填写")
        composeRule.onNodeWithTag(LookupTags.IMPORT_COPYRIGHT).assertTextEquals("版权：未填写")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：2")
        composeRule.onNodeWithTag(LookupTags.IMPORT_FAILURE_COUNT).assertTextEquals("失败行数：2")
        composeRule.onNodeWithTag(LookupTags.IMPORT_DECODING).assertTextEquals("编码：UTF-8 · 异常字节：0（无坏字节）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_PREVIEWED_AT).assertTextEquals("预览时间：2026-12-20 10:00")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_AUTO).assertTextEquals("自动")

        // 统计（来自 A11a 解析器真实结果）。
        composeRule.waitForText("总行数：15（文件头 5 / 正文 10）")
        composeRule.waitForText("有效词条：2")
        composeRule.waitForText("失败行：2（跳过的非空物理行：3）")
        composeRule.waitForText("候选词：1 个（涉及 1 条词条）")
        composeRule.waitForText("重复词头：0")
        composeRule.waitForTag(LookupTags.IMPORT_STATS)

        // 失败行：行号 / 原因码 / 原因 / 行摘要 / 长度与解析器一致。
        val parse = LingoesTxtParser.parse(badLinesSampleBytes())
        composeRule.waitForTag(LookupTags.IMPORT_FAILURES)
        composeRule.onNodeWithTag(LookupTags.importFailure(0)).assertTextEquals(mapImportFailure(parse.failures[0]).summary)
        composeRule.onNodeWithTag(LookupTags.importFailure(1)).assertTextEquals(mapImportFailure(parse.failures[1]).summary)
        val failure0 = textOf(LookupTags.importFailure(0))
        assertTrue(failure0.startsWith("第9行 · 空词头 · "))
        assertTrue(failure0.contains("|orphan-alias（长度 13）"))
        val failure1 = textOf(LookupTags.importFailure(1))
        assertTrue(failure1.startsWith("第12行 · 空解释 · "))
        assertTrue(failure1.contains("missing-def（长度 11）"))

        assertFalse(composeRule.existsTag(LookupTags.IMPORT_DUPLICATE))
        assertFalse(composeRule.existsTag(LookupTags.IMPORT_REJECTION))
        composeRule.onNodeWithTag(LookupTags.IMPORT_DECISION).assertTextEquals("将作为新词典导入")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsEnabled().assertTextEquals("确认导入")

        // 确认导入 → IMPORTED 结果反馈。
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_OUTCOME)
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_STATUS).assertTextEquals("导入成功")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_MESSAGE).assertTextEquals(
            "已导入《坏行样例词典》：共 2 条词条；跳过 2 行无法解析的内容",
        )
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_ENTRIES).assertTextEquals("词条数：2")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_FAILURES).assertTextEquals("失败行数：2（跳过非空物理行：3）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_TIME).assertTextEquals("完成时间：2026-12-20 10:00")
        assertFalse(composeRule.existsTag(LookupTags.IMPORT_OUTCOME_REPLACED))
        composeRule.onNodeWithTag(LookupTags.importOutcomeFailure(0)).assertTextEquals(mapImportFailure(parse.failures[0]).summary)
        composeRule.onNodeWithTag(LookupTags.importOutcomeFailure(1)).assertTextEquals(mapImportFailure(parse.failures[1]).summary)

        val sources = runBlocking { g.importService.observeSources().first() }
        assertEquals(1, sources.size)
        assertEquals("坏行样例词典", sources.single().title)
        assertEquals(2, sources.single().entryCount)

        // 完成 → onBack。
        composeRule.onNodeWithTag(LookupTags.IMPORT_DONE).performClick()
        assertEquals(1, backCount)
    }

    @Test
    fun preview_customAllFieldsWithHtml_degradesSafelyAndShowsFailureRow() {
        val text = buildString {
            append("###Title: 测试词典\n")
            append("###Description: <b>描述</b>内容\n")
            append("###Author: 作者甲\n")
            append("###Email: a@example.invalid\n")
            append("###Website: https://example.invalid\n")
            append("###Copyright: 见 <a href=\"https://example.invalid/license\">许可链接</a>。\n")
            append("\n")
            append("good|well\n")
            append("adj. 好的<br/><b>n.</b> 好处\n")
            append("\n")
            append("|orphan\n")
            append("空词头行\n")
            append("\n")
            append("apple\n")
            append("n. 苹果\n")
        }
        setImportHost(ArrayDeque(listOf(text.toByteArray(Charsets.UTF_8))), documentName = null)
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        pickFile()
        composeRule.waitForTag(LookupTags.IMPORT_TITLE)

        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：测试词典")
        composeRule.onNodeWithTag(LookupTags.IMPORT_DESCRIPTION).assertTextEquals("描述：描述内容")
        composeRule.onNodeWithTag(LookupTags.IMPORT_AUTHOR).assertTextEquals("作者：作者甲")
        composeRule.onNodeWithTag(LookupTags.IMPORT_EMAIL).assertTextEquals("邮箱：a@example.invalid")
        composeRule.onNodeWithTag(LookupTags.IMPORT_WEBSITE).assertTextEquals("网站：https://example.invalid")
        composeRule.onNodeWithTag(LookupTags.IMPORT_COPYRIGHT).assertTextEquals("版权：见 许可链接。")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：2")
        composeRule.onNodeWithTag(LookupTags.IMPORT_FAILURE_COUNT).assertTextEquals("失败行数：1")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_AUTO).assertTextEquals("自动")
        composeRule.onNodeWithTag(LookupTags.importFailure(0)).assertTextEquals(
            "第11行 · 空词头 · 词头行缺少主词（'|' 前为空） · |orphan（长度 7）",
        )
        composeRule.onNodeWithTag(LookupTags.IMPORT_DECISION).assertTextEquals("将作为新词典导入")
    }

    @Test
    fun encodingSwitch_rePreviewsSameBytes_withForcedEncodings() {
        setImportHost(ArrayDeque(listOf(officialDemoUtf16LeBomBytes())), documentName = "demo-utf16le.ldf")
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        pickFile()

        // 自动检测：UTF-16LE (BOM)，标题与 4 条词条正确。
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.IMPORT_TITLE) && textOf(LookupTags.IMPORT_TITLE) == "标题：$OFFICIAL_DEMO_TITLE" }
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_AUTO).assertTextEquals("自动")
        composeRule.onNodeWithTag(LookupTags.IMPORT_DECODING).assertTextEquals("编码：UTF-16LE (BOM) · 异常字节：0（无坏字节）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：4")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsEnabled()

        // 强制 UTF-8（同一份字节）：乱码 → 缺标题拒绝，禁用导入。
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_UTF8).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.IMPORT_REJECTION) }
        assertTrue(textOf(LookupTags.IMPORT_DECODING).startsWith("编码：UTF-8 · "))
        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：（未识别标题）")
        composeRule.waitForText(ExtensionImportRejection.MISSING_TITLE.message)
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()
        assertFalse(composeRule.existsTag(LookupTags.IMPORT_DECISION))

        // 强制 UTF-16 LE：恢复正确标题与 4 条词条。
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_UTF16LE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_TITLE) &&
                textOf(LookupTags.IMPORT_TITLE) == "标题：$OFFICIAL_DEMO_TITLE" &&
                !composeRule.existsTag(LookupTags.IMPORT_REJECTION)
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_UTF16LE).assertTextEquals("UTF-16 LE")
        assertTrue(textOf(LookupTags.IMPORT_DECODING).startsWith("编码：UTF-16LE (BOM)"))
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：4")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsEnabled()

        // 强制 UTF-16 BE：同样乱码拒绝。
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_UTF16BE).performClick()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.IMPORT_REJECTION) }
        assertTrue(textOf(LookupTags.IMPORT_DECODING).startsWith("编码：UTF-16BE · "))
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()

        // 切回自动：恢复并成功导入。
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENCODING_AUTO).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_TITLE) &&
                textOf(LookupTags.IMPORT_TITLE) == "标题：$OFFICIAL_DEMO_TITLE" &&
                !composeRule.existsTag(LookupTags.IMPORT_REJECTION)
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_OUTCOME)
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_STATUS).assertTextEquals("导入成功")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_MESSAGE).assertTextEquals("已导入《$OFFICIAL_DEMO_TITLE》：共 4 条词条")
        val sources = runBlocking { g.importService.observeSources().first() }
        assertEquals(1, sources.size)
        assertEquals(OFFICIAL_DEMO_TITLE, sources.single().title)
        assertEquals(4, sources.single().entryCount)
    }

    @Test
    fun duplicateTitle_defaultSkipThenOverwrite_showsDecisionAndOutcome() {
        val oldId = runBlocking { g.importSyntheticSample().sourceId!! }
        val oldSources = runBlocking { g.importService.observeSources().first() }
        assertEquals(1, oldSources.size)
        assertEquals(LOOKUP_T0, oldSources.single().createdAt ?: -1L)

        setImportHost(ArrayDeque(listOf(syntheticSampleBytes(), syntheticSampleBytes())), documentName = "synthetic.txt")
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        pickFile()

        // 同名提示与默认 SKIP 决策。
        composeRule.waitForTag(LookupTags.IMPORT_DUPLICATE)
        composeRule.waitForText("同名《$SYNTHETIC_SAMPLE_TITLE》已存在", substring = true)
        composeRule.waitForText("现有 3 条词条", substring = true)
        composeRule.onNodeWithTag(LookupTags.IMPORT_DECISION)
            .assertTextEquals("将跳过导入，保留现有词典《$SYNTHETIC_SAMPLE_TITLE》（现有 3 条词条）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertTextEquals("确认导入").assertIsEnabled()

        // 确认（SKIP）→ SKIPPED_DUPLICATE：旧词典不变。
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_OUTCOME)
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_STATUS).assertTextEquals("已跳过（同名）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_MESSAGE).assertTextEquals(
            "已跳过同名《$SYNTHETIC_SAMPLE_TITLE》：保留现有词典（3 条词条）；同名词典已存在，已跳过",
        )
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_ENTRIES).assertTextEquals("词条数：3")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_REASON).assertTextEquals("原因：同名词典已存在，已跳过")
        assertTrue(runBlocking { g.importService.getSource(oldId) } != null)
        assertEquals(oldId, runBlocking { g.importService.observeSources().first().single().id })

        // 再导入一份（重置）→ 再次选中同名文件 → 选择覆盖 → 决策文案与按钮切换。
        composeRule.onNodeWithTag(LookupTags.IMPORT_AGAIN).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        pickFile()
        composeRule.waitForTag(LookupTags.IMPORT_DUPLICATE)
        composeRule.onNodeWithTag(LookupTags.IMPORT_POLICY_OVERWRITE).performClick()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_DECISION) &&
                textOf(LookupTags.IMPORT_DECISION) ==
                "将覆盖同名旧词典《$SYNTHETIC_SAMPLE_TITLE》（现有 3 条词条）：删除旧词典及其词条后重新导入"
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertTextEquals("确认覆盖并导入").assertIsEnabled()
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_OUTCOME)
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_STATUS).assertTextEquals("导入成功")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_MESSAGE).assertTextEquals(
            "已覆盖导入《$SYNTHETIC_SAMPLE_TITLE》：写入 3 条词条，替换旧词典 3 条词条",
        )
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_REPLACED).assertTextEquals("替换旧词典词条数：3")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OUTCOME_ENTRIES).assertTextEquals("词条数：3")

        val newSources = runBlocking { g.importService.observeSources().first() }
        assertEquals(1, newSources.size)
        assertNotEquals(oldId, newSources.single().id)
        assertEquals(3, newSources.single().entryCount)
        assertTrue(runBlocking { g.importService.getSource(oldId) } == null)
    }

    @Test
    fun rejections_emptyHeaderOnlyAllBadNoTitle_showMessageDisableConfirm_andWriteNothing() {
        val queue = ArrayDeque(
            listOf(
                ByteArray(0),
                "###Title: 只有标题\n###Author: 某\n\n".toByteArray(Charsets.UTF_8),
                "###Title: 全坏\n\n|a\n释义\n\nmissing\n".toByteArray(Charsets.UTF_8),
                "word\n释义\n".toByteArray(Charsets.UTF_8),
            ),
        )
        setImportHost(queue, documentName = "bad.txt")
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)

        // 1) 空文件 → 缺标题。
        pickFile()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.IMPORT_REJECTION) }
        composeRule.waitForText(ExtensionImportRejection.MISSING_TITLE.message)
        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：（未识别标题）")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：0")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()
        assertTrue(runBlocking { g.importService.observeSources().first().isEmpty() })

        // 2) 仅文件头 → 无有效词条。
        composeRule.onNodeWithTag(LookupTags.IMPORT_RESET).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        pickFile()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_REJECTION) &&
                composeRule.existsText(ExtensionImportRejection.NO_VALID_ENTRIES.message)
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：只有标题")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()

        // 3) 全坏行 → 无有效词条，保留失败行列表。
        composeRule.onNodeWithTag(LookupTags.IMPORT_RESET).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        pickFile()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_REJECTION) &&
                composeRule.existsText(ExtensionImportRejection.NO_VALID_ENTRIES.message) &&
                composeRule.existsTag(LookupTags.IMPORT_FAILURES)
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_TITLE).assertTextEquals("标题：全坏")
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：0")
        composeRule.onNodeWithTag(LookupTags.IMPORT_FAILURE_COUNT).assertTextEquals("失败行数：2")
        val firstFailure = textOf(LookupTags.importFailure(0))
        assertTrue(firstFailure.startsWith("第3行 · 空词头 · "))
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()

        // 4) 无标题但有有效词条 → 缺标题拒绝（保留解析出的词条数）。
        composeRule.onNodeWithTag(LookupTags.IMPORT_RESET).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        pickFile()
        composeRule.waitUntilIdle {
            composeRule.existsTag(LookupTags.IMPORT_REJECTION) &&
                composeRule.existsText(ExtensionImportRejection.MISSING_TITLE.message)
        }
        composeRule.onNodeWithTag(LookupTags.IMPORT_ENTRY_COUNT).assertTextEquals("词条数：1")
        composeRule.onNodeWithTag(LookupTags.IMPORT_CONFIRM).assertIsNotEnabled()

        // 全程未被拒绝的预览不会写库。
        assertTrue(runBlocking { g.importService.observeSources().first().isEmpty() })
        assertFalse(composeRule.existsTag(LookupTags.IMPORT_OUTCOME))
    }

    @Test
    fun route_rendersIdleImportScreen_andBackButtonCallsOnBack() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    DictionaryImportRoute(
                        service = g.importService,
                        onBack = { backCount++ },
                        clock = g.clock,
                    )
                }
            }
        }
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        composeRule.onNodeWithTag(LookupTags.IMPORT_PICK_FILE).assertTextEquals("选择文件")
        composeRule.onNodeWithTag(LookupTags.IMPORT_BACK).performClick()
        assertEquals(1, backCount)
    }

    @Test
    fun readDocumentBytes_readsFromContentResolverInputStream() {
        val uri = android.net.Uri.parse("content://com.personal.offlinevocab.test/dict/sample.ldf")
        val expected = syntheticSampleBytes()
        Shadows.shadowOf(context.contentResolver)
            .registerInputStream(uri, ByteArrayInputStream(expected))
        val actual = runBlocking { readDocumentBytes(context.contentResolver, uri) }
        assertTrue(expected.contentEquals(actual!!))
    }
}
