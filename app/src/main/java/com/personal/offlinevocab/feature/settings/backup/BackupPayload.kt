package com.personal.offlinevocab.feature.settings.backup

import com.personal.offlinevocab.core.model.BACKUP_SCHEMA_VERSION

/**
 * 备份 JSON v3 的内存载荷（与磁盘 JSON 一一对应；纯 Kotlin，无 Android/Room 依赖）。
 * 单词统一按 spelling 引用（自定义词书按 spelling/释义存，不存 word id），
 * 词书按 code 引用（自定义词书 code 与内置/生词本 code），避免数据库自增 id 跨设备不稳定。
 * 不包含扩展词典正文（dict_entry）与在线查询缓存（online_lookup_cache）。
 */
data class BackupPayload(
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val exportedAt: Long,
    val appVersion: String,
    val includeLookupHistory: Boolean,
    val activeBookCode: String?,
    val settings: Map<String, String>,
    val words: List<BackupWordRecord>,
    val books: List<BackupBookRecord>,
    val bookProgress: List<BackupBookProgressRecord>,
    val bookUnitRanges: List<BackupBookUnitRangeRecord>,
    val studyStates: List<BackupStudyStateRecord>,
    val reviewLogs: List<BackupReviewLogRecord>,
    val dailyStats: List<BackupDailyStatRecord>,
    val notebookItems: List<BackupNotebookItemRecord>,
    val notes: List<BackupNoteRecord>,
    val dictSources: List<BackupDictSourceRecord>,
    val lookupHistory: List<BackupLookupHistoryRecord>,
    val lookupFavorites: List<BackupLookupFavoriteRecord>,
)

/** 备份中的自定义导入词（word.source=import）完整记录。 */
data class BackupWordRecord(
    val spelling: String,
    val translation: String,
    val sw: String = "",
    val phonetic: String = "",
    val definition: String = "",
    val pos: String = "",
    val collins: Int = 0,
    val oxford: Int = 0,
    val bnc: Int? = null,
    val frq: Int? = null,
    val tag: String = "",
    val source: String = "import",
)

/** 备份中的自定义词书（不含内置词书与生词本虚拟词书）。 */
data class BackupBookRecord(
    val code: String,
    val name: String,
    val source: String,
    val createdAt: Long? = null,
    val words: List<BackupBookWordRecord> = emptyList(),
)

/** 自定义词书词条：spelling + 释义 + position（从 1 开始）。 */
data class BackupBookWordRecord(
    val spelling: String,
    val translation: String,
    val position: Int,
)

/** 词书新词游标（按 book_code 引用）。 */
data class BackupBookProgressRecord(
    val bookCode: String,
    val cursor: Int,
    val startedAt: Long? = null,
)

/** 词书单元范围（按 book_code 引用）。 */
data class BackupBookUnitRangeRecord(
    val bookCode: String,
    val startPos: Int,
    val endPos: Int,
)

/** 学习状态（含 MASTERED 与 masteredAt/masteredBy）。 */
data class BackupStudyStateRecord(
    val spelling: String,
    val status: String,
    val stability: Double,
    val difficulty: Double,
    val dueAt: Long,
    val lastReviewAt: Long,
    val reps: Int,
    val lapses: Int,
    val masteredAt: Long? = null,
    val masteredBy: String? = null,
)

/** 复习日志（不存自增 id；MERGE 按自然键去重）。 */
data class BackupReviewLogRecord(
    val spelling: String,
    val sessionType: String,
    val rating: Int,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val reviewedAt: Long,
)

/** 每日统计。 */
data class BackupDailyStatRecord(
    val day: String,
    val newLearned: Int,
    val reviews: Int,
    val againCount: Int,
    val durationMs: Long,
)

/** 生词本条目（同步重建生词本虚拟词书 book_word 与 total）。 */
data class BackupNotebookItemRecord(
    val spelling: String,
    val addedAt: Long,
)

/** 笔记（不存自增 id）。 */
data class BackupNoteRecord(
    val spelling: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** 扩展词典元数据（仅 dict_source 行，不含 dict_entry 正文）。 */
data class BackupDictSourceRecord(
    val id: Long,
    val title: String,
    val description: String? = null,
    val author: String? = null,
    val email: String? = null,
    val website: String? = null,
    val copyright: String? = null,
    val kind: String = "lingoes_txt",
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long? = null,
)

/** 查词历史（includeLookupHistory=false 时导出为空）。 */
data class BackupLookupHistoryRecord(
    val query: String,
    val lookedAt: Long,
)

/** 查词收藏（始终导出）。 */
data class BackupLookupFavoriteRecord(
    val query: String,
    val addedAt: Long,
)

/** 备份 JSON 中已知设置键（不含 active_book_id；当前词书以 active_book_code 表示）。 */
object BackupSettingKeys {
    const val DAILY_NEW = "daily_new"
    const val DAILY_REVIEW_LIMIT = "daily_review_limit"
    const val AUTO_PRONOUNCE = "auto_pronounce"
    const val SPEECH_RATE = "speech_rate"
    const val SHOW_ENGLISH_DEFINITION = "show_english_definition"
    const val THEME_MODE = "theme_mode"
    const val FONT_SCALE = "font_scale"
    const val FONT_FAMILY = "font_family"
    const val PASS_STREAK = "pass_streak"
    const val AUTO_GRADUATE_THRESHOLD_DAYS = "auto_graduate_threshold_days"
    const val ONBOARDING_DONE = "onboarding_done"
    const val ONLINE_LOOKUP_ENABLED = "online_lookup_enabled"
    const val ONLINE_LOOKUP_AUTO = "online_lookup_auto"
    const val LISTEN_INTERVAL_SECONDS = "listen_interval_seconds"
    const val LISTEN_KEEP_SCREEN_ON = "listen_keep_screen_on"
    const val SIMPLE_MODE = "simple_mode"
    const val REMINDER_ENABLED = "reminder_enabled"
    const val REMINDER_MINUTES = "reminder_minutes"

    /** 固定导出顺序；同时用于校验未知设置键。 */
    val ORDERED: List<String> = listOf(
        DAILY_NEW,
        DAILY_REVIEW_LIMIT,
        AUTO_PRONOUNCE,
        SPEECH_RATE,
        SHOW_ENGLISH_DEFINITION,
        THEME_MODE,
        FONT_SCALE,
        FONT_FAMILY,
        PASS_STREAK,
        AUTO_GRADUATE_THRESHOLD_DAYS,
        ONBOARDING_DONE,
        ONLINE_LOOKUP_ENABLED,
        ONLINE_LOOKUP_AUTO,
        LISTEN_INTERVAL_SECONDS,
        LISTEN_KEEP_SCREEN_ON,
        SIMPLE_MODE,
        REMINDER_ENABLED,
        REMINDER_MINUTES,
    )

    val ALL: Set<String> = ORDERED.toSet()
}
