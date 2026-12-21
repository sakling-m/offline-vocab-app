package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 词书。code 唯一；source 取 ecdict/import/bbdc_export/notebook；is_custom 对应 v2.2 §6。
 * 生词本虚拟词书固定 code='notebook'、source='notebook'、id 由实现分配（A04 保证存在）。
 */
@Entity(
    tableName = "book",
    indices = [Index(value = ["code"], unique = true, name = "index_book_code")],
)
data class BookEntity(
    @PrimaryKey val id: Long,
    val code: String,
    val name: String,
    val total: Int,
    @ColumnInfo(name = "is_custom", defaultValue = "0") val isCustom: Boolean = false,
    @ColumnInfo(defaultValue = "ecdict") val source: String = "ecdict",
    @ColumnInfo(name = "created_at") val createdAt: Long? = null,
)

/** 词书 ↔ 单词（position 从 1 开始，词书内排序）。 */
@Entity(
    tableName = "book_word",
    primaryKeys = ["book_id", "word_id"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
        ),
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
        ),
    ],
    indices = [
        Index(value = ["book_id", "position"], name = "idx_book_word_pos"),
        Index(value = ["word_id"], name = "idx_book_word_word"),
    ],
)
data class BookWordEntity(
    @ColumnInfo(name = "book_id") val bookId: Long,
    @ColumnInfo(name = "word_id") val wordId: Long,
    val position: Int,
)

/** 每本词书的新词学习游标。 */
@Entity(
    tableName = "book_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BookProgressEntity(
    @PrimaryKey @ColumnInfo(name = "book_id") val bookId: Long,
    val cursor: Int,
    @ColumnInfo(name = "started_at") val startedAt: Long? = null,
)

/** 词书学习单元范围（position 闭区间）；无行表示整本。 */
@Entity(
    tableName = "book_unit_range",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BookUnitRangeEntity(
    @PrimaryKey @ColumnInfo(name = "book_id") val bookId: Long,
    @ColumnInfo(name = "start_pos") val startPos: Int,
    @ColumnInfo(name = "end_pos") val endPos: Int,
)
