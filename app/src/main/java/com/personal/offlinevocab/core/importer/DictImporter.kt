package com.personal.offlinevocab.core.importer

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.database.BookEntity
import com.personal.offlinevocab.core.database.BookWordEntity
import com.personal.offlinevocab.core.database.MetaEntity
import com.personal.offlinevocab.core.database.WordEntity
import com.personal.offlinevocab.core.database.WordFormEntity
import com.personal.offlinevocab.core.database.WordRootEntity
import com.personal.offlinevocab.core.database.WordRootRelEntity
import com.personal.offlinevocab.core.model.AppClock
import java.io.File

/** 首启导入进度（importedRows 为当前表已导入行数，totalRows 为源表总行数）。 */
data class DictImportProgress(
    val table: String,
    val importedRows: Int,
    val totalRows: Int,
) {
    val fraction: Float
        get() = if (totalRows > 0) (importedRows.toFloat() / totalRows).coerceIn(0f, 1f) else 0f
}

/** 首启词典导入结果。Failed 时词典区已回滚为空，可安全重试。 */
sealed interface DictImportOutcome {
    data object AlreadyImported : DictImportOutcome

    data class Imported(
        val wordCount: Int,
        val wordFormCount: Int,
        val bookCount: Int,
        val bookWordCount: Int,
        val wordRootCount: Int,
        val wordRootRelCount: Int,
        val durationMs: Long,
    ) : DictImportOutcome

    data class Failed(
        val message: String,
        val cause: Throwable? = null,
    ) : DictImportOutcome
}

/**
 * 首次启动词典导入器（蓝图 §6.6）：把 assets 里的 dict.db 复制到 cacheDir，以只读 SQLite 打开，
 * 分页（默认 500 行/事务）写入 Room 的词典区表，完成后写 meta.imported_at 等键并删除临时文件。
 *
 * - 幂等：meta.imported_at 存在且词典区非空时直接返回 AlreadyImported；
 * - 失败回滚：任意异常都会清空词典区表并删除 imported_at，下次启动重做；不触碰用户区数据；
 * - 导入顺序：word → word_form → book → book_word → word_root → word_root_rel（外键依赖）。
 */
