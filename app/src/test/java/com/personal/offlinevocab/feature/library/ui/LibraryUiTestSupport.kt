package com.personal.offlinevocab.feature.library.ui

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.room.Room
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.BookRepository
import com.personal.offlinevocab.core.repository.NotebookRepository
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.StudyRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.NotebookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.StudyRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.scheduler.FsrsScheduler
import com.personal.offlinevocab.feature.library.LibraryNavigator
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

internal const val UI_T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00

internal class UiFakeClock(
    var current: Long = UI_T0,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/** 页面级 Compose 测试图：内存 Room + A04 真实 RepositoryImpl + A05 真实 FsrsScheduler。 */
internal class LibraryUiGraph(context: Context) {
    val clock = UiFakeClock()
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val scheduler = FsrsScheduler(clock.zoneId())
    val settings: SettingsRepository = SettingsRepositoryImpl(db.settingDao())
    val books: BookRepository = BookRepositoryImpl(
        db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock,
    )
    val study: StudyRepository = StudyRepositoryImpl(
        db, db.studyDao(), db.reviewLogDao(), db.dailyStatDao(), db.bookDao(), db.metaDao(),
        settings, books, scheduler, clock,
    )
    val notebook: NotebookRepository = NotebookRepositoryImpl(
        db, db.notebookDao(), db.noteDao(), db.wordDao(), db.studyDao(), db.bookDao(), db.reviewLogDao(), clock,
    )
    val words: WordRepository = WordRepositoryImpl(
        db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock,
    )

    fun close() = db.close()
}

internal fun seedLibraryUiGraph(g: LibraryUiGraph) {
    runBlocking {
        g.db.wordDao().insertWords(
            listOf(
                WordEntity(1, "abandon", "abandon", phonetic = "ə'bændən", definition = "to leave", translation = "v. 放弃；抛弃", tag = "cet4 zk"),
                WordEntity(2, "apple", "apple", translation = "n. 苹果", tag = "zk"),
                WordEntity(3, "apply", "apply", translation = "v. 申请；应用", tag = "cet4"),
                WordEntity(4, "banana", "banana", translation = "n. 香蕉", tag = "cet4 zk"),
                WordEntity(5, "cat", "cat", translation = "n. 猫", tag = "zk"),
                WordEntity(6, "dog", "dog", translation = "n. 狗", tag = "zk"),
            )
        )
        g.db.bookDao().insertBooks(
            listOf(
                BookEntity(1, "cet4", "四级", 4, false, "ecdict", null),
                BookEntity(2, "zk", "中考", 3, false, "ecdict", null),
            )
        )
        g.db.bookDao().insertBookWords(
            listOf(
                BookWordEntity(1, 1, 1), BookWordEntity(1, 2, 2), BookWordEntity(1, 3, 3), BookWordEntity(1, 4, 4),
                BookWordEntity(2, 1, 1), BookWordEntity(2, 3, 2), BookWordEntity(2, 5, 3),
            )
        )
    }
}

internal fun uiTwentyWordText(): String = buildString {
    appendLine("abandon\tv. 放弃（导入）")
    appendLine("apple\tn. 苹果（导入不覆盖）")
    appendLine("apply\tv. 申请（导入）")
    appendLine("banana\tn. 香蕉（导入）")
    appendLine("cat\tn. 猫（导入）")
    appendLine("dog\tn. 狗（导入）")
    listOf(
        "zealous" to "a. 热心的",
        "quokka" to "n. 短尾矮袋鼠",
        "nimbus" to "n. 雨云",
        "quasar" to "n. 类星体",
        "zephyr" to "n. 和风",
        "obsidian" to "n. 黑曜石",
        "vermilion" to "n. 朱红色",
        "labyrinth" to "n. 迷宫",
        "solstice" to "n. 至日",
        "equinox" to "n. 昼夜平分点",
        "cascade" to "n. 小瀑布",
        "meadow" to "n. 草地",
        "lantern" to "n. 灯笼",
        "harbor" to "n. 港口",
    ).forEach { (word, meaning) -> appendLine("$word\t$meaning") }
    appendLine("Apple\tn. 重复大小写")
    appendLine("lonelyword")
}

internal class RecordingNavigator : LibraryNavigator {
    val events = mutableListOf<String>()

    override fun openBookPlan(bookId: Long) {
        events += "plan:$bookId"
    }

    override fun openBookImport() {
        events += "import"
    }

    override fun openLearn() {
        events += "learn"
    }

    override fun back() {
        events += "back"
    }
}

internal fun ComposeContentTestRule.waitForTag(tag: String, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
}

internal fun ComposeContentTestRule.waitForText(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 10_000,
) {
    waitUntil(timeoutMillis) {
        onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }
}

/**
 * 等待 ViewModel/Room 协程把结果写回后满足条件：每轮先 waitForIdle 驱动主线程 Looper 与 Compose。
 */
internal fun ComposeContentTestRule.waitUntilIdle(
    timeoutMillis: Long = 10_000,
    condition: () -> Boolean,
) {
    waitUntil(timeoutMillis) {
        waitForIdle()
        condition()
    }
}
