package com.personal.offlinevocab.feature.settings.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.feature.library.LibraryTags
import com.personal.offlinevocab.feature.settings.FakeBackupFileGateway
import com.personal.offlinevocab.feature.settings.SETTINGS_T0
import com.personal.offlinevocab.feature.settings.SettingsGraph
import com.personal.offlinevocab.feature.settings.backup.BackupFileGateway
import com.personal.offlinevocab.feature.settings.current
import com.personal.offlinevocab.feature.settings.existsTag
import com.personal.offlinevocab.feature.settings.seedRichGraph
import com.personal.offlinevocab.feature.settings.seedRichSettingsData
import com.personal.offlinevocab.feature.settings.seedSettingsBase
import com.personal.offlinevocab.feature.settings.waitForTag
import com.personal.offlinevocab.feature.settings.waitForTagText
import com.personal.offlinevocab.feature.settings.waitUntilIdle
import com.personal.offlinevocab.ui.components.LiquidGlassBackground
import com.personal.offlinevocab.ui.theme.SettingsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import java.io.IOException

/**
 * A14b 备份 UI 流程 Robolectric + Compose 测试（真实 SettingsRoute/SettingsViewModel + 真实 BackupServiceImpl +
 * 内存 Room + 真实仓库；文件 IO 使用可注入 FakeBackupFileGateway）：
 * 导出成功/取消/IO 失败、含/不含查词历史、导入预检摘要、REPLACE/MERGE 模式与二次确认（取消/确认）、
 * 成功统计与错误报告、旧版本/未来版本/畸形 JSON 明确报错且数据不变、读取失败/取消选择。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w420dp-h4200dp-mdpi")
class SettingsBackupScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: SettingsGraph
    private lateinit var gateway: FakeBackupFileGateway

    @Before
    fun setUp() {
        g = SettingsGraph(context)
        seedSettingsBase(g)
        gateway = FakeBackupFileGateway()
    }

    @After
    fun tearDown() {
        g.close()
    }

    private fun setSettingsContent(repository: SettingsRepository = g.settings) {
        composeRule.setContent {
            SettingsTheme(g.settings) {
                LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
                    SettingsRoute(
                        settingsRepository = repository,
                        backupService = g.backup,
                        onOpenAbout = {},
                        lookupRepository = g.lookup,
                        clock = g.clock,
                        ioDispatcher = Dispatchers.IO,
                        fileGateway = gateway,
                    )
                }
            }
        }
        composeRule.waitForTag(SettingsTags.CONTENT)
    }

    private fun clickTag(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun queueImportFile(handle: String, name: String, content: String) {
        gateway.files[handle] = content
        gateway.names[handle] = name
        gateway.importPick = handle
    }

    // ---------------------------------------------------------------- 导出

    @Test
    fun export_success_showsResultAndWritesJsonThroughGateway() {
        seedRichSettingsData(g)
        gateway.exportPick = "content://fake/export"
        gateway.names[gateway.exportPick!!] = "offline-vocab-backup-20261220-1000.json"
        setSettingsContent()

        clickTag(SettingsTags.BACKUP_EXPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_EXPORT_RESULT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "备份已导出", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_EXPORT_RESULT, "导出完成", substring = true)
        composeRule.waitForTagText(
            SettingsTags.BACKUP_EXPORT_RESULT,
            "offline-vocab-backup-20261220-1000.json",
            substring = true,
        )
        assertEquals(listOf("offline-vocab-backup-20261220-1000.json"), gateway.pickExportNames)
        assertEquals(1, gateway.written.size)
        val written = gateway.written.single().second
        val root = JSONObject(written)
        assertEquals(3, root.getInt("schema_version"))
        assertEquals(2, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertEquals(2, root.getJSONArray("dict_sources").length())
        assertFalse(written.contains("dict_entry"))
        assertFalse(written.contains("online_lookup_cache"))
        composeRule.waitForTagText(SettingsTags.BACKUP_EXPORT_RESULT, "19 项", substring = true)
    }

    @Test
    fun export_withoutLookupHistory_writesEmptyHistoryButKeepsFavoritesAndDictMetadata() {
        seedRichSettingsData(g)
        setSettingsContent()

        clickTag(SettingsTags.toggleOption(SettingsTags.TOGGLE_BACKUP_INCLUDE_HISTORY, false))
        composeRule.waitForIdle()
        clickTag(SettingsTags.BACKUP_EXPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_EXPORT_RESULT)
        val root = JSONObject(gateway.written.single().second)
        assertFalse(root.getBoolean("include_lookup_history"))
        assertEquals(0, root.getJSONArray("lookup_history").length())
        assertEquals(2, root.getJSONArray("lookup_favorites").length())
        assertEquals(2, root.getJSONArray("dict_sources").length())
        composeRule.waitForTagText(SettingsTags.BACKUP_EXPORT_RESULT, "0 条", substring = true)
    }

    @Test
    fun export_canceledByPicker_showsCancelNoticeAndWritesNothing() {
        setSettingsContent()
        gateway.exportPick = null
        clickTag(SettingsTags.BACKUP_EXPORT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "已取消保存备份", substring = true)
        assertTrue(gateway.written.isEmpty())
        composeRule.onNodeWithTag(SettingsTags.BACKUP_EXPORT_RESULT).assertDoesNotExist()
        composeRule.waitUntilIdle {
            composeRule.onNodeWithTag(SettingsTags.BACKUP_EXPORT).assertIsEnabled()
            true
        }
    }

    @Test
    fun export_ioFailure_showsError_andCanRetry() {
        setSettingsContent()
        gateway.writeError = IOException("disk full")
        clickTag(SettingsTags.BACKUP_EXPORT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "导出失败", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_EXPORT_ERROR, "disk full", substring = true)
        composeRule.onNodeWithTag(SettingsTags.BACKUP_EXPORT_RESULT).assertDoesNotExist()
        assertTrue(gateway.written.isEmpty())

        gateway.writeError = null
        clickTag(SettingsTags.BACKUP_EXPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_EXPORT_RESULT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "备份已导出", substring = true)
        assertEquals(1, gateway.written.size)
    }

    // ---------------------------------------------------------------- 导入：预检与确认

    @Test
    fun importReplace_precheckSummary_confirmDialogCancelThenConfirm_appliesReplace() {
        seedRichSettingsData(g)
        val backupJson = runBlocking { g.backup.export().json }
        // 额外写入一条历史，若替换导入执行则会被清除；用于验证“取消确认”不改动数据。
        runBlocking {
            g.clock.current = SETTINGS_T0 - 500
            g.lookup.recordLookup("stay_marker")
            g.clock.current = SETTINGS_T0
        }
        queueImportFile("content://fake/import1", "my-backup.json", backupJson)
        setSettingsContent()

        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_SUMMARY, "校验通过 · JSON v3", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK, "my-backup.json", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK, "学习状态", substring = true)
        composeRule.onNodeWithTag(SettingsTags.BACKUP_CONFIRM_IMPORT).performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag(SettingsTags.BACKUP_CANCEL_PENDING).performScrollTo().assertIsEnabled()
        assertTrue(runBlocking { g.db.lookupHistoryDao().count() } == 3)

        // 选择替换模式并打开确认对话框，取消后数据不变。
        clickTag(SettingsTags.backupModeOption(BackupImportMode.REPLACE))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SettingsTags.backupModeOption(BackupImportMode.REPLACE)).assertIsSelected()
        clickTag(SettingsTags.BACKUP_CONFIRM_IMPORT)
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithText("确认替换全部数据？").assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CANCEL).performClick()
        composeRule.waitUntilIdle { !composeRule.existsTag(LibraryTags.DIALOG) }
        assertEquals(3, runBlocking { g.db.lookupHistoryDao().count() })
        composeRule.onNodeWithTag(SettingsTags.BACKUP_PRECHECK).assertExists()
        composeRule.onNodeWithTag(SettingsTags.BACKUP_REPORT).assertDoesNotExist()

        // 再次确认 → 单事务替换导入成功。
        clickTag(SettingsTags.BACKUP_CONFIRM_IMPORT)
        composeRule.waitForTag(LibraryTags.DIALOG)
        composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
        composeRule.waitForTag(SettingsTags.BACKUP_REPORT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "备份导入完成（替换导入）", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_REPORT, "导入完成（替换导入）", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_REPORT, "设置项", substring = true)
        assertEquals(2, runBlocking { g.db.lookupHistoryDao().count() })
        assertTrue(runBlocking { g.db.lookupHistoryDao().getAll() }.none { it.query == "stay_marker" })
        assertEquals(35, g.settings.current().dailyNew)
        assertTrue(runBlocking { g.db.bookDao().getCustomBooks() }.any { it.name == "我的词书" })

        clickTag(SettingsTags.BACKUP_CANCEL_PENDING)
        composeRule.waitUntilIdle { !composeRule.existsTag(SettingsTags.BACKUP_REPORT) }
    }

    @Test
    fun importMerge_defaultMode_confirmDialog_appliesMergeKeepingExistingData() {
        val source = SettingsGraph(context)
        try {
            seedRichGraph(source)
            val backupJson = runBlocking { source.backup.export().json }
            runBlocking {
                g.clock.current = SETTINGS_T0 - 400
                g.lookup.recordLookup("keep_me")
                g.lookup.addFavorite("keep_me")
                g.clock.current = SETTINGS_T0
            }
            queueImportFile("content://fake/merge.json", "merge-backup.json", backupJson)
            setSettingsContent()

            clickTag(SettingsTags.BACKUP_IMPORT)
            composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK)
            composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_SUMMARY, "校验通过", substring = true)
            // 默认合并模式。
            composeRule.onNodeWithTag(SettingsTags.backupModeOption(BackupImportMode.MERGE)).assertIsSelected()
            clickTag(SettingsTags.BACKUP_CONFIRM_IMPORT)
            composeRule.waitForTag(LibraryTags.DIALOG)
            composeRule.onNodeWithText("确认合并导入？").assertIsDisplayed()
            composeRule.onNodeWithTag(LibraryTags.DIALOG_CONFIRM).performClick()
            composeRule.waitForTag(SettingsTags.BACKUP_REPORT)
            composeRule.waitForTagText(SettingsTags.NOTICE, "备份导入完成（合并导入）", substring = true)
            composeRule.waitForTagText(SettingsTags.BACKUP_REPORT, "导入完成（合并导入）", substring = true)

            // 既有数据保留 + 备份数据合并。
            val historyQueries = runBlocking { g.db.lookupHistoryDao().getAll().map { it.query } }.toSet()
            assertEquals(setOf("keep_me", "apple", "cancel"), historyQueries)
            val favoriteQueries = runBlocking { g.db.lookupFavoriteDao().getAll().map { it.query } }.toSet()
            assertEquals(setOf("keep_me", "apple", "good"), favoriteQueries)
            assertEquals(35, g.settings.current().dailyNew)
            assertTrue(runBlocking { g.db.bookDao().getCustomBooks() }.any { it.name == "我的词书" })
        } finally {
            source.close()
        }
    }

    @Test
    fun import_invalidOldFutureMalformed_showsExplicitErrors_andKeepsDataUnchanged() {
        seedRichSettingsData(g)
        val baseJson = runBlocking { g.backup.export().json }
        setSettingsContent()
        val beforeSettings = g.settings.current()
        val beforeHistory = runBlocking { g.db.lookupHistoryDao().count() }
        val beforeNotes = runBlocking { g.db.noteDao().count() }
        val beforeCustomBooks = runBlocking { g.db.bookDao().getCustomBooks().size }

        // 旧版本 v2
        val oldJson = JSONObject(baseJson).apply { put("schema_version", 2) }.toString()
        queueImportFile("content://fake/old.json", "old-v2.json", oldJson)
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK_ERRORS)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_ERRORS, "旧版本", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_ERRORS, "schema_version=2", substring = true)
        composeRule.waitForTagText(SettingsTags.NOTICE, "备份校验未通过，现有数据未改动", substring = true)
        assertEquals(beforeSettings, g.settings.current())
        assertEquals(beforeHistory, runBlocking { g.db.lookupHistoryDao().count() })
        assertEquals(beforeNotes, runBlocking { g.db.noteDao().count() })
        assertEquals(beforeCustomBooks, runBlocking { g.db.bookDao().getCustomBooks().size })
        clickTag(SettingsTags.BACKUP_CANCEL_PENDING)
        composeRule.waitUntilIdle { !composeRule.existsTag(SettingsTags.BACKUP_PRECHECK) }

        // 未来版本 v4
        val futureJson = JSONObject(baseJson).apply { put("schema_version", 4) }.toString()
        queueImportFile("content://fake/future.json", "future-v4.json", futureJson)
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK_ERRORS)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_ERRORS, "未来版本", substring = true)
        assertEquals(beforeSettings, g.settings.current())
        assertEquals(beforeHistory, runBlocking { g.db.lookupHistoryDao().count() })
        clickTag(SettingsTags.BACKUP_CANCEL_PENDING)
        composeRule.waitUntilIdle { !composeRule.existsTag(SettingsTags.BACKUP_PRECHECK) }

        // 畸形 JSON
        queueImportFile("content://fake/broken.json", "broken.json", "{not-json")
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK_ERRORS)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_ERRORS, "不是有效的 JSON", substring = true)
        assertEquals(beforeSettings, g.settings.current())
        assertEquals(beforeNotes, runBlocking { g.db.noteDao().count() })
        clickTag(SettingsTags.BACKUP_CANCEL_PENDING)
        composeRule.waitUntilIdle { !composeRule.existsTag(SettingsTags.BACKUP_PRECHECK) }

        // 结构非法（未知设置键）
        val badSettingJson = JSONObject(baseJson).apply {
            getJSONObject("settings").put("unknown_key", "1")
        }.toString()
        queueImportFile("content://fake/bad-setting.json", "bad-setting.json", badSettingJson)
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTag(SettingsTags.BACKUP_PRECHECK_ERRORS)
        composeRule.waitForTagText(SettingsTags.BACKUP_PRECHECK_ERRORS, "未知设置项", substring = true)
        assertEquals(beforeSettings, g.settings.current())
    }

    @Test
    fun import_canceledPickerOrReadFailure_showsNoticeAndKeepsDataUnchanged() {
        seedRichSettingsData(g)
        setSettingsContent()
        val beforeSettings = g.settings.current()
        val beforeHistory = runBlocking { g.db.lookupHistoryDao().count() }

        // 取消选择文件
        gateway.importPick = null
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "已取消选择备份文件", substring = true)
        composeRule.onNodeWithTag(SettingsTags.BACKUP_PRECHECK).assertDoesNotExist()
        composeRule.onNodeWithTag(SettingsTags.BACKUP_REPORT).assertDoesNotExist()
        assertEquals(beforeSettings, g.settings.current())
        assertEquals(beforeHistory, runBlocking { g.db.lookupHistoryDao().count() })

        // 读取文件 IO 失败
        gateway.importPick = "content://fake/unreadable.json"
        gateway.names[gateway.importPick!!] = "unreadable.json"
        gateway.readError = IOException("permission denied")
        clickTag(SettingsTags.BACKUP_IMPORT)
        composeRule.waitForTagText(SettingsTags.NOTICE, "导入失败，现有数据未改动", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_REPORT_ERRORS, "读取备份文件失败", substring = true)
        composeRule.waitForTagText(SettingsTags.BACKUP_REPORT_ERRORS, "permission denied", substring = true)
        assertEquals(beforeSettings, g.settings.current())
        assertEquals(beforeHistory, runBlocking { g.db.lookupHistoryDao().count() })
        clickTag(SettingsTags.BACKUP_CANCEL_PENDING)
        composeRule.waitUntilIdle { !composeRule.existsTag(SettingsTags.BACKUP_REPORT) }
    }
}