class DictImporter(
    private val context: Context,
    private val db: AppDatabase,
    private val clock: AppClock,
    private val assetPath: String = DEFAULT_ASSET_PATH,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val tempDir: File = context.cacheDir,
    /** 词典资产输入源；默认从 [context] 的 assets 读取。测试可注入 classpath 资源流。 */
    private val assetOpener: (String) -> java.io.InputStream = { context.assets.open(it) },
) {
    private val wordDao = db.wordDao()
    private val bookDao = db.bookDao()
    private val metaDao = db.metaDao()

    suspend fun isImported(): Boolean =
        !metaDao.get(KEY_IMPORTED_AT).isNullOrBlank() && wordDao.countWords() > 0 && bookDao.countBooks() > 0

    suspend fun importIfNeeded(onProgress: (DictImportProgress) -> Unit = {}): DictImportOutcome {
        if (isImported()) return DictImportOutcome.AlreadyImported
        val startNs = System.nanoTime()
        val tmpFile = File(tempDir, "dict_import_${System.nanoTime()}.db")
        var sourceDb: SQLiteDatabase? = null
        try {
            tmpFile.parentFile?.mkdirs()
            assetOpener(assetPath).use { input ->
                tmpFile.outputStream().use { output -> input.copyTo(output) }
            }
            sourceDb = SQLiteDatabase.openDatabase(tmpFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val sourceMeta = readSourceMeta(sourceDb)
            val dictVersion = sourceMeta["dict_version"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("dict.db meta.dict_version 缺失")
            val tables = queryTableNames(sourceDb)
            val missing = REQUIRED_TABLES.filter { it !in tables }
            if (missing.isNotEmpty()) throw IllegalStateException("dict.db 缺少表: $missing")

            // 清理上次可能残留的半成品（仅词典区）
            db.withTransaction {
                clearDictionaryTables()
                metaDao.delete(KEY_IMPORTED_AT)
                metaDao.delete(KEY_WORD_COUNT)
            }

            val totals = REQUIRED_TABLES.associateWith { countRows(sourceDb, it) }
            val wordCount = importPages(
                "word", totals.getValue("word"), onProgress,
                readPage = { offset, limit -> readWords(sourceDb, offset, limit) },
                insertPage = { rows -> wordDao.insertWords(rows) },
            )
            val formCount = importPages(
                "word_form", totals.getValue("word_form"), onProgress,
                readPage = { offset, limit -> readWordForms(sourceDb, offset, limit) },
                insertPage = { rows -> wordDao.insertWordForms(rows) },
            )
            val bookCount = importPages(
                "book", totals.getValue("book"), onProgress,
                readPage = { offset, limit -> readBooks(sourceDb, offset, limit) },
                insertPage = { rows -> bookDao.insertBooks(rows) },
            )
            val bookWordCount = importPages(
                "book_word", totals.getValue("book_word"), onProgress,
                readPage = { offset, limit -> readBookWords(sourceDb, offset, limit) },
                insertPage = { rows -> bookDao.insertBookWords(rows) },
            )
            val rootCount = importPages(
                "word_root", totals.getValue("word_root"), onProgress,
                readPage = { offset, limit -> readRoots(sourceDb, offset, limit) },
                insertPage = { rows -> wordDao.insertWordRoots(rows) },
            )
            val rootRelCount = importPages(
                "word_root_rel", totals.getValue("word_root_rel"), onProgress,
                readPage = { offset, limit -> readRootRels(sourceDb, offset, limit) },
                insertPage = { rows -> wordDao.insertWordRootRels(rows) },
            )

            val now = clock.now()
            db.withTransaction {
                metaDao.putAll(
                    listOf(
                        MetaEntity("dict_version", dictVersion),
                        MetaEntity("dict_built_at", sourceMeta["built_at"].orEmpty()),
                        MetaEntity("source_sha256", sourceMeta["source_sha256"].orEmpty()),
                        MetaEntity("imported_at", now.toString()),
                        MetaEntity("app_schema_version", AppDatabase.VERSION.toString()),
                        MetaEntity(KEY_WORD_COUNT, wordCount.toString()),
                        MetaEntity("word_form_count", formCount.toString()),
                        MetaEntity("book_count", bookCount.toString()),
                        MetaEntity("book_word_count", bookWordCount.toString()),
                        MetaEntity("word_root_count", rootCount.toString()),
                        MetaEntity("word_root_rel_count", rootRelCount.toString()),
                    )
                )
            }
            return DictImportOutcome.Imported(
                wordCount = wordCount,
                wordFormCount = formCount,
                bookCount = bookCount,
                bookWordCount = bookWordCount,
                wordRootCount = rootCount,
                wordRootRelCount = rootRelCount,
                durationMs = (System.nanoTime() - startNs) / 1_000_000,
            )
        } catch (t: Throwable) {
            try {
                db.withTransaction {
                    clearDictionaryTables()
                    metaDao.delete(KEY_IMPORTED_AT)
                    metaDao.delete(KEY_WORD_COUNT)
                }
            } catch (_: Throwable) {
                // 回滚失败也保留原始异常信息
            }
            return DictImportOutcome.Failed(message = t.message ?: t.javaClass.simpleName, cause = t)
        } finally {
            try {
                sourceDb?.close()
            } catch (_: Throwable) {
            }
            tmpFile.delete()
        }
    }

    /** 清空词典区（须在事务内调用）：先 book_word（NO ACTION 外键），再其余表。 */
    private suspend fun clearDictionaryTables() {
        bookDao.clearBookWords()
        wordDao.clearWordForms()
        wordDao.clearWordRootRels()
        wordDao.clearWordRoots()
        bookDao.clearBooks()
        wordDao.clearWords()
    }

    private suspend fun <T> importPages(
        table: String,
        total: Int,
        onProgress: (DictImportProgress) -> Unit,
        readPage: (offset: Int, limit: Int) -> List<T>,
        insertPage: suspend (List<T>) -> Unit,
    ): Int {
        onProgress(DictImportProgress(table, 0, total))
        var offset = 0
        var imported = 0
        while (true) {
            val rows = readPage(offset, batchSize)
            if (rows.isEmpty()) break
            db.withTransaction { insertPage(rows) }
            imported += rows.size
            offset += rows.size
            onProgress(DictImportProgress(table, imported, total))
            if (rows.size < batchSize) break
        }
        return imported
    }

    private fun queryTableNames(source: SQLiteDatabase): Set<String> {
        val out = HashSet<String>()
        source.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    private fun readSourceMeta(source: SQLiteDatabase): Map<String, String> {
        val out = HashMap<String, String>()
        try {
            source.rawQuery("SELECT `key`, value FROM meta", null).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0) ?: continue
                    out[k] = c.getString(1).orEmpty()
                }
            }
        } catch (_: Exception) {
            // meta 缺失由调用方按缺失 dict_version 处理
        }
        return out
    }

    private fun countRows(source: SQLiteDatabase, table: String): Int =
        source.rawQuery("SELECT COUNT(*) FROM `$table`", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun readWords(source: SQLiteDatabase, offset: Int, limit: Int): List<WordEntity> {
        val sql = "SELECT id, spelling, sw, phonetic, definition, translation, pos, collins, oxford, bnc, frq, tag " +
            "FROM word ORDER BY id LIMIT ? OFFSET ?"
        val out = ArrayList<WordEntity>(limit)
        source.rawQuery(sql, arrayOf(limit.toString(), offset.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WordEntity(
                        id = c.getLong(0),
                        spelling = c.getString(1).orEmpty(),
                        sw = c.getString(2).orEmpty(),
                        phonetic = c.getString(3).orEmpty(),
                        definition = c.getString(4).orEmpty(),
                        translation = c.getString(5).orEmpty(),
                        pos = c.getString(6).orEmpty(),
                        collins = if (c.isNull(7)) 0 else c.getInt(7),
                        oxford = if (c.isNull(8)) 0 else c.getInt(8),
                        bnc = if (c.isNull(9)) null else c.getInt(9),
                        frq = if (c.isNull(10)) null else c.getInt(10),
                        tag = c.getString(11).orEmpty(),
                        source = "ecdict",
                    )
                )
            }
        }
        return out
    }

    private fun readWordForms(source: SQLiteDatabase, offset: Int, limit: Int): List<WordFormEntity> {
        val out = ArrayList<WordFormEntity>(limit)
        source.rawQuery(
            "SELECT id, word_id, kind, form FROM word_form ORDER BY id LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(WordFormEntity(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty()))
            }
        }
        return out
    }

    private fun readBooks(source: SQLiteDatabase, offset: Int, limit: Int): List<BookEntity> {
        val out = ArrayList<BookEntity>(limit)
        source.rawQuery(
            "SELECT id, code, name, total FROM book ORDER BY id LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    BookEntity(
                        id = c.getLong(0),
                        code = c.getString(1).orEmpty(),
                        name = c.getString(2).orEmpty(),
                        total = c.getInt(3),
                        isCustom = false,
                        source = "ecdict",
                        createdAt = null,
                    )
                )
            }
        }
        return out
    }

    private fun readBookWords(source: SQLiteDatabase, offset: Int, limit: Int): List<BookWordEntity> {
        val out = ArrayList<BookWordEntity>(limit)
        source.rawQuery(
            "SELECT book_id, word_id, position FROM book_word ORDER BY book_id, position LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(BookWordEntity(c.getLong(0), c.getLong(1), c.getInt(2)))
            }
        }
        return out
    }

    private fun readRoots(source: SQLiteDatabase, offset: Int, limit: Int): List<WordRootEntity> {
        val out = ArrayList<WordRootEntity>(limit)
        source.rawQuery(
            "SELECT id, root, meaning, `class`, origin, synonyms, antonyms, examples FROM word_root ORDER BY id LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WordRootEntity(
                        id = c.getLong(0),
                        root = c.getString(1).orEmpty(),
                        meaning = c.getString(2).orEmpty(),
                        rootClass = c.getString(3).orEmpty(),
                        origin = c.getString(4).orEmpty(),
                        synonyms = c.getString(5).orEmpty(),
                        antonyms = c.getString(6).orEmpty(),
                        examples = c.getString(7).orEmpty().ifBlank { "[]" },
                    )
                )
            }
        }
        return out
    }

    private fun readRootRels(source: SQLiteDatabase, offset: Int, limit: Int): List<WordRootRelEntity> {
        val out = ArrayList<WordRootRelEntity>(limit)
        source.rawQuery(
            "SELECT word_id, root_id FROM word_root_rel ORDER BY word_id, root_id LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(WordRootRelEntity(c.getLong(0), c.getLong(1)))
            }
        }
        return out
    }

    companion object {
        const val DEFAULT_ASSET_PATH = "dict/dict.db"
        const val DEFAULT_BATCH_SIZE = 500
        const val KEY_IMPORTED_AT = "imported_at"
        const val KEY_WORD_COUNT = "word_count"
        val REQUIRED_TABLES = listOf("word", "word_form", "book", "book_word", "word_root", "word_root_rel")
    }
}
