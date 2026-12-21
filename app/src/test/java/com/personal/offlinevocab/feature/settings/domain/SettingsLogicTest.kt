package com.personal.offlinevocab.feature.settings.domain

import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.BackupCounts
import com.personal.offlinevocab.core.model.BackupImportMode
import com.personal.offlinevocab.core.model.ThemeMode
import com.personal.offlinevocab.ui.theme.AppFontFamily
import com.personal.offlinevocab.ui.theme.FontScalePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A14b 设置/备份/关于纯逻辑单测（纯 JVM，无 Robolectric）。 */
class SettingsLogicTest {

    @Test
    fun validateDailyNew_acceptsRangeAndTrims_rejectsBlankNonIntegerAndOutOfRange() {
        assertEquals(IntInputResult.Valid(1), validateDailyNewInput("1"))
        assertEquals(IntInputResult.Valid(500), validateDailyNewInput(" 500 "))
        assertEquals(IntInputResult.Valid(20), validateDailyNewInput("20"))
        assertTrue(validateDailyNewInput("").let { it is IntInputResult.Invalid })
        assertTrue(validateDailyNewInput("   ").let { it is IntInputResult.Invalid && it.message.contains("请输入") })
        assertTrue(validateDailyNewInput("abc").let { it is IntInputResult.Invalid && it.message.contains("整数") })
        assertTrue(validateDailyNewInput("0").let { it is IntInputResult.Invalid && it.message.contains("1–500") })
        assertTrue(validateDailyNewInput("501").let { it is IntInputResult.Invalid && it.message.contains("1–500") })
        assertTrue(validateDailyNewInput("-3").let { it is IntInputResult.Invalid })
    }

    @Test
    fun validateDailyReviewLimit_acceptsRange_rejectsInvalid() {
        assertEquals(IntInputResult.Valid(10), validateDailyReviewLimitInput("10"))
        assertEquals(IntInputResult.Valid(1000), validateDailyReviewLimitInput("1000"))
        assertTrue(validateDailyReviewLimitInput("").let { it is IntInputResult.Invalid })
        assertTrue(validateDailyReviewLimitInput("x").let { it is IntInputResult.Invalid && it.message.contains("整数") })
        assertTrue(validateDailyReviewLimitInput("9").let { it is IntInputResult.Invalid && it.message.contains("10–1000") })
        assertTrue(validateDailyReviewLimitInput("1001").let { it is IntInputResult.Invalid && it.message.contains("10–1000") })
    }

    @Test
    fun validateAutoGraduateThresholdDays_zeroOrAtLeast30() {
        assertEquals(IntInputResult.Valid(0), validateAutoGraduateDaysInput("0"))
        assertEquals(IntInputResult.Valid(30), validateAutoGraduateDaysInput("30"))
        assertEquals(IntInputResult.Valid(365), validateAutoGraduateDaysInput(" 365 "))
        assertTrue(validateAutoGraduateDaysInput("").let { it is IntInputResult.Invalid })
        assertTrue(validateAutoGraduateDaysInput("abc").let { it is IntInputResult.Invalid && it.message.contains("整数") })
        assertTrue(validateAutoGraduateDaysInput("-1").let { it is IntInputResult.Invalid && it.message.contains("不能为负数") })
        (1..29).forEach { days ->
            val result = validateAutoGraduateDaysInput(days.toString())
            assertTrue("days=$days should be invalid", result is IntInputResult.Invalid)
            assertTrue((result as IntInputResult.Invalid).message.contains("30"))
        }
    }

