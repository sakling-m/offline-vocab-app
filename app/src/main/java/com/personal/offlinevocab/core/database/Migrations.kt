package com.personal.offlinevocab.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库迁移定义。DDL 必须与 app/schemas/.../2.json 中 Room 导出的 createSql 完全一致
 * （表名、列类型、NOT NULL、DEFAULT、COLLATE、主键、外键、索引名），由 MigrationTest 校验。
 */
object DatabaseMigrations {
    /** v1（仅 setting 表）→ v2（完整业务结构）。setting 表结构未变，不重建。 */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            CREATE_STATEMENTS_V2.forEach(db::execSQL)
        }
    }

    val CREATE_STATEMENTS_V2: List<String> = listOf(
        // ---------- 词典区 ----------
        "CREATE TABLE IF NOT EXISTS `word` (`id` INTEGER NOT NULL, `spelling` TEXT NOT NULL COLLATE NOCASE, `sw` TEXT NOT NULL, `phonetic` TEXT NOT NULL, `definition` TEXT NOT NULL, `translation` TEXT NOT NULL, `pos` TEXT NOT NULL, `collins` INTEGER NOT NULL, `oxford` INTEGER NOT NULL, `bnc` INTEGER, `frq` INTEGER, `tag` TEXT NOT NULL, `source` TEXT NOT NULL DEFAULT 'ecdict', PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_word_spelling` ON `word` (`spelling`)",
        "CREATE INDEX IF NOT EXISTS `idx_word_frq` ON `word` (`frq`)",
        "CREATE INDEX IF NOT EXISTS `idx_word_sw` ON `word` (`sw`)",
        "CREATE TABLE IF NOT EXISTS `word_form` (`id` INTEGER NOT NULL, `word_id` INTEGER NOT NULL, `kind` TEXT NOT NULL, `form` TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY(`id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_word_form_word` ON `word_form` (`word_id`)",
        "CREATE INDEX IF NOT EXISTS `idx_word_form_form` ON `word_form` (`form`)",
        "CREATE TABLE IF NOT EXISTS `word_root` (`id` INTEGER NOT NULL, `root` TEXT NOT NULL, `meaning` TEXT NOT NULL, `class` TEXT NOT NULL, `origin` TEXT NOT NULL, `synonyms` TEXT NOT NULL, `antonyms` TEXT NOT NULL, `examples` TEXT NOT NULL, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_word_root_root` ON `word_root` (`root`)",
        "CREATE TABLE IF NOT EXISTS `word_root_rel` (`word_id` INTEGER NOT NULL, `root_id` INTEGER NOT NULL, PRIMARY KEY(`word_id`, `root_id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`root_id`) REFERENCES `word_root`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_word_root_rel_root` ON `word_root_rel` (`root_id`)",
        "CREATE TABLE IF NOT EXISTS `sentence` (`id` INTEGER NOT NULL, `en` TEXT NOT NULL, `zh` TEXT NOT NULL, `author` TEXT NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `word_sentence` (`word_id` INTEGER NOT NULL, `sentence_id` INTEGER NOT NULL, PRIMARY KEY(`word_id`, `sentence_id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`sentence_id`) REFERENCES `sentence`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_word_sentence_sentence` ON `word_sentence` (`sentence_id`)",
        "CREATE TABLE IF NOT EXISTS `book` (`id` INTEGER NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `total` INTEGER NOT NULL, `is_custom` INTEGER NOT NULL DEFAULT 0, `source` TEXT NOT NULL DEFAULT 'ecdict', `created_at` INTEGER, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_book_code` ON `book` (`code`)",
        "CREATE TABLE IF NOT EXISTS `book_word` (`book_id` INTEGER NOT NULL, `word_id` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `word_id`), FOREIGN KEY(`book_id`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
        "CREATE INDEX IF NOT EXISTS `idx_book_word_pos` ON `book_word` (`book_id`, `position`)",
        "CREATE INDEX IF NOT EXISTS `idx_book_word_word` ON `book_word` (`word_id`)",
        // ---------- 用户区 ----------
        "CREATE TABLE IF NOT EXISTS `study_state` (`word_id` INTEGER NOT NULL, `status` TEXT NOT NULL, `stability` REAL NOT NULL, `difficulty` REAL NOT NULL, `due_at` INTEGER NOT NULL, `last_review_at` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `mastered_at` INTEGER, `mastered_by` TEXT, PRIMARY KEY(`word_id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_study_due` ON `study_state` (`due_at`)",
        "CREATE INDEX IF NOT EXISTS `idx_study_status_due` ON `study_state` (`status`, `due_at`)",
        "CREATE TABLE IF NOT EXISTS `review_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word_id` INTEGER NOT NULL, `session_type` TEXT NOT NULL, `rating` INTEGER NOT NULL, `elapsed_days` REAL NOT NULL, `scheduled_days` REAL NOT NULL, `reviewed_at` INTEGER NOT NULL, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_review_log_word` ON `review_log` (`word_id`, `reviewed_at`)",
        "CREATE TABLE IF NOT EXISTS `daily_stat` (`day` TEXT NOT NULL, `new_learned` INTEGER NOT NULL, `reviews` INTEGER NOT NULL, `again_count` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, PRIMARY KEY(`day`))",
        "CREATE TABLE IF NOT EXISTS `notebook_item` (`word_id` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`word_id`), FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `note` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word_id` INTEGER NOT NULL, `content` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, FOREIGN KEY(`word_id`) REFERENCES `word`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_note_word` ON `note` (`word_id`)",
        "CREATE TABLE IF NOT EXISTS `book_progress` (`book_id` INTEGER NOT NULL, `cursor` INTEGER NOT NULL, `started_at` INTEGER, PRIMARY KEY(`book_id`), FOREIGN KEY(`book_id`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `book_unit_range` (`book_id` INTEGER NOT NULL, `start_pos` INTEGER NOT NULL, `end_pos` INTEGER NOT NULL, PRIMARY KEY(`book_id`), FOREIGN KEY(`book_id`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `meta` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))",
        // ---------- 扩展词典 / 查词中心 ----------
        "CREATE TABLE IF NOT EXISTS `dict_source` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `author` TEXT, `email` TEXT, `website` TEXT, `copyright` TEXT, `kind` TEXT NOT NULL DEFAULT 'lingoes_txt', `enabled` INTEGER NOT NULL DEFAULT 1, `sort_order` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER)",
        "CREATE TABLE IF NOT EXISTS `dict_entry` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `source_id` INTEGER NOT NULL, `headword` TEXT NOT NULL, `headword_lc` TEXT NOT NULL, `aliases` TEXT, `definition` TEXT NOT NULL, FOREIGN KEY(`source_id`) REFERENCES `dict_source`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `idx_dict_entry_word` ON `dict_entry` (`headword_lc`)",
        "CREATE INDEX IF NOT EXISTS `idx_dict_entry_source` ON `dict_entry` (`source_id`)",
        "CREATE TABLE IF NOT EXISTS `lookup_history` (`query` TEXT NOT NULL, `looked_at` INTEGER NOT NULL, PRIMARY KEY(`query`, `looked_at`))",
        "CREATE INDEX IF NOT EXISTS `idx_lookup_history_time` ON `lookup_history` (`looked_at`)",
        "CREATE TABLE IF NOT EXISTS `lookup_favorite` (`query` TEXT NOT NULL, `added_at` INTEGER NOT NULL, PRIMARY KEY(`query`))",
        "CREATE TABLE IF NOT EXISTS `online_lookup_cache` (`query_lc` TEXT NOT NULL, `result` TEXT NOT NULL, `fetched_at` INTEGER NOT NULL, PRIMARY KEY(`query_lc`))",
    )
}
