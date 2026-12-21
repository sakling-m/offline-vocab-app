package com.personal.offlinevocab.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DictDao {
    @Query(
        "SELECT ds.*, (SELECT COUNT(*) FROM dict_entry de WHERE de.source_id = ds.id) AS entry_count " +
            "FROM dict_source ds ORDER BY ds.sort_order ASC, ds.id ASC"
    )
    fun observeSources(): Flow<List<DictSourceWithCount>>

    @Query(
        "SELECT ds.*, (SELECT COUNT(*) FROM dict_entry de WHERE de.source_id = ds.id) AS entry_count " +
            "FROM dict_source ds WHERE ds.id = :sourceId"
    )
    suspend fun getSourceWithCount(sourceId: Long): DictSourceWithCount?

    @Query(
        "SELECT ds.*, (SELECT COUNT(*) FROM dict_entry de WHERE de.source_id = ds.id) AS entry_count " +
            "FROM dict_source ds WHERE ds.title = :title ORDER BY ds.id ASC LIMIT 1"
    )
    suspend fun findByTitle(title: String): DictSourceWithCount?

    @Query(
        "SELECT ds.*, (SELECT COUNT(*) FROM dict_entry de WHERE de.source_id = ds.id) AS entry_count " +
            "FROM dict_source ds WHERE ds.enabled = 1 ORDER BY ds.sort_order ASC, ds.id ASC"
    )
    suspend fun getEnabledSources(): List<DictSourceWithCount>

    @Query("SELECT * FROM dict_source ORDER BY sort_order ASC, id ASC")
    suspend fun getAllSources(): List<DictSourceEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM dict_source")
    suspend fun getMaxSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: DictSourceEntity): Long

    /** 按 id 更新元数据行（不删除行，不会触发词条级联删除，备份恢复用）。 */
    @Update
    suspend fun updateSource(source: DictSourceEntity): Int

    @Query("DELETE FROM dict_source WHERE id = :sourceId")
    suspend fun deleteSource(sourceId: Long)

    /** 删除全部词典及其词条（级联），仅用于测试/彻底清空，不用于备份 REPLACE。 */
    @Query("DELETE FROM dict_source")
    suspend fun clearSources()

    @Query("UPDATE dict_source SET enabled = :enabled WHERE id = :sourceId")
    suspend fun setEnabled(sourceId: Long, enabled: Boolean)

    @Query("UPDATE dict_source SET sort_order = :sortOrder WHERE id = :sourceId")
    suspend fun setSortOrder(sourceId: Long, sortOrder: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<DictEntryEntity>)

    @Query("SELECT COUNT(*) FROM dict_entry WHERE source_id = :sourceId")
    suspend fun countEntries(sourceId: Long): Int

    @Query("SELECT COUNT(*) FROM dict_entry")
    suspend fun countAllEntries(): Int

    @Query("SELECT * FROM dict_entry WHERE source_id = :sourceId ORDER BY id ASC LIMIT :limit OFFSET :offset")
    suspend fun getEntries(sourceId: Long, limit: Int, offset: Int): List<DictEntryEntity>

    /**
     * 单部词典内匹配词条：headword_lc 精确优先，其次 aliases 命中。
     * aliasToken 为 "\n" + queryLc + "\n"；aliases 以 '\n' 连接存储。
     */
    @Query(
        "SELECT * FROM dict_entry WHERE source_id = :sourceId " +
            "AND (headword_lc = :queryLc OR instr(char(10) || lower(ifnull(aliases, '')) || char(10), :aliasToken) > 0) " +
            "ORDER BY CASE WHEN headword_lc = :queryLc THEN 0 ELSE 1 END ASC, id ASC LIMIT 1"
    )
    suspend fun findMatchingEntry(sourceId: Long, queryLc: String, aliasToken: String): DictEntryEntity?

    /** pattern 为已转义（ESCAPE '\'）并以 % 结尾的 LIKE 模式。 */
    @Query(
        "SELECT DISTINCT de.headword FROM dict_entry de INNER JOIN dict_source ds ON ds.id = de.source_id " +
            "WHERE ds.enabled = 1 AND de.headword_lc LIKE :pattern ESCAPE '\\' " +
            "ORDER BY length(de.headword) ASC, de.headword COLLATE NOCASE ASC LIMIT :limit"
    )
    suspend fun suggestPrefix(pattern: String, limit: Int): List<String>
}
