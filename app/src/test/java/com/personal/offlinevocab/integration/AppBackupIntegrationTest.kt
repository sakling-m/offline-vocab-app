package com.personal.offlinevocab.integration

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.core.model.UnitRange
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.settings.ui.SettingsRoute
import com.personal.offlinevocab.feature.settings.ui.SettingsTags
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.SettingsTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A15 备份集成回归（数据面）：在接线后的真实 AppContainer（BackupServiceImpl + SettingsRepositoryImpl +
 * A04 仓库 + 固定时钟）上执行 导出 JSON v3 → precheck → 破坏数据 → REPLACE 导入 → 校验往返；
 * 同时验证：备份不含扩展词典正文与在线缓存、导入不删除词典正文/不清在线缓存、旧版本（schema_version=2）被拒绝且不改数据。
 */
@RunWith(RobolectricTestRunner::class)
class AppBackupServiceIntegrationTest {

    private lateinit var g: IntegrationGraph

    @Before
    fun setUp() {
        g = IntegrationGraph.create()
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun backupV3_export_precheck_replaceImport_roundTripsAllUserData_viaWiredAppContainer() {
        val seed = seedRichIntegrationData(g)
        val c = g.container

        val exported = runBlocking { c.backupService.export(includeLookupHistory = true) }
        assertEquals(3, exported.schemaVersion)
        assertEquals("offline-vocab-backup-20261220-1000.json", exported.fileName)
        val root = JSONObject(exported.json)
        assertEquals(3, root.getInt("schema_version"))
        assertEquals(1, root.getJSONArray("dict_sources").length())
        assertEquals(2, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertTrue(exported.json.contains("zzznew"))
        assertTrue(exported.json.contains("自定义新词释义"))
        // 不备份扩展词典正文与在线缓存。
        assertFalse(root.has("dict_entry"))
        assertFalse(root.has("dict_entries"))
        assertFalse(root.has("online_lookup_cache"))
        assertFalse(exported.json.contains("adj. 好的"))
        assertFalse(exported.json.contains("online-cache-marker"))

        val precheck = runBlocking { c.backupService.precheck(exported.json) }
        assertTrue(precheck.errors.toString(), precheck.valid)
        assertEquals(3, precheck.schemaVersion)
        assertEquals(1, precheck.counts.customBooks)
        assertEquals(2, precheck.counts.customBookWords)
        assertEquals(1, precheck.counts.dictSources)
        assertEquals(2, precheck.counts.lookupFavorites)
        assertTrue(precheck.counts.studyStates >= 2)

        // 破坏/清空当前用户数据（保留扩展词典与在线缓存）。
        runBlocking {
            c.bookRepository.deleteCustomBook(seed.customBookId)
            c.settingsRepository.resetToDefaults()
            c.studyRepository.resumeLearning(4L)
            c.notebookRepository.removeFromNotebook(2L)
            c.notebookRepository.removeFromNotebook(seed.importWordId)
            c.notebookRepository.observeAllNotes().first().forEach { c.notebookRepository.deleteNote(it.note.id) }
            c.lookupRepository.clearHistory()
            c.lookupRepository.removeFavorite("apple")
            c.lookupRepository.removeFavorite("good")
        }
        runBlocking {
            assertFalse(c.studyRepository.getStudyState(4L)!!.isMastered)
            assertEquals(0, c.notebookRepository.observeNotebookCount().first())
            assertEquals(0, c.lookupRepository.observeHistory().first().size)
            assertEquals(0, c.lookupRepository.observeFavorites().first().size)
            assertEquals(20, c.settingsRepository.getSettings().dailyNew)
            // 词典正文与在线缓存仍在。
            assertTrue(c.lookupRepository.queryExtensionDicts("well").any { it.entry.headword == "good" })
            assertNotNull(c.lookupRepository.getOnlineCache("online-cache-marker"))
        }

        val imported = runBlocking { c.backupService.import(exported.json, BackupImportMode.REPLACE) }
        assertTrue(imported.errors.toString(), imported.success)
        assertEquals(BackupImportMode.REPLACE, imported.mode)

        runBlocking {
            val s = c.settingsRepository.getSettings()
            assertEquals(35, s.dailyNew)
            assertEquals(300, s.dailyReviewLimit)
            assertEquals(ThemeMode.DARK, s.themeMode)
            assertEquals(1.15f, s.fontScale, 0.0001f)
            assertEquals("serif", s.fontFamily)
            assertEquals(1.25f, s.speechRate, 0.0001f)
            assertEquals(6, s.listenIntervalSeconds)
            assertTrue(s.onlineLookupAuto)

            val activePlan = c.bookRepository.getActiveBookPlan()
            assertNotNull(activePlan)
            assertEquals("我的词书", activePlan!!.book.name)
            assertEquals(2, activePlan.book.total)
            val customWords = c.bookRepository.getBookWords(activePlan.book.id).map { it.word.spelling }
            assertTrue(customWords.containsAll(listOf("apple", "zzznew")))
            assertEquals("自定义新词释义", c.wordRepository.findWordBySpelling("zzznew")?.translation)
            assertTrue(c.studyRepository.getStudyState(4L)!!.isMastered)
            assertEquals(2, c.notebookRepository.observeNotebookCount().first())
            assertEquals(3, c.notebookRepository.observeAllNotes().first().size)
            assertEquals(2, c.lookupRepository.observeHistory().first().size)
            assertEquals(2, c.lookupRepository.observeFavorites().first().size)
            assertEquals(UnitRange(2, 4), c.bookRepository.getUnitRange(1L))

            // 扩展词典元数据恢复且正文保留；在线缓存未被清空/覆盖。
            val sources = c.lookupRepository.observeDictSources().first()
            assertTrue(sources.any { it.title == "我的词典" && it.entryCount == 1 })
            assertTrue(c.lookupRepository.queryExtensionDicts("well").any { it.entry.headword == "good" })
            val cache = c.lookupRepository.getOnlineCache("online-cache-marker")
            assertNotNull(cache)
            assertEquals("{\"query\":\"online-cache-marker\"}", cache!!.resultJson)
        }

        // 旧版本（schema_version=2）明确拒绝，不改动任何数据。
        val oldJson = JSONObject(exported.json).put("schema_version", 2).toString()
        val oldPrecheck = runBlocking { c.backupService.precheck(oldJson) }
        assertFalse(oldPrecheck.valid)
        assertTrue(oldPrecheck.errors.isNotEmpty())
        assertEquals(2, oldPrecheck.schemaVersion)
        val oldImport = runBlocking { c.backupService.import(oldJson, BackupImportMode.REPLACE) }
        assertFalse(oldImport.success)
        assertTrue(oldImport.errors.isNotEmpty())
        runBlocking {
            assertEquals(35, c.settingsRepository.getSettings().dailyNew)
            assertEquals("我的词书", c.bookRepository.getActiveBookPlan()?.book?.name)
            assertEquals(2, c.notebookRepository.observeNotebookCount().first())
        }
    }
}

/**
 * A15 备份集成回归（UI 面）：经接线后的 SettingsRoute（注入 AppContainer 的 settingsRepository /
 * backupService / lookupRepository / clock）+ 内存文件网关，完成导出 → 改变数据 → 预检 → REPLACE 二次确认 → 导入恢复。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h4200dp-mdpi")
class AppBackupUiIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var g: IntegrationGraph
    private lateinit var gateway: InMemoryBackupFileGateway
    private var customBookId: Long = 0L

    @Before
    fun setUp() {
        g = IntegrationGraph.create()
        customBookId = seedRichIntegrationData(g).customBookId
        gateway = InMemoryBackupFileGateway()
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun exportThenImportThroughSettingsRoute_usesWiredAppContainerServices() {
        composeRule.setContent {
            SettingsTheme(repository = g.container.settingsRepository) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    SettingsRoute(
                        settingsRepository = g.container.settingsRepository,
                        backupService = g.container.backupService,
                        onOpenAbout = {},
                        lookupRepository = g.container.lookupRepository,
                        clock = g.container.clock,
                        fileGateway = gateway,
                    )
                }
            }
        }
        composeRule.waitForTag(SettingsTags.CONTENT, 20_000)

        composeRule.clickTag(SettingsTags.BACKUP_EXPORT, scroll = true)
        composeRule.waitForCondition(20_000) { gateway.written.size == 1 }
        composeRule.waitForTag(SettingsTags.BACKUP_EXPORT_RESULT)
        assertEquals(
            listOf("offline-vocab-backup-20261220-1000.json"),
            gateway.pickExportNames,
        )
        val json = gateway.written.single().second
        val root = JSONObject(json)
        assertEquals(3, root.getInt("schema_version"))
        assertTrue(json.contains("zzznew"))
        assertFalse(json.contains("adj. 好的"))
        assertFalse(json.contains("online-cache-marker"))

        // 导出后改动数据：每日新词 35→7，删除自定义词书。
        runBlocking {
            g.container.settingsRepository.setDailyNew(7)
            g.container.bookRepository.deleteCustomBook(customBookId)
        }
        composeRule.waitForCondition { runBlocking { g.container.settingsRepository.getSettings().dailyNew == 7 } }

        gateway.files["content://test/import.json"] = json
        gateway.importPick = "content://test/import.json"
        composeRule.clickTag(SettingsTags.BACKUP_IMPORT, scroll = true)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK, 20_000)
        // BACKUP_PRECHECK 在 PRECHECKING 与 PRECHECK_READY 阶段均存在：等待模式选项与确认按钮就绪后再点击。
        composeRule.waitForTag(SettingsTags.backupModeOption(BackupImportMode.REPLACE), 20_000)
        composeRule.clickTag(SettingsTags.backupModeOption(BackupImportMode.REPLACE), scroll = true)
        composeRule.waitForTag(SettingsTags.BACKUP_CONFIRM_IMPORT, 20_000)
        composeRule.clickTag(SettingsTags.BACKUP_CONFIRM_IMPORT, scroll = true)
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
        composeRule.waitForTag(SettingsTags.BACKUP_REPORT, 20_000)

        composeRule.waitForCondition(20_000) {
            runBlocking { g.container.settingsRepository.getSettings().dailyNew == 35 }
        }
        runBlocking {
            val plan = g.container.bookRepository.getActiveBookPlan()
            assertNotNull(plan)
            assertEquals("我的词书", plan!!.book.name)
            assertTrue(g.container.studyRepository.getStudyState(4L)!!.isMastered)
            assertTrue(g.container.lookupRepository.queryExtensionDicts("well").any { it.entry.headword == "good" })
        }
    }
}