    @Test
    fun speechRateOptions_coverRangeAndNearestPicksClosest() {
        assertEquals(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f), SPEECH_RATE_OPTIONS)
        assertEquals(0.5f, nearestSpeechRate(0.5f))
        assertEquals(1.0f, nearestSpeechRate(1.0f))
        assertEquals(1.5f, nearestSpeechRate(1.5f))
        assertEquals(0.75f, nearestSpeechRate(0.7f))
        assertEquals(1.25f, nearestSpeechRate(1.2f))
        assertEquals(0.5f, nearestSpeechRate(0.1f))
        assertEquals(1.5f, nearestSpeechRate(9f))
        assertEquals(1.0f, nearestSpeechRate(Float.NaN))
        assertEquals("0.5×", speechRateLabel(0.5f))
        assertEquals("0.75×", speechRateLabel(0.75f))
        assertEquals("1.0×", speechRateLabel(1.0f))
        assertEquals("1.25×", speechRateLabel(1.25f))
        assertEquals("1.5×", speechRateLabel(1.5f))
    }

    @Test
    fun themeFontScaleAndFontFamilyOptions_mapToA06Enums() {
        assertEquals(listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK), THEME_MODE_OPTIONS)
        assertEquals("跟随系统", themeModeLabel(ThemeMode.SYSTEM))
        assertEquals("浅色", themeModeLabel(ThemeMode.LIGHT))
        assertEquals("深色", themeModeLabel(ThemeMode.DARK))
        assertEquals(
            listOf(FontScalePreset.SMALL, FontScalePreset.STANDARD, FontScalePreset.LARGE, FontScalePreset.EXTRA_LARGE),
            FONT_SCALE_PRESET_OPTIONS,
        )
        assertEquals(listOf(0.85f, 1.0f, 1.15f, 1.3f), FONT_SCALE_PRESET_OPTIONS.map { it.scale })
        assertEquals("小 0.85×", fontScalePresetDetail(FontScalePreset.SMALL))
        assertEquals("标准 1.0×", fontScalePresetDetail(FontScalePreset.STANDARD))
        assertEquals("大 1.15×", fontScalePresetDetail(FontScalePreset.LARGE))
        assertEquals("特大 1.3×", fontScalePresetDetail(FontScalePreset.EXTRA_LARGE))
        assertEquals(AppFontFamily.entries.toList(), FONT_FAMILY_OPTIONS)
        assertEquals(5, FONT_FAMILY_OPTIONS.size)
        assertEquals(listOf(2, 4, 6), LISTEN_INTERVAL_OPTIONS)

        val defaults = AppSettings.DEFAULTS
        assertEquals(FontScalePreset.STANDARD, FontScalePreset.nearest(defaults.fontScale))
        assertEquals("标准 1.0×", currentFontScaleDescription(defaults))
        assertEquals("系统默认", currentFontFamilyLabel(defaults))
        val custom = defaults.copy(fontScale = 1.14f, fontFamily = "monospace")
        assertEquals("大 1.15×", currentFontScaleDescription(custom))
        assertEquals("等宽体", currentFontFamilyLabel(custom))
        // 未知字体标识按 A06 口径回退系统默认。
        assertEquals("系统默认", currentFontFamilyLabel(defaults.copy(fontFamily = "no-such-font")))
    }

    @Test
    fun backupFileNameAndTimestamp_useGivenZone() {
        val t0 = 1797732000000L // 2026-12-20T02:00:00Z
        assertEquals(
            "offline-vocab-backup-20261220-1000.json",
            formatBackupFileName(t0, ZoneId.of("Asia/Shanghai")),
        )
        assertEquals(
            "offline-vocab-backup-20261220-0200.json",
            formatBackupFileName(t0, ZoneId.of("UTC")),
        )
        assertEquals("2026-12-20 10:00", formatSettingsDateTime(t0, ZoneId.of("Asia/Shanghai")))
        assertEquals("2026-12-19 21:00", formatSettingsDateTime(t0, ZoneId.of("America/New_York")))
    }

    @Test
    fun formatByteSize_handlesBytesKbMb() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("512 B", formatByteSize(512))
        assertEquals("1.0 KB", formatByteSize(1024))
        assertEquals("2.5 KB", formatByteSize(2560))
        assertEquals("1.5 MB", formatByteSize(1024L * 1024L + 512L * 1024L))
        assertEquals("0 B", formatByteSize(-5))
    }

    @Test
    fun backupCountsRows_andModeLabels_areStable() {
        val counts = BackupCounts(
            studyStates = 1,
            reviewLogs = 2,
            dailyStats = 3,
            notebookItems = 4,
            notes = 5,
            settings = 19,
            customBooks = 1,
            customBookWords = 2,
            bookProgress = 2,
            dictSources = 2,
            lookupHistory = 2,
            lookupFavorites = 2,
        )
        val rows = backupCountsRows(counts)
        assertEquals(12, rows.size)
        assertEquals(listOf(
            "学习状态" to "1 条",
            "复习记录" to "2 条",
            "每日统计" to "3 天",
            "生词本条目" to "4 条",
            "笔记" to "5 条",
            "设置项" to "19 项",
            "自定义词书" to "1 本",
            "自定义词书词条" to "2 词",
            "词书进度" to "2 条",
            "扩展词典元数据" to "2 部",
            "查词历史" to "2 条",
            "查词收藏" to "2 条",
        ), rows)
        assertEquals("合并导入", backupImportModeLabel(BackupImportMode.MERGE))
        assertEquals("替换导入", backupImportModeLabel(BackupImportMode.REPLACE))
        assertTrue(backupImportModeDescription(BackupImportMode.MERGE).contains("保留"))
        assertTrue(backupImportModeDescription(BackupImportMode.REPLACE).contains("替换"))
        assertTrue(backupImportConfirmTitle(BackupImportMode.MERGE).contains("合并"))
        assertTrue(backupImportConfirmTitle(BackupImportMode.REPLACE).contains("替换"))
        assertTrue(backupImportConfirmMessage(BackupImportMode.REPLACE).contains("不可撤销"))
        assertTrue(backupImportConfirmMessage(BackupImportMode.REPLACE).contains("扩展词典正文"))
        assertTrue(backupImportConfirmMessage(BackupImportMode.MERGE).contains("不会清空"))
    }

    @Test
    fun noticeBuilders_haveStableMessages() {
        assertEquals("每日新词数已保存：30", settingsSavedNotice("每日新词数", "30"))
        assertEquals("保存失败：未知错误", settingsSaveErrorNotice(null))
        assertEquals("保存失败：IO", settingsSaveErrorNotice("IO"))
        assertEquals("备份已导出：a.json", backupExportSavedNotice("a.json"))
        assertEquals("已取消保存备份", backupExportCanceledNotice())
        assertEquals("导出失败：磁盘满", backupExportErrorNotice("磁盘满"))
        assertEquals("导出失败：未知错误", backupExportErrorNotice(" "))
        assertEquals("已取消选择备份文件", backupImportCanceledNotice())
        assertEquals("备份校验未通过，现有数据未改动", backupImportInvalidNotice())
        assertTrue(backupImportReadErrorDetail("权限不足").contains("读取备份文件失败"))
        assertTrue(backupImportReadErrorDetail(null).contains("未知错误"))
        assertEquals("备份导入完成（合并导入）", backupImportSucceededNotice(BackupImportMode.MERGE))
        assertEquals("备份导入完成（替换导入）", backupImportSucceededNotice(BackupImportMode.REPLACE))
        assertEquals("导入失败，现有数据未改动", backupImportFailedNotice())
        assertEquals("已清空在线缓存", onlineCacheClearedNotice())
        assertTrue(onlineCacheClearErrorNotice("x").contains("清空在线缓存失败"))
    }

    @Test
    fun aboutInfo_containsRequiredComplianceStatements() {
        assertEquals("核心离线可用、联网仅增强、不登录不收集数据", AboutInfo.OFFLINE_STATEMENT)
        assertTrue(AboutInfo.OFFLINE_STATEMENT.contains("核心离线可用") && AboutInfo.OFFLINE_STATEMENT.contains("联网仅增强"))
        assertTrue(AboutInfo.OFFLINE_STATEMENT.contains("不登录不收集数据"))
        assertTrue(AboutInfo.LICENSE_ECDICT.contains("ECDICT"))
        assertTrue(AboutInfo.LICENSE_ECDICT.contains("MIT"))
        assertTrue(AboutInfo.LICENSE_ECDICT.contains("wordroot"))
        assertTrue(AboutInfo.LICENSE_ECDICT.contains("内置词库仅 ECDICT"))
        assertTrue(AboutInfo.LICENSE_TATOEBA.contains("Tatoeba"))
        assertTrue(AboutInfo.LICENSE_TATOEBA.contains("CC-BY 2.0 FR"))
        assertTrue(AboutInfo.LICENSE_TATOEBA.contains("当前版本未内置"))
        assertTrue(AboutInfo.LICENSE_FSRS.contains("FSRS"))
        assertTrue(AboutInfo.LICENSE_FSRS.contains("MIT"))
        assertTrue(AboutInfo.EXTENSION_POLICY.contains("扩展词典由用户自行导入"))
        assertTrue(AboutInfo.EXTENSION_POLICY.contains("版权归原词典作者"))
        assertTrue(AboutInfo.EXTENSION_POLICY.contains("不内置任何第三方版权词典内容"))
        assertTrue(AboutInfo.PRIVACY.contains("不登录") && AboutInfo.PRIVACY.contains("不上传"))
        assertTrue(AboutInfo.PRIVACY.contains("不申请存储读写权限"))
        assertTrue(AboutInfo.ORIGINAL_CONTENT_NOTE.contains("不使用、不搬运原版 App"))
        assertTrue(AboutInfo.RESERVED_SETTINGS_NOTE.contains("精简学习模式"))
        assertTrue(AboutInfo.RESERVED_SETTINGS_NOTE.contains("每日提醒"))
        // 关于页文案不出现原版 App 名称。
        val allText = listOf(
            AboutInfo.OFFLINE_STATEMENT,
            AboutInfo.OFFLINE_DETAIL,
            AboutInfo.LICENSE_ECDICT,
            AboutInfo.LICENSE_TATOEBA,
            AboutInfo.LICENSE_FSRS,
            AboutInfo.EXTENSION_POLICY,
            AboutInfo.PRIVACY,
            AboutInfo.ORIGINAL_CONTENT_NOTE,
            AboutInfo.RESERVED_SETTINGS_NOTE,
            AboutInfo.ABOUT_SUBTITLE,
        ).joinToString("\n")
        assertFalse(allText.contains("不背单词"))
        assertFalse(allText.contains("BeiWords"))
    }
}
