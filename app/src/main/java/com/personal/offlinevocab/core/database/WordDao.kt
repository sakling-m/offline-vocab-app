package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WordDao {
    @Query("SELECT * FROM word WHERE id = :wordId")
    suspend fun getById(wordId: Long): WordEntity?

    @Query("SELECT * FROM word WHERE id = :wordId")
    fun observeById(wordId: Long): Flow<WordEntity?>

    @Query("SELECT * FROM word WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<WordEntity>

    @Query("SELECT * FROM word WHERE spelling = :spelling LIMIT 1")
    suspend fun findBySpelling(spelling: String): WordEntity?

    /** 词形还原：word_form.form（NOCASE）命中的主词（去重）。 */
    @Query(
        "SELECT DISTINCT w.* FROM word w INNER JOIN word_form wf ON wf.word_id = w.id " +
            "WHERE wf.form = :form ORDER BY w.spelling COLLATE NOCASE ASC, w.spelling ASC"
    )
    suspend fun findWordsByForm(form: String): List<WordEntity>

    @Query("SELECT * FROM word_form WHERE word_id = :wordId ORDER BY id ASC")
    suspend fun getForms(wordId: Long): List<WordFormEntity>

    @Query("SELECT * FROM word_form WHERE word_id = :wordId ORDER BY id ASC")
    fun observeForms(wordId: Long): Flow<List<WordFormEntity>>

    /** 原型词：其 word_form.form 等于当前词拼写（排除自身）。 */
    @Query(
        "SELECT DISTINCT w.* FROM word w INNER JOIN word_form wf ON wf.word_id = w.id " +
            "WHERE wf.form = :spelling AND w.id != :excludeWordId ORDER BY w.spelling COLLATE NOCASE ASC"
    )
    suspend fun findLemmasByForm(spelling: String, excludeWordId: Long): List<WordEntity>

    @Query(
        "SELECT r.* FROM word_root r INNER JOIN word_root_rel rel ON rel.root_id = r.id " +
            "WHERE rel.word_id = :wordId ORDER BY r.id ASC"
    )
    suspend fun getRootsForWord(wordId: Long): List<WordRootEntity>

    @Query(
        "SELECT r.* FROM word_root r INNER JOIN word_root_rel rel ON rel.root_id = r.id " +
            "WHERE rel.word_id = :wordId ORDER BY r.id ASC"
    )
    fun observeRootsForWord(wordId: Long): Flow<List<WordRootEntity>>

    @Query(
        "SELECT rel.root_id AS rootId, rel.word_id AS wordId FROM word_root_rel rel " +
            "WHERE rel.root_id IN (:rootIds) AND rel.word_id != :excludeWordId " +
            "ORDER BY rel.root_id ASC, rel.word_id ASC"
    )
    suspend fun getRootRelations(rootIds: List<Long>, excludeWordId: Long): List<RootRelationRow>

    // ---------- 词表读取 ----------

    @Query("SELECT * FROM word ORDER BY spelling COLLATE NOCASE ASC, spelling ASC")
    fun observeAllWords(): Flow<List<WordEntity>>

    @Query("SELECT * FROM word ORDER BY spelling COLLATE NOCASE ASC, spelling ASC")
    suspend fun getAllWords(): List<WordEntity>

    /** pattern 为已转义（ESCAPE '\'）且以 % 结尾的 LIKE 模式；按拼写长度、字母序。 */
    @Query(
        "SELECT * FROM word WHERE spelling LIKE :pattern ESCAPE '\\' " +
            "ORDER BY length(spelling) ASC, spelling COLLATE NOCASE ASC, spelling ASC LIMIT :limit"
    )
    suspend fun searchByPrefix(pattern: String, limit: Int): List<WordEntity>

    @Query("SELECT id, spelling FROM word")
    suspend fun getAllWordSpellings(): List<WordSpellingRow>

    @Query("SELECT COUNT(*) FROM word")
    suspend fun countWords(): Int

    @Query("SELECT COUNT(*) FROM word_form")
    suspend fun countForms(): Int

    @Query("SELECT COUNT(*) FROM word_root")
    suspend fun countRoots(): Int

    @Query("SELECT COUNT(*) FROM word_root_rel")
    suspend fun countRootRels(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWords(words: List<WordEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWordForms(forms: List<WordFormEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWordRoots(roots: List<WordRootEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWordRootRels(rels: List<WordRootRelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWord(word: WordEntity)

    @Query("DELETE FROM word_form")
    suspend fun clearWordForms()

    @Query("DELETE FROM word_root_rel")
    suspend fun clearWordRootRels()

    @Query("DELETE FROM word_root")
    suspend fun clearWordRoots()

    @Query("DELETE FROM word")
    suspend fun clearWords()
}
