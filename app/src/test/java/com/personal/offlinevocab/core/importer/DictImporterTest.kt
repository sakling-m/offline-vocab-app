package com.personal.offlinevocab.core.importer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RobolectricTestRunner
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.repository.impl.WordRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.BookRepositoryImpl
import com.personal.offlinevocab.core.repository.impl.SettingsRepositoryImpl
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

private class FixedClock(private val current: Long) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = ZoneId.of("Asia/Shanghai")
}

@RunWith(RobolectricTestRunner::class)
class DictImporterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    /** 测试夹具位于 src/test/resources，经 assetOpener 注入（纯电脑端，不依赖手机/测试 APK 资产）。 */
    private val fixtureOpener: (String) -> java.io.InputStream = { name ->
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) { "missing test resource: $name" }
    }
    private lateinit var db: AppDatabase
    private val clock = FixedClock(1797732000000L)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun importSmallFixture_importsAllTablesWritesMetaAndIsIdempotent() = runBlocking {
        val importer = DictImporter(context, db, clock, assetPath = "test_dict.db", batchSize = 2, assetOpener = fixtureOpener)
        assertFalse(importer.isImported())

        val progress = ArrayList<DictImportProgress>()
        val outcome = importer.importIfNeeded { progress.add(it) }
        assertTrue("unexpected outcome: $outcome", outcome is DictImportOutcome.Imported)
        outcome as DictImportOutcome.Imported
        assertEquals(6, outcome.wordCount)
        assertEquals(4, outcome.wordFormCount)
        assertEquals(2, outcome.bookCount)
        assertEquals(7, outcome.bookWordCount)
        assertEquals(1, outcome.wordRootCount)
        assertEquals(2, outcome.wordRootRelCount)

        assertEquals(6, db.wordDao().countWords())
        assertEquals(4, db.wordDao().countForms())
        assertEquals(2, db.bookDao().countBooks())
        assertEquals(7, db.bookDao().getAllBookWordRows().size)
        assertEquals(1, db.wordDao().countRoots())
        assertEquals(2, db.wordDao().countRootRels())
        assertEquals("test-fixture-1", db.metaDao().get("dict_version"))
        assertEquals(clock.now().toString(), db.metaDao().get("imported_at"))
        assertEquals("6", db.metaDao().get("word_count"))

        // 分页进度（batchSize=2）：每张表均有 0/总数 的起始事件，word 表有 2/6、4/6、6/6
        assertTrue(progress.any { it.table == "word" && it.importedRows == 0 && it.totalRows == 6 })
        assertEquals(listOf(0, 2, 4, 6), progress.filter { it.table == "word" }.map { it.importedRows })
        assertEquals(listOf(0, 2, 4), progress.filter { it.table == "word_form" }.map { it.importedRows })
        assertEquals(1f, progress.last { it.table == "word_root_rel" }.fraction)

        // 词形/词根检索可用
        val settings = SettingsRepositoryImpl(db.settingDao())
        val books = BookRepositoryImpl(db, db.bookDao(), db.studyDao(), db.wordDao(), db.notebookDao(), settings, clock)
        val words = WordRepositoryImpl(db.wordDao(), db.bookDao(), db.studyDao(), db.notebookDao(), db.noteDao(), db.reviewLogDao(), clock)
        assertEquals(listOf("abandon"), words.findWordsByForm("abandoning").map { it.spelling })
        assertEquals(listOf("abandon"), words.findWordsByForm("abandoned").map { it.spelling })
        val detail = words.getWordDetail(1)!!
        assertEquals(listOf("ab-"), detail.roots.map { it.root })
        assertEquals(listOf("abandoned"), detail.relatedWords.map { it.word.spelling })
        assertEquals(listOf("cet4"), detail.bookCodes) // abandon 仅在 cet4（fixture book_word）
        assertEquals(listOf("cet4", "zk"), words.getWordDetail(3)!!.bookCodes) // apple 同时属于 cet4 与 zk
        // 词书按 position 取词
        assertEquals(listOf("abandon", "banana", "apply", "apple"), books.getBookWords(1).map { it.word.spelling })
        assertEquals(listOf("cat", "apple", "banana"), books.getBookWords(2).map { it.word.spelling })
        assertTrue(importer.isImported())

        // 重复启动：不重复写入
        val second = importer.importIfNeeded()
        assertTrue(second is DictImportOutcome.AlreadyImported)
        assertEquals(6, db.wordDao().countWords())
        assertEquals(7, db.bookDao().getAllBookWordRows().size)
        assertEquals("test-fixture-1", db.metaDao().get("dict_version"))
    }

    @Test
    fun failedImport_rollsBackDictionaryTablesAndCanRetry() = runBlocking {
        // 1) 缺失资产
        val missing = DictImporter(context, db, clock, assetPath = "no_such_dict.db", assetOpener = fixtureOpener)
        val r0 = missing.importIfNeeded()
        assertTrue(r0 is DictImportOutcome.Failed)
        assertFalse(missing.isImported())

        // 2) 损坏词典（bad_dict.db 只有 meta，缺业务表）→ 失败回滚，不残留数据
        val bad = DictImporter(context, db, clock, assetPath = "bad_dict.db", assetOpener = fixtureOpener)
        val r1 = bad.importIfNeeded()
        assertTrue("expected Failed, got $r1", r1 is DictImportOutcome.Failed)
        assertTrue((r1 as DictImportOutcome.Failed).message.contains("缺少表"))
        assertEquals(0, db.wordDao().countWords())
        assertEquals(0, db.bookDao().countBooks())
        assertEquals(0, db.bookDao().getAllBookWordRows().size)
        assertNull(db.metaDao().get("imported_at"))
        assertNull(db.metaDao().get("word_count"))
        assertFalse(bad.isImported())

        // 3) 同一数据库重试正常词典 → 成功且无重复
        val good = DictImporter(context, db, clock, assetPath = "test_dict.db", assetOpener = fixtureOpener)
        val r2 = good.importIfNeeded()
        assertTrue(r2 is DictImportOutcome.Imported)
        assertEquals(6, db.wordDao().countWords())
        assertEquals(2, db.bookDao().countBooks())
        assertNotNull(db.metaDao().get("imported_at"))
    }

    @Test(timeout = 180_000)
    fun importRealAsset_fullDictSucceedsAndIsIdempotent() = runBlocking {
        val importer = DictImporter(context, db, clock) // 默认 assets/dict/dict.db
        val outcome = importer.importIfNeeded()
        assertTrue("unexpected outcome: $outcome", outcome is DictImportOutcome.Imported)
        outcome as DictImportOutcome.Imported
        assertEquals(14930, outcome.wordCount)
        assertEquals(28029, outcome.wordFormCount)
        assertEquals(8, outcome.bookCount)
        assertEquals(611, outcome.wordRootCount)
        assertEquals(5091, outcome.wordRootRelCount)
        // 8 本书 book_word 总数 = sum(book.total)
        val books = db.bookDao().getAllBooks()
        assertEquals(listOf("zk", "gk", "cet4", "cet6", "ky", "toefl", "ielts", "gre"), books.map { it.code })
        val expectedBookWords = books.sumOf { it.total }
        assertEquals(expectedBookWords, db.bookDao().getAllBookWordRows().size)
        assertEquals(14930, outcome.wordCount)
        assertEquals("ecdict-2026-12-20", db.metaDao().get("dict_version"))
        assertEquals("2", db.metaDao().get("app_schema_version"))

        // 实际词形/查词验证
        assertEquals(14930, db.wordDao().countWords())
        val apples = db.wordDao().findBySpelling("apple")
        assertNotNull(apples)
        assertTrue(db.wordDao().getAllWordSpellings().isNotEmpty())

        // 再次启动不重复写入
        val second = importer.importIfNeeded()
        assertTrue(second is DictImportOutcome.AlreadyImported)
        assertEquals(14930, db.wordDao().countWords())
        assertEquals(28029, db.wordDao().countForms())
    }
}
