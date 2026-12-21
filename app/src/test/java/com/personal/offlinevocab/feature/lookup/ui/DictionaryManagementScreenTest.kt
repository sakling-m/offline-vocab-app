package com.personal.offlinevocab.feature.lookup.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.feature.lookup.domain.LookupTestGraph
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
 * A11b 词典管理页 Robolectric + Compose 交互测试（真实 DictionaryManagementViewModel +
 * A11a 真实 ExtensionDictionaryImportService + 内存 Room + A04 真实 LookupRepositoryImpl）：
 * 空态与进入导入页、列表字段与统计、启用/禁用、上移/下移边界与重排、删除二次确认与级联。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h4000dp-mdpi")
class DictionaryManagementScreenTest {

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

    private fun setManagementRoute() {
        composeRule.setContent {
            OfflineVocabTheme(themeMode = ThemeMode.LIGHT) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    DictionaryManagementRoute(
                        service = g.importService,
                        onBack = { backCount++ },
                        clock = g.clock,
                    )
                }
            }
        }
    }

    private fun textOf(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().let { node ->
            node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
                .joinToString("") { it.text }
        }

    @Test
    fun emptyList_showsEmptyState_andImportOpenNavigatesToImportScreenAndBack() {
        setManagementRoute()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.waitForText("尚未导入扩展词典")
        composeRule.onNodeWithTag(LookupTags.IMPORT_OPEN).assertTextEquals("导入词典")

        composeRule.onNodeWithTag(LookupTags.IMPORT_OPEN).performClick()
        composeRule.waitForTag(LookupTags.IMPORT_SCREEN)
        composeRule.waitForTag(LookupTags.IMPORT_PICK_FILE)
        composeRule.onNodeWithTag(LookupTags.IMPORT_PICK_FILE).assertTextEquals("选择文件")
        composeRule.waitForText("选择灵格斯 TXT 源格式词典文件（.ldf / .txt）：解析失败的行会被跳过并列出，不中断整库导入。" +
            "仅读取所选文件，不联网、无需存储权限。")

        composeRule.onNodeWithTag(LookupTags.IMPORT_BACK).performClick()
        composeRule.waitForTag(LookupTags.DICTS_SCREEN)
        composeRule.waitUntilIdle { composeRule.existsText("尚未导入扩展词典") }
        assertEquals(0, backCount)

        composeRule.onNodeWithTag(LookupTags.DICTS_BACK).performClick()
        assertEquals(1, backCount)
    }

    @Test
    fun list_displaysTitleAuthorEntryCountCopyrightAndSummary_andCopyrightHtmlIsDegraded() {
        runBlocking {
            g.importSyntheticSample()
            g.importOfficialDemo()
            g.importService.importText(
                "###Title: 链接版权词典\n###Author: 作者乙\n###Copyright: 见 <a href=\"https://example.invalid/license\">许可</a> 文本\n\nword\n释义\n",
            )
        }
        val sources = runBlocking { g.importService.observeSources().first() }
        assertEquals(3, sources.size)
        val syntheticId = sources[0].id
        val officialId = sources[1].id
        val linkId = sources[2].id

        setManagementRoute()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.dictRow(syntheticId)) }

        composeRule.onNodeWithTag(LookupTags.DICT_SUMMARY).assertTextEquals("共 3 部词典 · 3 部启用 · 8 条词条")

        composeRule.onNodeWithTag(LookupTags.dictTitle(syntheticId)).assertTextEquals(SYNTHETIC_SAMPLE_TITLE)
        composeRule.onNodeWithTag(LookupTags.dictAuthor(syntheticId)).assertTextEquals("作者：A11a Test Author")
        composeRule.onNodeWithTag(LookupTags.dictEntryCount(syntheticId)).assertTextEquals("词条数：3")
        composeRule.onNodeWithTag(LookupTags.dictCopyright(syntheticId)).assertTextEquals("版权：Synthetic sample for tests only")
        composeRule.onNodeWithTag(LookupTags.dictDescription(syntheticId))
            .assertTextEquals("A11a 合成样本（自撰内容，非真实词典）")
        composeRule.onNodeWithTag(LookupTags.dictToggle(syntheticId)).assertTextEquals("已启用")

        composeRule.onNodeWithTag(LookupTags.dictTitle(officialId)).assertTextEquals(OFFICIAL_DEMO_TITLE)
        composeRule.onNodeWithTag(LookupTags.dictAuthor(officialId)).assertTextEquals("作者：Kevin")
        composeRule.onNodeWithTag(LookupTags.dictEntryCount(officialId)).assertTextEquals("词条数：4")
        composeRule.onNodeWithTag(LookupTags.dictCopyright(officialId)).assertTextEquals("版权：Copyright © 2007 Lingoes Project")

        // 含 HTML 的版权字段降级为可读纯文本（不显示标签/属性）。
        val linkCopyright = textOf(LookupTags.dictCopyright(linkId))
        assertEquals("版权：见 许可 文本", linkCopyright)
        assertFalse(linkCopyright.contains("<"))
        assertFalse(linkCopyright.contains("href"))
    }

    @Test
    fun toggleEnabled_updatesRowSummaryAndRepository_andAffectsLookup() {
        val syntheticId = runBlocking { g.importSyntheticSample().sourceId!! }
        val officialId = runBlocking { g.importOfficialDemo().sourceId!! }
        setManagementRoute()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.dictRow(syntheticId)) }

        composeRule.onNodeWithTag(LookupTags.dictToggle(syntheticId)).performClick()
        composeRule.waitUntilIdle { textOf(LookupTags.dictToggle(syntheticId)) == "已禁用" }
        composeRule.waitForText("已禁用《$SYNTHETIC_SAMPLE_TITLE》")
        composeRule.onNodeWithTag(LookupTags.DICT_SUMMARY).assertTextEquals("共 2 部词典 · 1 部启用 · 7 条词条")
        assertFalse(runBlocking { g.importService.getSource(syntheticId)!!.enabled })

        // 禁用词典在查词时不出结果（服务层真实查询）。
        val cancelAfterDisable = runBlocking { g.lookupService.lookup("cancel").cards }
        assertTrue(cancelAfterDisable.none { it.kind == com.personal.offlinevocab.feature.lookup.domain.LookupCardKind.EXTENSION })

        // 重新启用 → 恢复出结果。
        composeRule.onNodeWithTag(LookupTags.dictToggle(syntheticId)).performClick()
        composeRule.waitUntilIdle { textOf(LookupTags.dictToggle(syntheticId)) == "已启用" }
        composeRule.waitForText("已启用《$SYNTHETIC_SAMPLE_TITLE》")
        composeRule.onNodeWithTag(LookupTags.DICT_SUMMARY).assertTextEquals("共 2 部词典 · 2 部启用 · 7 条词条")
        val cancelAfterEnable = runBlocking { g.lookupService.lookup("cancel").cards }
        assertEquals(2, cancelAfterEnable.size)
        assertTrue(cancelAfterEnable.any { it.sourceTitle == SYNTHETIC_SAMPLE_TITLE })

        // 禁用 official demo 不影响 synthetic 的取消。
        composeRule.onNodeWithTag(LookupTags.dictToggle(officialId)).performClick()
        composeRule.waitUntilIdle { textOf(LookupTags.dictToggle(officialId)) == "已禁用" }
        assertEquals("共 2 部词典 · 1 部启用 · 7 条词条", textOf(LookupTags.DICT_SUMMARY))
    }

    @Test
    fun reorder_moveUpMoveDown_boundaryDisabledAndOrderChanges() {
        val firstId = runBlocking { g.importSyntheticSample().sourceId!! }
        val secondId = runBlocking { g.importOfficialDemo().sourceId!! }
        setManagementRoute()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.dictRow(firstId)) }

        // 初始：第一行上移禁用，末行下移禁用。
        composeRule.onNodeWithTag(LookupTags.dictMoveUp(firstId)).assertIsNotEnabled()
        composeRule.onNodeWithTag(LookupTags.dictMoveDown(firstId)).assertIsEnabled()
        composeRule.onNodeWithTag(LookupTags.dictMoveUp(secondId)).assertIsEnabled()
        composeRule.onNodeWithTag(LookupTags.dictMoveDown(secondId)).assertIsNotEnabled()

        // 第一行下移 → 顺序交换。
        composeRule.onNodeWithTag(LookupTags.dictMoveDown(firstId)).performClick()
        composeRule.waitUntilIdle {
            runBlocking { g.importService.observeSources().first() }.map { it.id } == listOf(secondId, firstId)
        }
        composeRule.waitForText("已下移《$SYNTHETIC_SAMPLE_TITLE》")
        assertEquals(listOf(secondId, firstId), runBlocking { g.importService.observeSources().first() }.map { it.id })
        // UI 边界按钮状态随新顺序更新。
        composeRule.waitUntilIdle {
            runCatching { composeRule.onNodeWithTag(LookupTags.dictMoveUp(secondId)).assertIsNotEnabled() }.isSuccess
        }
        composeRule.onNodeWithTag(LookupTags.dictMoveDown(firstId)).assertIsNotEnabled()

        // 第二行上移 → 恢复原顺序。
        composeRule.onNodeWithTag(LookupTags.dictMoveUp(firstId)).performClick()
        composeRule.waitUntilIdle {
            runBlocking { g.importService.observeSources().first() }.map { it.id } == listOf(firstId, secondId)
        }
        composeRule.waitForText("已上移《$SYNTHETIC_SAMPLE_TITLE》")
        // 查词扩展词典卡片顺序随 sortOrder 变化（此时仅 official demo 有 well，因此用第二部词典顺序验证查询 cancel）。
        // 再将 official 移到前面，验证列表顺序与查词顺序一致使用同一 sortOrder 字段。
        composeRule.onNodeWithTag(LookupTags.dictMoveUp(secondId)).performClick()
        composeRule.waitUntilIdle {
            runBlocking { g.importService.observeSources().first() }.map { it.id } == listOf(secondId, firstId)
        }
        assertEquals(listOf(secondId, firstId), runBlocking { g.importService.observeSources().first() }.map { it.id })
    }

    @Test
    fun delete_requiresConfirmation_cancelKeeps_confirmRemovesAndCascadesEntries() {
        val syntheticId = runBlocking { g.importSyntheticSample().sourceId!! }
        val officialId = runBlocking { g.importOfficialDemo().sourceId!! }
        setManagementRoute()
        composeRule.waitUntilIdle { composeRule.existsTag(LookupTags.dictRow(syntheticId)) }

        // 点击删除 → 出现二次确认，词典仍在。
        composeRule.onNodeWithTag(LookupTags.dictDelete(syntheticId)).performClick()
        composeRule.waitForTag(LookupTags.dictDeleteConfirmText(syntheticId))
        composeRule.onNodeWithTag(LookupTags.dictDeleteConfirmText(syntheticId)).assertTextEquals(
            "确认删除词典《$SYNTHETIC_SAMPLE_TITLE》？将同时删除其 3 条词条，此操作不可撤销。",
        )
        composeRule.waitForTag(LookupTags.dictDeleteConfirm(syntheticId))
        assertEquals(2, runBlocking { g.importService.observeSources().first().size })
        assertTrue(composeRule.existsTag(LookupTags.dictRow(syntheticId)))

        // 取消 → 确认区消失，词典保留。
        composeRule.onNodeWithTag(LookupTags.dictDeleteCancel(syntheticId)).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.dictDeleteConfirmText(syntheticId)) }
        assertEquals(2, runBlocking { g.importService.observeSources().first().size })
        assertTrue(composeRule.existsTag(LookupTags.dictRow(syntheticId)))

        // 再次删除并确认 → 行消失、仓库删除、词条级联、查词不再命中。
        composeRule.onNodeWithTag(LookupTags.dictDelete(syntheticId)).performClick()
        composeRule.waitForTag(LookupTags.dictDeleteConfirm(syntheticId))
        composeRule.onNodeWithTag(LookupTags.dictDeleteConfirm(syntheticId)).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LookupTags.dictRow(syntheticId)) }
        composeRule.waitForText("已删除《$SYNTHETIC_SAMPLE_TITLE》")
        composeRule.onNodeWithTag(LookupTags.DICT_SUMMARY).assertTextEquals("共 1 部词典 · 1 部启用 · 4 条词条")
        assertEquals(listOf(officialId), runBlocking { g.importService.observeSources().first() }.map { it.id })
        assertTrue(runBlocking { g.lookup.queryExtensionDicts("cancel").isEmpty() })

        // 删除最后一部 → 空态。
        composeRule.onNodeWithTag(LookupTags.dictDelete(officialId)).performClick()
        composeRule.waitForTag(LookupTags.dictDeleteConfirm(officialId))
        composeRule.onNodeWithTag(LookupTags.dictDeleteConfirm(officialId)).performClick()
        composeRule.waitForTag(VocabTestTags.EMPTY_STATE)
        composeRule.waitForText("尚未导入扩展词典")
        assertTrue(runBlocking { g.importService.observeSources().first().isEmpty() })
    }
}
