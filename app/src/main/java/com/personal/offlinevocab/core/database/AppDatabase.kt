package com.personal.offlinevocab.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * 应用数据库（单 SQLite 文件：词典只读区 + 用户区 + 扩展词典区）。
 *
 * 版本历史：
 * - v1：A00 最小验证，仅 setting(key, value)。
 * - v2：A03 完整结构（蓝图 §6.4/§6.5 + v2.2 §6 diff + A02 词根表 + book_unit_range 单元范围）。
 *
 * 禁止 fallbackToDestructiveMigration；后续任何 schema 变化必须递增 version 并新增 Migration，
 * 同时保留 app/schemas 下导出的 JSON。
 */
@Database(
    entities = [
        // 词典区
        WordEntity::class,
        WordFormEntity::class,
        WordRootEntity::class,
        WordRootRelEntity::class,
        SentenceEntity::class,
        WordSentenceEntity::class,
        BookEntity::class,
        BookWordEntity::class,
        // 用户区
        StudyStateEntity::class,
        ReviewLogEntity::class,
        DailyStatEntity::class,
        NotebookItemEntity::class,
        NoteEntity::class,
        SettingEntity::class,
        BookProgressEntity::class,
        BookUnitRangeEntity::class,
        MetaEntity::class,
        // 扩展词典 / 查词中心
        DictSourceEntity::class,
        DictEntryEntity::class,
        LookupHistoryEntity::class,
        LookupFavoriteEntity::class,
        OnlineLookupCacheEntity::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun bookDao(): BookDao
    abstract fun studyDao(): StudyDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun dailyStatDao(): DailyStatDao
    abstract fun notebookDao(): NotebookDao
    abstract fun noteDao(): NoteDao
    abstract fun settingDao(): SettingDao
    abstract fun metaDao(): MetaDao
    abstract fun dictDao(): DictDao
    abstract fun lookupHistoryDao(): LookupHistoryDao
    abstract fun lookupFavoriteDao(): LookupFavoriteDao
    abstract fun onlineCacheDao(): OnlineCacheDao

    companion object {
        const val VERSION = 2
        const val NAME = "vocab.db"

        /**
         * v1 → v2：保留 setting 表，创建全部业务表、外键与索引。
         * 所有迁移必须通过 [ALL_MIGRATIONS] 注册（A15 在 AppContainer 中 addMigrations）。
         */
        val MIGRATION_1_2: Migration = DatabaseMigrations.MIGRATION_1_2

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
    }
}
