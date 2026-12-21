package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 生词本条目。增删由仓库层同步生词本虚拟词书的 book_word 与 book.total。 */
@Entity(
    tableName = "notebook_item",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class NotebookItemEntity(
    @PrimaryKey @ColumnInfo(name = "word_id") val wordId: Long,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/** 单词笔记。 */
@Entity(
    tableName = "note",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["word_id"], name = "idx_note_word")],
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "word_id") val wordId: Long,
    val content: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** 键值元数据（dict_version / imported_at / app_schema_version / session_snapshot 等）。 */
@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
)
