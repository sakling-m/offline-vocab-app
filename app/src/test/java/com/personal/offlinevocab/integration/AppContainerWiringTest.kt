package com.personal.offlinevocab.integration

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.importer.DictImportProgress
import com.personal.offlinevocab.core.importer.DictImporter
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.network.OnlineLookupConfig
import com.personal.offlinevocab.di.AppContainer
import com.personal.offlinevocab.di.DictionaryBootstrap
import com.personal.offlinevocab.di.DictionaryBootstrapState
import com.personal.offlinevocab.ui.nav.BottomTab
import com.personal.offlinevocab.ui.nav.FULL_SCREEN_ROUTES
import com.personal.offlinevocab.ui.nav.Routes
import com.personal.offlinevocab.ui.nav.dictionaryProgressText
import com.personal.offlinevocab.ui.nav.tabForRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/**
 * A15 AppContainer 统一接线 + 首启词典导入门卫测试（Robolectric，无 Compose）：
 * - 注入内存 Room 的真实 AppContainer 暴露全部仓库/调度器/备份服务/扩展词典服务，共享时钟与 SpeechPlayer；
 * - 默认在线查词依赖保持禁用（不联网、入口隐藏）；
 * - 生产构造（默认文件库 + 真实 `dict/dict.db`）在后台线程完成首启导入并进入 Ready，
 *   幂等且自动补齐 onboarding_done 与生词本虚拟词书；
 * - 底部导航路由映射与全屏路由集合、词典进度文案纯函数。
 */
