package com.personal.offlinevocab.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RobolectricTestRunner
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 迁移与 schema 测试（不依赖 room-testing，避免其 kotlinx-serialization 1.8 与 lifecycle 锁定的 1.7.3 冲突）。
 * 手工创建 v1 数据库文件，再用 Room + MIGRATION_1_2 打开：Room 会在升级时执行迁移并校验迁移后的
 * 表/列/外键/索引是否与实体定义一致，不一致会抛 IllegalStateException。
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val testDb = "migration-test.db"

    @Before
    fun setUp() {
        context.deleteDatabase(testDb)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(testDb)
    }

    @Test
    fun migrate1To2_preservesSettingAndPassesRoomSchemaValidation() {
        // 1) 按 A00 schema 1.json 手工创建 v1 数据库（仅 setting 表）
        val raw = context.openOrCreateDatabase(testDb, Context.MODE_PRIVATE, null)
        raw.execSQL("CREATE TABLE IF NOT EXISTS `setting` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
        raw.execSQL("INSERT INTO setting(`key`, `value`) VALUES ('daily_new', '35')")
        raw.version = 1
        raw.close()

        // 2) 用 Room 打开并注册 MIGRATION_1_2；首次访问触发升级 + 校验
        val room = Room.databaseBuilder(context, AppDatabase::class.java, testDb)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                // 旧数据保留
                assertEquals("35", room.settingDao().get("daily_new"))
                // 新表可用
                room.metaDao().put(MetaEntity("imported_at", "1"))
                assertEquals("1", room.metaDao().get("imported_at"))
                room.bookDao().upsertBook(BookEntity(1, "cet4", "四级", 0, false, "ecdict", null))
                assertEquals("cet4", room.bookDao().getById(1)?.code)
                room.wordDao().insertWords(listOf(WordEntity(1, "apple", "apple", translation = "n. 苹果")))
                room.studyDao().upsertState(
                    StudyStateEntity(1, "REVIEW", 1.0, 5.0, 1000L, 1000L, 1, 0)
                )
                assertEquals("REVIEW", room.studyDao().getState(1)?.status)
            }

            // 3) user_version 已升到 2，旧 setting 行仍在
            val db = room.openHelper.readableDatabase
            db.query("PRAGMA user_version").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(2, c.getInt(0))
            }
            db.query("SELECT value FROM setting WHERE `key` = 'daily_new'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("35", c.getString(0))
            }

            // 4) 迁移后所有表/索引存在
            val tables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }
            val expectedTables = setOf(
                "word", "word_form", "word_root", "word_root_rel", "sentence", "word_sentence",
                "book", "book_word", "book_progress", "book_unit_range",
                "study_state", "review_log", "daily_stat", "notebook_item", "note", "setting", "meta",
                "dict_source", "dict_entry", "lookup_history", "lookup_favorite", "online_lookup_cache",
            )
            assertTrue("missing tables: ${expectedTables - tables}", tables.containsAll(expectedTables))

            val indices = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_%'").use { c ->
                while (c.moveToNext()) indices.add(c.getString(0))
            }
            val expectedIndices = setOf(
                "index_word_spelling", "idx_word_frq", "idx_word_sw",
                "idx_word_form_word", "idx_word_form_form", "index_word_root_root", "idx_word_root_rel_root",
                "idx_word_sentence_sentence", "index_book_code", "idx_book_word_pos", "idx_book_word_word",
                "idx_study_due", "idx_study_status_due", "idx_review_log_word", "idx_note_word",
                "idx_dict_entry_word", "idx_dict_entry_source", "idx_lookup_history_time",
            )
            assertTrue("missing indices: ${expectedIndices - indices}", indices.containsAll(expectedIndices))
        } finally {
            room.close()
        }
    }

    @Test
    fun freshCreate_schema2_hasAllTablesIndicesAndDefaults() {
        val room = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val db = room.openHelper.writableDatabase
            val tables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }
            assertTrue(tables.containsAll(setOf("word", "study_state", "dict_source", "book_unit_range")))
            assertEquals(22, tables.count { it != "room_master_table" && it != "android_metadata" && !it.startsWith("sqlite_") })

            // 默认值检查：book.is_custom=0, book.source='ecdict', word.source='ecdict', dict_source.kind='lingoes_txt'
            db.execSQL("INSERT INTO book(id, code, name, total) VALUES (1, 'c1', 'C1', 0)")
            db.query("SELECT is_custom, source FROM book WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
                assertEquals("ecdict", c.getString(1))
            }
            db.execSQL(
                "INSERT INTO word(id, spelling, sw, phonetic, definition, translation, pos, collins, oxford, tag) " +
                    "VALUES (1, 'a', 'a', '', '', 'x', '', 0, 0, '')"
            )
            db.query("SELECT source FROM word WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ecdict", c.getString(0))
            }
            db.execSQL("INSERT INTO dict_source(title) VALUES ('d')")
            db.query("SELECT kind, enabled, sort_order FROM dict_source").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("lingoes_txt", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals(0, c.getInt(2))
            }
        } finally {
            room.close()
        }
    }
}
