package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    // ---------- book ----------

    @Query("SELECT * FROM book ORDER BY id ASC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM book ORDER BY id ASC")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM book WHERE id = :bookId")
    suspend fun getById(bookId: Long): BookEntity?

    @Query("SELECT * FROM book WHERE id = :bookId")
    fun observeById(bookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM book WHERE code = :code LIMIT 1")
    suspend fun getByCode(code: String): BookEntity?

    @Query("SELECT * FROM book WHERE is_custom = 1 ORDER BY created_at ASC, id ASC")
    suspend fun getCustomBooks(): List<BookEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBooks(books: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Query("UPDATE book SET total = :total WHERE id = :bookId")
    suspend fun updateTotal(bookId: Long, total: Int)

    @Query("DELETE FROM book WHERE id = :bookId")
    suspend fun deleteBook(bookId: Long)

    /** 清空全部词书（须先清 book_word；book_progress/book_unit_range 随外键级联）。仅首启导入重做/测试用。 */
    @Query("DELETE FROM book")
    suspend fun clearBooks()

    @Query("SELECT COUNT(*) FROM book")
    suspend fun countBooks(): Int

    @Query(
        "SELECT b.code FROM book b INNER JOIN book_word bw ON bw.book_id = b.id " +
            "WHERE bw.word_id = :wordId ORDER BY b.id ASC"
    )
    suspend fun getBookCodesForWord(wordId: Long): List<String>

    // ---------- book_word ----------

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookWords(rows: List<BookWordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookWord(row: BookWordEntity)

    @Query("DELETE FROM book_word WHERE book_id = :bookId")
    suspend fun deleteBookWords(bookId: Long)

    @Query("DELETE FROM book_word WHERE book_id = :bookId AND word_id = :wordId")
    suspend fun deleteBookWord(bookId: Long, wordId: Long)

    @Query("SELECT * FROM book_word WHERE book_id = :bookId ORDER BY position ASC")
    suspend fun getBookWordRows(bookId: Long): List<BookWordEntity>

    @Query("SELECT * FROM book_word WHERE book_id = :bookId ORDER BY position ASC")
    fun observeBookWordRows(bookId: Long): Flow<List<BookWordEntity>>

    @Query("SELECT * FROM book_word")
    suspend fun getAllBookWordRows(): List<BookWordEntity>

    @Query("SELECT * FROM book_word ORDER BY book_id ASC, position ASC")
    fun observeAllBookWordRows(): Flow<List<BookWordEntity>>

    @Query("DELETE FROM book_word")
    suspend fun clearBookWords()

    /** 词书词表（单词 + position）；按 position 升序。 */
    @Query(
        "SELECT w.*, bw.position AS position FROM word w INNER JOIN book_word bw ON bw.word_id = w.id " +
            "WHERE bw.book_id = :bookId ORDER BY bw.position ASC"
    )
    fun observeBookWordItems(bookId: Long): Flow<List<BookWordItemRow>>

    @Query(
        "SELECT w.*, bw.position AS position FROM word w INNER JOIN book_word bw ON bw.word_id = w.id " +
            "WHERE bw.book_id = :bookId AND bw.position >= :startPos AND bw.position <= :endPos ORDER BY bw.position ASC"
    )
    fun observeBookWordItemsInRange(bookId: Long, startPos: Int, endPos: Int): Flow<List<BookWordItemRow>>

    @Query(
        "SELECT w.*, bw.position AS position FROM word w INNER JOIN book_word bw ON bw.word_id = w.id " +
            "WHERE bw.book_id = :bookId ORDER BY bw.position ASC LIMIT :limit OFFSET :offset"
    )
    suspend fun getBookWordItems(bookId: Long, limit: Int, offset: Int): List<BookWordItemRow>

    @Query(
        "SELECT w.*, bw.position AS position FROM word w INNER JOIN book_word bw ON bw.word_id = w.id " +
            "WHERE bw.book_id = :bookId AND bw.position >= :startPos AND bw.position <= :endPos " +
            "ORDER BY bw.position ASC LIMIT :limit OFFSET :offset"
    )
    suspend fun getBookWordItemsInRange(
        bookId: Long,
        startPos: Int,
        endPos: Int,
        limit: Int,
        offset: Int,
    ): List<BookWordItemRow>

    @Query("SELECT MAX(position) FROM book_word WHERE book_id = :bookId")
    suspend fun getMaxPosition(bookId: Long): Int?

    @Query("SELECT position FROM book_word WHERE book_id = :bookId AND word_id = :wordId")
    suspend fun getPosition(bookId: Long, wordId: Long): Int?

    @Query("SELECT MAX(position) FROM book_word WHERE book_id = :bookId AND word_id IN (:wordIds)")
    suspend fun getMaxPositionForWords(bookId: Long, wordIds: List<Long>): Int?

    @Query("SELECT word_id FROM book_word WHERE book_id = :bookId")
    suspend fun getWordIdsInBook(bookId: Long): List<Long>

    @Query("SELECT COUNT(*) FROM book_word WHERE book_id = :bookId")
    suspend fun countBookWords(bookId: Long): Int

    // ---------- book_progress ----------

    @Query("SELECT * FROM book_progress WHERE book_id = :bookId")
    suspend fun getProgress(bookId: Long): BookProgressEntity?

    @Query("SELECT * FROM book_progress WHERE book_id = :bookId")
    fun observeProgress(bookId: Long): Flow<BookProgressEntity?>

    @Query("SELECT * FROM book_progress")
    fun observeAllProgress(): Flow<List<BookProgressEntity>>

    @Query("SELECT * FROM book_progress")
    suspend fun getAllProgress(): List<BookProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: BookProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgressAll(items: List<BookProgressEntity>)

    @Query("DELETE FROM book_progress WHERE book_id = :bookId")
    suspend fun deleteProgress(bookId: Long)

    @Query("DELETE FROM book_progress")
    suspend fun clearProgress()

    // ---------- book_unit_range ----------

    @Query("SELECT * FROM book_unit_range WHERE book_id = :bookId")
    suspend fun getUnitRange(bookId: Long): BookUnitRangeEntity?

    @Query("SELECT * FROM book_unit_range WHERE book_id = :bookId")
    fun observeUnitRange(bookId: Long): Flow<BookUnitRangeEntity?>

    @Query("SELECT * FROM book_unit_range")
    fun observeAllUnitRanges(): Flow<List<BookUnitRangeEntity>>

    @Query("SELECT * FROM book_unit_range")
    suspend fun getAllUnitRanges(): List<BookUnitRangeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUnitRange(range: BookUnitRangeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUnitRangesAll(ranges: List<BookUnitRangeEntity>)

    @Query("DELETE FROM book_unit_range WHERE book_id = :bookId")
    suspend fun deleteUnitRange(bookId: Long)

    @Query("DELETE FROM book_unit_range")
    suspend fun clearUnitRanges()
}
