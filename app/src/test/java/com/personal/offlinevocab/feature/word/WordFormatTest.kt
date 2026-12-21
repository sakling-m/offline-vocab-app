package com.personal.offlinevocab.feature.word

import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Note
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.feature.word.ui.NoteRowUi
import com.personal.offlinevocab.feature.word.ui.WordDetailMode
import com.personal.offlinevocab.feature.word.ui.WordDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** A10 纯 JVM 测试：展示格式化、状态/词形/关系映射、时间格式化（含时区切换/跨日/跨年/夏令时）与笔记校验。 */
class WordFormatTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")

    private fun state(wordId: Long, status: CardStatus, stability: Double = 1.0, masteredBy: MasteredBy? = null) =
        StudyState(
            wordId = wordId,
            status = status,
            stability = stability,
            difficulty = 5.0,
            dueAt = 1_800_000_000_000L,
            lastReviewAt = 1_797_000_000_000L,
            reps = 1,
            lapses = 0,
            masteredAt = if (masteredBy != null) 1_797_000_000_000L else null,
            masteredBy = masteredBy,
        )

    @Test
    fun studyStateLabel_mapsAllStatusesAndNull() {
        assertEquals("未学习", studyStateLabel(null))
        assertEquals("学习中", studyStateLabel(state(1, CardStatus.LEARNING)))
        assertEquals("复习中", studyStateLabel(state(1, CardStatus.REVIEW)))
        assertEquals("重学中", studyStateLabel(state(1, CardStatus.RELEARNING)))
        assertEquals("已掌握", studyStateLabel(state(1, CardStatus.MASTERED, masteredBy = MasteredBy.MANUAL)))
        assertEquals("已掌握", studyStateLabel(state(1, CardStatus.MASTERED, masteredBy = MasteredBy.GRADUATED)))
    }

    @Test
    fun proficiencyLevelLabel_clampsToZeroThroughSeven() {
        assertEquals("L0", proficiencyLevelLabel(-3))
        assertEquals("L0", proficiencyLevelLabel(0))
        assertEquals("L2", proficiencyLevelLabel(2))
        assertEquals("L7", proficiencyLevelLabel(7))
        assertEquals("L7", proficiencyLevelLabel(99))
    }

    @Test
    fun wordFormKindLabel_mapsKnownKindsAndFallsBack() {
        assertEquals("过去式", wordFormKindLabel("p"))
        assertEquals("过去分词", wordFormKindLabel("d"))
        assertEquals("现在分词", wordFormKindLabel("i"))
        assertEquals("第三人称单数", wordFormKindLabel("3"))
        assertEquals("比较级", wordFormKindLabel("r"))
        assertEquals("最高级", wordFormKindLabel("t"))
        assertEquals("复数", wordFormKindLabel("s"))
        assertEquals("过去式", wordFormKindLabel(" P "))
        assertEquals("x", wordFormKindLabel("x"))
        assertEquals("词形", wordFormKindLabel("   "))
    }

    @Test
    fun relationLabel_mapsKnownRelationsAndFallsBack() {
        assertEquals("同根词", relationLabel("same-root"))
        assertEquals("派生词", relationLabel("derived"))
        assertEquals("原型词", relationLabel("lemma"))
        assertEquals("同根词", relationLabel("SAME-ROOT"))
        assertEquals("同根词", relationLabel(" Same-Root "))
        assertEquals("related", relationLabel("related"))
        assertEquals("相关词", relationLabel(""))
    }

    @Test
    fun bookLabel_prefersRepoNameThenBuiltinFallbackThenCode() {
        assertEquals("四级", resolveBookLabel("cet4", "四级"))
        assertEquals("我的词书", resolveBookLabel("custom_x", "  我的词书  "))
        assertEquals("四级", resolveBookLabel("cet4", null))
        assertEquals("四级", resolveBookLabel("CET4", "   "))
        assertEquals("中考", bookFallbackName("zk"))
        assertEquals("生词本", bookFallbackName("notebook"))
        assertEquals("GRE", bookFallbackName("gre"))
        assertEquals("unknown-book", bookFallbackName("unknown-book"))
        assertEquals("unknown-book", resolveBookLabel("unknown-book", null))
    }

    @Test
    fun wrongCountLabel_andNoteIsEdited() {
        assertEquals("错误 0 次", wrongCountLabel(0))
        assertEquals("错误 3 次", wrongCountLabel(3))
        assertEquals("错误 0 次", wrongCountLabel(-5))
        val base = Note(id = 7, wordId = 1, content = "x", createdAt = 1000L, updatedAt = 1000L)
        assertFalse(noteIsEdited(base))
        assertTrue(noteIsEdited(base.copy(updatedAt = 1001L)))
    }

    @Test
    fun formatDateTime_usesProvidedZone() {
        val noon = 1_797_732_000_000L // 2026-12-20 10:00:00 +08:00 = 2026-12-20 02:00:00 UTC
        assertEquals("2026-12-20 10:00", formatDateTime(noon, shanghai))
        assertEquals("2026-12-20 02:00", formatDateTime(noon, utc))
        assertEquals("2026-12-19 21:00", formatDateTime(noon, newYork))
    }

    @Test
    fun formatRelativeDateTime_todayYesterdaySameYearCrossYear() {
        val now = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
            ZonedDateTime.of(y, m, d, h, min, 0, 0, shanghai).toInstant().toEpochMilli()

        assertEquals("今天 09:00", formatRelativeDateTime(at(2026, 12, 20, 9, 0), now, shanghai))
        assertEquals("今天 10:00", formatRelativeDateTime(now, now, shanghai))
        assertEquals("昨天 10:00", formatRelativeDateTime(at(2026, 12, 19, 10, 0), now, shanghai))
        assertEquals("12-10 10:00", formatRelativeDateTime(at(2026, 12, 10, 10, 0), now, shanghai))
        assertEquals("01-05 08:30", formatRelativeDateTime(at(2026, 1, 5, 8, 30), now, shanghai))

        val janNow = at(2026, 1, 2, 8, 0)
        assertEquals("2025-12-31 09:00", formatRelativeDateTime(at(2025, 12, 31, 9, 0), janNow, shanghai))
        assertEquals("昨天 23:00", formatRelativeDateTime(at(2026, 1, 1, 23, 0), janNow, shanghai))
    }

    @Test
    fun formatRelativeDateTime_usesLocalCalendarDayNot24Hours() {
        // 上海 00:30 的 40 分钟前是前一天 23:50 → 昨天（不是“今天”）。
        val now = ZonedDateTime.of(2026, 12, 20, 0, 30, 0, 0, shanghai).toInstant().toEpochMilli()
        val before = ZonedDateTime.of(2026, 12, 19, 23, 50, 0, 0, shanghai).toInstant().toEpochMilli()
        assertEquals("昨天 23:50", formatRelativeDateTime(before, now, shanghai))
    }

    @Test
    fun formatRelativeDateTime_switchingZoneChangesCalendarDay() {
        // 同一时刻：上海已是 12-21 00:30（UTC 12-20 16:30）；目标 12-20 15:00Z = 上海 12-20 23:00。
        val now = ZonedDateTime.of(2026, 12, 20, 16, 30, 0, 0, utc).toInstant().toEpochMilli()
        val target = ZonedDateTime.of(2026, 12, 20, 15, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals("昨天 23:00", formatRelativeDateTime(target, now, shanghai))
        assertEquals("今天 15:00", formatRelativeDateTime(target, now, utc))
        // 纽约 12-20 11:30（EST），目标 12-20 10:00 → 今天。
        assertEquals("今天 10:00", formatRelativeDateTime(target, now, newYork))
    }

    @Test
    fun formatRelativeDateTime_handlesDstTransitionDay() {
        // 纽约 2026-03-08 02:00 EST → 03:00 EDT（23 小时日）；次日 10:00 看前一天 10:00 仍是“昨天”。
        val now = ZonedDateTime.of(2026, 3, 9, 10, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val dstDay = ZonedDateTime.of(2026, 3, 8, 10, 0, 0, 0, newYork).toInstant().toEpochMilli()
        assertEquals("昨天 10:00", formatRelativeDateTime(dstDay, now, newYork))
        // 纽约 03-08 20:00 已是 EDT（UTC-4）= 上海 03-09 08:00；now 纽约 03-09 10:00 EDT = 上海 03-09 22:00。
        // 同一绝对时刻在纽约是“昨天”，在上海是“今天”。
        val lateDstDay = ZonedDateTime.of(2026, 3, 8, 20, 0, 0, 0, newYork).toInstant().toEpochMilli()
        assertEquals("昨天 20:00", formatRelativeDateTime(lateDstDay, now, newYork))
        assertEquals("今天 08:00", formatRelativeDateTime(lateDstDay, now, shanghai))
    }

    @Test
    fun validateNoteContent_trimsBlankAndAcceptsText() {
        assertNull(validateNoteContent("hello"))
        assertNull(validateNoteContent("  hello  "))
        assertEquals(NOTE_BLANK_ERROR, validateNoteContent(""))
        assertEquals(NOTE_BLANK_ERROR, validateNoteContent("   \n\t  "))
        assertEquals("笔记内容不能为空", validateNoteContent(" "))
    }

    @Test
    fun wordDetailUiState_derivedFields() {
        val word = Word(id = 3, spelling = "apple", translation = "n. 苹果")
        val mastered = state(3, CardStatus.MASTERED, masteredBy = MasteredBy.MANUAL)
        val detail = WordDetail(word = word, studyState = mastered, inNotebook = true)
        val ui = WordDetailUiState(
            wordId = 3,
            mode = WordDetailMode.CONTENT,
            detail = detail,
            notes = listOf(NoteRowUi(Note(1, 3, "note", 10, 20), "1970-01-01 08:00", edited = true)),
            dotLevel = 7,
        )
        assertEquals(word, ui.word)
        assertEquals(mastered, ui.studyState)
        assertTrue(ui.inNotebook)
        assertTrue(ui.isMastered)
        assertEquals(1, ui.notes.size)
        assertTrue(ui.notes.single().edited)

        val empty = WordDetailUiState(wordId = 99, mode = WordDetailMode.NOT_FOUND)
        assertNull(empty.word)
        assertNull(empty.studyState)
        assertFalse(empty.inNotebook)
        assertFalse(empty.isMastered)
        assertEquals(0, empty.dotLevel)
    }
}
