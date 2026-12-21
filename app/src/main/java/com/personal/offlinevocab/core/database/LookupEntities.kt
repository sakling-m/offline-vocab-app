package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 用户导入的扩展词典元数据（不内置任何第三方版权词典内容）。 */
@Entity(tableName = "dict_source")
data class DictSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String? = null,
    val author: String? = null,
    val email: String? = null,
    val website: String? = null,
    val copyright: String? = null,
    @ColumnInfo(defaultValue = "lingoes_txt") val kind: String = "lingoes_txt",
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
    @ColumnInfo(name = "sort_order", defaultValue = "0") val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long? = null,
)

/**
 * 扩展词典词条。
 * aliases 以换行符 '\n' 连接保存（无候选词为 null）；匹配时使用
 * `instr(char(10) || lower(ifnull(aliases,'')) || char(10), char(10) || :queryLc || char(10)) > 0`。
 */
@Entity(
    tableName = "dict_entry",
    foreignKeys = [
        ForeignKey(
            entity = DictSourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["headword_lc"], name = "idx_dict_entry_word"),
        Index(value = ["source_id"], name = "idx_dict_entry_source"),
    ],
)
data class DictEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "source_id") val sourceId: Long,
    val headword: String,
    @ColumnInfo(name = "headword_lc") val headwordLc: String,
    val aliases: String? = null,
    val definition: String,
)

/** 词典来源 + 词条数投影。 */
data class DictSourceWithCount(
    @Embedded val source: DictSourceEntity,
    @ColumnInfo(name = "entry_count") val entryCount: Int,
)

/** 查词历史；同一 query 在仓库层以“先删后插”保持最新 looked_at。 */
@Entity(
    tableName = "lookup_history",
    primaryKeys = ["query", "looked_at"],
    indices = [Index(value = ["looked_at"], name = "idx_lookup_history_time")],
)
data class LookupHistoryEntity(
    val query: String,
    @ColumnInfo(name = "looked_at") val lookedAt: Long,
)

/** 查词收藏。 */
@Entity(tableName = "lookup_favorite")
data class LookupFavoriteEntity(
    @PrimaryKey val query: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/** 在线查词缓存（result 为 JSON 文本；可一键清空）。 */
@Entity(tableName = "online_lookup_cache")
data class OnlineLookupCacheEntity(
    @PrimaryKey @ColumnInfo(name = "query_lc") val queryLc: String,
    val result: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)
