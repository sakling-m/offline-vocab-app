package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 单词学习状态（每词全局一行）。
 * status：LEARNING / REVIEW / RELEARNING / MASTERED；mastered_by：MANUAL / GRADUATED（可空）。
 */
@Entity(
    tableName = "study_state",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["due_at"], name = "idx_study_due"),
        Index(value = ["status", "due_at"], name = "idx_study_status_due"),
    ],
)
data class StudyStateEntity(
    @PrimaryKey @ColumnInfo(name = "word_id") val wordId: Long,
    val status: String,
    val stability: Double,
    val difficulty: Double,
    @ColumnInfo(name = "due_at") val dueAt: Long,
    @ColumnInfo(name = "last_review_at") val lastReviewAt: Long,
    val reps: Int,
    val lapses: Int,
    @ColumnInfo(name = "mastered_at") val masteredAt: Long? = null,
    @ColumnInfo(name = "mastered_by") val masteredBy: String? = null,
)

/** 评分日志；session_type：LEARN / REVIEW / REVIEW_VERIFY；rating：1..4。 */
@Entity(
    tableName = "review_log",
    foreignKeys = [
        ForeignKey(
            entity = WordEntity::class,
            parentColumns = ["id"],
            childColumns = ["word_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["word_id", "reviewed_at"], name = "idx_review_log_word")],
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "word_id") val wordId: Long,
    @ColumnInfo(name = "session_type") val sessionType: String,
    val rating: Int,
    @ColumnInfo(name = "elapsed_days") val elapsedDays: Double,
    @ColumnInfo(name = "scheduled_days") val scheduledDays: Double,
    @ColumnInfo(name = "reviewed_at") val reviewedAt: Long,
)

/** 每日统计（day = yyyy-MM-dd 本地日期）。 */
@Entity(tableName = "daily_stat")
data class DailyStatEntity(
    @PrimaryKey val day: String,
    @ColumnInfo(name = "new_learned") val newLearned: Int,
    val reviews: Int,
    @ColumnInfo(name = "again_count") val againCount: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
)

/** 到期查询投影：学习状态 + 单词（列名无重叠，直接双 @Embedded）。 */
data class DueWordRow(
    @Embedded val state: StudyStateEntity,
    @Embedded val word: WordEntity,
)

/** 错词聚合投影（最近 30 天 rating=1）。 */
data class WrongCountRow(
    val wordId: Long,
    val wrongCount: Int,
    val lastWrongAt: Long,
)