@RunWith(RobolectricTestRunner::class)
class AppContainerWiringTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun container_wiresAllRepositoriesServicesAndSharedSingletons() {
        val g = IntegrationGraph.create()
        val c = g.container
        try {
            assertTrue(c.clock === g.clock)
            assertTrue(c.db === g.db)
            assertTrue(c.speechPlayer === g.speechPlayer)
            assertEquals(g.clock.zoneId(), c.clock.zoneId())

            // 时钟驱动的真实仓库链路（内存 Room + A04 实现 + A05 FsrsScheduler）。
            seedIntegrationBase(g)
            runBlocking {
                val settings = c.settingsRepository.getSettings()
                assertEquals(AppSettings.DEFAULTS.dailyNew, settings.dailyNew)
                assertEquals(1L, settings.activeBookId)
                assertEquals("apple", c.wordRepository.findWordBySpelling("apple")?.spelling)
                assertEquals("四级", c.bookRepository.getBook(1L)?.name)
                assertEquals(1, c.notebookRepository.observeNotebookCount().first())
                val due = c.studyRepository.getDueWords(10)
                assertTrue(due.any { it.word.id == 1L })
                // 写入一条复习记录走 StudyRepository + FsrsScheduler。
                val result = c.studyRepository.applyReview(1L, Rating.GOOD, 1000)
                assertEquals(Rating.GOOD, result.log.rating)
                // 共享时钟：导出的备份文件名时间取自容器时钟（Asia/Shanghai 2026-12-20 10:00）。
                val exported = c.backupService.export(includeLookupHistory = true)
                assertEquals(3, exported.schemaVersion)
                assertEquals("offline-vocab-backup-20261220-1000.json", exported.fileName)
                val appVersion = org.json.JSONObject(exported.json).getString("app_version")
                assertTrue(appVersion.isNotBlank())
                // A11a 服务基于同一 LookupRepository。
                assertTrue(c.extensionImportService.managementSnapshot().sources.isEmpty())
                assertTrue(c.wordRepository.searchByPrefix("ap", 10).map { it.spelling }.containsAll(listOf("apple", "apply")))
            }
        } finally {
            g.close()
        }
    }

    @Test
    fun defaultOnlineLookupDependencies_areDisabled_andNeverUseNetwork() {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val speech = RecordingSpeechPlayer()
        val container = AppContainer(
            app = app,
            clock = IntegrationFakeClock(),
            db = db,
            speechPlayer = speech,
            startDictionaryImport = false,
        )
        try {
            val deps = container.onlineLookupDependencies
            assertFalse(deps.dataSource.isAvailable)
            assertEquals(OnlineLookupConfig.DEFAULT_SOURCE_NAME, deps.dataSource.sourceName)
            val config = deps.config
            assertNotNull(config)
            assertFalse(config!!.enabled)
            assertTrue(DictionaryBootstrapState.Ready === container.dictionaryBootstrap.state.value)
        } finally {
            container.release()
            db.close()
        }
    }

    @Test
    fun productionContainer_importsDictionaryOffMainThread_andBecomesReadyWithSeedData() {
        val speech = RecordingSpeechPlayer()
        // 默认参数：Room 文件库（vocab.db + ALL_MIGRATIONS）、真实 DictImporter + 首启导入、默认禁用在线依赖。
        val container = AppContainer(app = app, clock = IntegrationFakeClock(), speechPlayer = speech)
        try {
            val ready = runBlocking {
                withTimeout(90_000) {
                    container.dictionaryBootstrap.state.first { it is DictionaryBootstrapState.Ready || it is DictionaryBootstrapState.Failed }
                }
            }
            assertTrue("期望首启导入成功，实际=$ready", ready is DictionaryBootstrapState.Ready)

            val wordCount = runBlocking { container.db.wordDao().countWords() }
            val bookCount = runBlocking { container.db.bookDao().countBooks() }
            assertEquals(14_930, wordCount)
            // 8 本内置词书 + 首启附加动作创建的生词本虚拟词书（code = notebook）。
            assertEquals(9, bookCount)
            runBlocking {
                // 首启附加动作：onboarding_done=true、生词本虚拟词书已建立。
                assertTrue(container.settingsRepository.getSettings().onboardingDone)
                val notebookBook = container.bookRepository.getBookByCode("notebook")
                assertNotNull(notebookBook)
                assertTrue(notebookBook!!.isNotebook)
                assertNotNull(container.wordRepository.findWordBySpelling("cancel"))
                // 再次 importIfNeeded 幂等返回 AlreadyImported。
                val outcome = container.dictImporter.importIfNeeded()
                assertTrue(outcome is com.personal.offlinevocab.core.importer.DictImportOutcome.AlreadyImported)
            }
        } finally {
            container.release()
            container.db.close()
        }
    }

    @Test
    fun dictionaryBootstrap_reportsFailureInBackground_andRetrySucceeds() {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        var attempts = 0
        val importer = DictImporter(
            context = app,
            db = db,
            clock = IntegrationFakeClock(),
            assetOpener = {
                attempts++
                if (attempts == 1) throw IOException("模拟磁盘不足")
                app.assets.open(it)
            },
        )
        val bootstrap = DictionaryBootstrap.create(importer)
        try {
            val failed = runBlocking {
                withTimeout(30_000) {
                    bootstrap.state.first {
                        it is DictionaryBootstrapState.Failed || it is DictionaryBootstrapState.Ready
                    }
                }
            }
            assertTrue("首次导入应失败，实际=$failed", failed is DictionaryBootstrapState.Failed)
            assertTrue((failed as DictionaryBootstrapState.Failed).message.contains("模拟磁盘不足"))
            assertEquals(1, attempts)

            bootstrap.retry()
            val ready = runBlocking {
                withTimeout(90_000) {
                    bootstrap.state.first {
                        it is DictionaryBootstrapState.Ready || it is DictionaryBootstrapState.Failed
                    }
                }
            }
            assertTrue("重试后应成功，实际=$ready", ready is DictionaryBootstrapState.Ready)
            assertEquals(2, attempts)
            assertEquals(14_930, runBlocking { db.wordDao().countWords() })
        } finally {
            bootstrap.close()
            db.close()
        }
    }

    @Test
    fun navigationHelpers_mapTopLevelAndChildRoutesToBottomTabs() {
        assertEquals(BottomTab.HOME, tabForRoute(Routes.HOME))
        assertEquals(BottomTab.BOOKS, tabForRoute(Routes.BOOKS))
        assertEquals(BottomTab.BOOKS, tabForRoute(Routes.BOOK_IMPORT))
        assertEquals(BottomTab.BOOKS, tabForRoute(Routes.BOOK_PLAN_PATTERN))
        assertEquals(BottomTab.NOTEBOOK, tabForRoute(Routes.NOTEBOOK))
        assertEquals(BottomTab.NOTEBOOK, tabForRoute(Routes.NOTES))
        assertEquals(BottomTab.SETTINGS, tabForRoute(Routes.SETTINGS))
        assertEquals(BottomTab.SETTINGS, tabForRoute(Routes.ABOUT))
        assertEquals(null, tabForRoute(Routes.WORD_PATTERN))
        assertEquals(null, tabForRoute(Routes.WORD_LIST_PATTERN))
        assertEquals(null, tabForRoute(Routes.LOOKUP_PATTERN))
        assertEquals(null, tabForRoute(Routes.LEARN))
        assertEquals(null, tabForRoute(Routes.REVIEW))
        assertEquals(setOf(Routes.LEARN, Routes.REVIEW), FULL_SCREEN_ROUTES)
    }

    @Test
    fun dictionaryProgressText_formatsTablePercentAndCounts() {
        assertEquals("正在准备…", dictionaryProgressText(null))
        assertEquals(
            "正在导入单词 50%（250/500）",
            dictionaryProgressText(DictImportProgress("word", 250, 500)),
        )
        assertEquals(
            "正在导入词形 100%（10/10）",
            dictionaryProgressText(DictImportProgress("word_form", 10, 10)),
        )
        assertEquals(
            "正在导入词根 0%（0/611）",
            dictionaryProgressText(DictImportProgress("word_root", 0, 611)),
        )
    }
}
