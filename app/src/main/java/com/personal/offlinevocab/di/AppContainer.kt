package com.personal.offlinevocab.di

import android.app.Application
import androidx.room.Room
import com.personal.offlinevocab.core.audio.AndroidSpeechPlayer
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.importer.DictImporter
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BackupService
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.LookupRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import com.personal.offlinevocab.core.scheduler.Scheduler
import com.personal.offlinevocab.feature.lookup.data.ExtensionDictionaryImportService
import com.personal.offlinevocab.feature.lookup.online.OnlineLookupDependencies
import com.personal.offlinevocab.feature.settings.backup.BackupServiceImpl
import com.personal.offlinevocab.feature.settings.domain.AboutInfo
import kotlinx.coroutines.CancellationException

/**
 * 手动依赖注入容器（A00 建骨架；A15 统一接线）。
 *
 * 所有依赖均为进程级单例：
 * - Room：`Room.databaseBuilder(...).addMigrations(*AppDatabase.ALL_MIGRATIONS)`（禁止破坏性迁移，
 *   库名与 [AppDatabase.NAME] 一致）；
 * - 共享 [AppClock]（生产为 [SystemAppClock]）与真实 [FsrsScheduler]（时区与时钟一致）；
 * - A04 仓库实现、A11a 扩展词典导入服务、A14b 备份服务（`appVersion` 读取 PackageManager，失败回退 `0.1.0`）；
 * - 共享 [SpeechPlayer]（[AndroidSpeechPlayer]，**主线程**构造；各页面使用 `releaseOnDispose = false`）；
 * - A12 在线查词依赖默认 [OnlineLookupDependencies.createDefault]（禁用数据源、不联网、入口隐藏）；
 * - 首启词典导入 [DictionaryBootstrap]（后台执行，失败可重试，幂等）。
 *
 * 后 5 个构造参数仅供测试/调试注入：生产调用 `AppContainer(app)` 使用默认值。
 */
class AppContainer(
    private val app: Application,
    val clock: AppClock = SystemAppClock(),
    val db: AppDatabase = createDatabase(app),
    val speechPlayer: SpeechPlayer = AndroidSpeechPlayer(app),
    val onlineLookupDependencies: OnlineLookupDependencies = OnlineLookupDependencies.createDefault(app),
    startDictionaryImport: Boolean = true,
) {
    /** 排期算法：真实 FSRS-6，时区与共享时钟一致。 */
    val scheduler: Scheduler = FsrsScheduler(zoneId = clock.zoneId())

    val settingsRepository: SettingsRepository = SettingsRepositoryImpl(db.settingDao())

    val bookRepository: BookRepository = BookRepositoryImpl(
        db,
        db.bookDao(),
        db.studyDao(),
        db.wordDao(),
        db.notebookDao(),
        settingsRepository,
        clock,
    )

    val studyRepository: StudyRepository = StudyRepositoryImpl(
        db,
        db.studyDao(),
        db.reviewLogDao(),
        db.dailyStatDao(),
        db.bookDao(),
        db.metaDao(),
        settingsRepository,
        bookRepository,
        scheduler,
        clock,
    )

    val wordRepository: WordRepository = WordRepositoryImpl(
        db.wordDao(),
        db.bookDao(),
        db.studyDao(),
        db.notebookDao(),
        db.noteDao(),
        db.reviewLogDao(),
        clock,
    )

    val notebookRepository: NotebookRepository = NotebookRepositoryImpl(
        db,
        db.notebookDao(),
        db.noteDao(),
        db.wordDao(),
        db.studyDao(),
        db.bookDao(),
        db.reviewLogDao(),
        clock,
    )

    val lookupRepository: LookupRepository = LookupRepositoryImpl(
        db,
        db.dictDao(),
        db.lookupHistoryDao(),
        db.lookupFavoriteDao(),
        db.onlineCacheDao(),
        clock,
    )

    val extensionImportService: ExtensionDictionaryImportService =
        ExtensionDictionaryImportService(lookupRepository, clock)

    val dictImporter: DictImporter = DictImporter(app, db, clock)

    val backupService: BackupService = BackupServiceImpl(
        db = db,
        settingsRepository = settingsRepository,
        clock = clock,
        appVersion = readAppVersionName(app),
    )

    /** 首启词典导入状态机（后台线程导入；Ready 后页面才展示词库数据）。 */
    val dictionaryBootstrap: DictionaryBootstrap =
        if (startDictionaryImport) {
            DictionaryBootstrap.create(
                importer = dictImporter,
                onImported = {
                    // 没有独立引导页（见 A15 报告）：首启词典就绪即视为初始化完成；
                    // 并确保生词本虚拟词书存在（A04 的 observeBooks 本身不创建该行）。
                    try {
                        if (!settingsRepository.getSettings().onboardingDone) {
                            settingsRepository.setOnboardingDone(true)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // 忽略：不阻断进入首页
                    }
                    try {
                        bookRepository.getNotebookBook()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // 忽略：BooksViewModel/HomeViewModel 仍会兜底调用
                    }
                },
            )
        } else {
            DictionaryBootstrap.ready()
        }

    /**
     * 应用退出时释放进程级共享资源（TTS 引擎与后台导入协程）；可重复调用。
     * 仅由 [com.personal.offlinevocab.OfflineVocabApp.onTerminate] 或测试清理调用。
     */
    fun release() {
        dictionaryBootstrap.close()
        speechPlayer.stop()
        speechPlayer.release()
    }

    companion object {
        private fun createDatabase(app: Application): AppDatabase =
            Room.databaseBuilder(app, AppDatabase::class.java, AppDatabase.NAME)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                .build()

        /** 由 PackageManager 读取 versionName；失败/空白回退 [AboutInfo.FALLBACK_VERSION_NAME]（0.1.0）。 */
        internal fun readAppVersionName(app: Application): String = runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            info.versionName?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: AboutInfo.FALLBACK_VERSION_NAME
    }
}
