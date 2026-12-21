package com.personal.offlinevocab.feature.review

import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.DailyStat
import com.personal.offlinevocab.core.model.DueWord
import com.personal.offlinevocab.core.model.HomeOverview
import com.personal.offlinevocab.core.model.LearnCommitResult
import com.personal.offlinevocab.core.model.LearnOutcome
import com.personal.offlinevocab.core.model.MasteredBy
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.ReviewApplyResult
import com.personal.offlinevocab.core.model.SessionSnapshot
import com.personal.offlinevocab.core.model.StudyState
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.repository.StudyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

private class ZoneClock(var current: Long, private var zone: ZoneId) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
    fun setZone(newZone: ZoneId) {
        zone = newZone
    }
}

private fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, zone: ZoneId): Long =
    ZonedDateTime.of(year, month, day, hour, minute, second, 0, zone).toInstant().toEpochMilli()

/** A04 文档口径的纯函数表达：dueAt < startOfNextLocalDay(now) 即今天到期（仅供本测试断言边界）。 */
private fun isDueToday(dueAt: Long, clock: AppClock, now: Long): Boolean =
    dueAt < clock.startOfNextLocalDay(now)

/**
 * 只实现 getDueWords(limit) 的测试替身：记录调用方传入的 limit，并按传入 limit 截断返回，
 * 用于验证 A09 `loadReviewDueWords` 正确使用 settings.dailyReviewLimit 作为批量上限。
 * （真实 Room/SQL 到期边界、时区与截断由 ReviewIntegrationTest 用 A04 真实实现验证。）
 */
private class LimitCapturingRepository(
    private val clock: AppClock,
    private val due: List<DueWord>,
) : StudyRepository {
    val requestedLimits = mutableListOf<Int>()

    override suspend fun getDueWords(limit: Int): List<DueWord> {
        requestedLimits += limit
        if (limit <= 0) return emptyList()
        val boundary = clock.startOfNextLocalDay(clock.now())
        return due.filter { !it.state.isMastered && it.state.dueAt < boundary }
            .sortedWith(compareBy({ it.state.dueAt }, { it.word.id }))
            .take(limit)
    }

    override suspend fun getStudyState(wordId: Long): StudyState? = null
    override fun observeStudyState(wordId: Long): Flow<StudyState?> = emptyFlow()
    override fun observeDueCount(): Flow<Int> = emptyFlow()
    override suspend fun getNextNewWords(bookId: Long, limit: Int): List<Word> = emptyList()
    override suspend fun countTodayLearnedNew(): Int = 0
    override suspend fun commitLearnSession(
        bookId: Long,
        outcomes: List<LearnOutcome>,
        durationMs: Long,
        cursorPosition: Int?,
    ): LearnCommitResult = error("unused")
    override suspend fun applyReview(wordId: Long, rating: Rating, durationMs: Long): ReviewApplyResult = error("unused")
    override suspend fun logReviewVerify(wordId: Long, correct: Boolean, durationMs: Long) = Unit
    override suspend fun markMastered(wordId: Long): StudyState = error("unused")
    override suspend fun resumeLearning(wordId: Long): StudyState? = null
    override fun observeHomeOverview(): Flow<HomeOverview> = emptyFlow()
    override fun observeTodayStat(): Flow<DailyStat?> = emptyFlow()
    override suspend fun getDailyStat(day: String): DailyStat? = null
    override suspend fun saveSessionSnapshot(snapshot: SessionSnapshot) = Unit
    override suspend fun loadSessionSnapshot(): SessionSnapshot? = null
    override suspend fun clearSessionSnapshot() = Unit
}

private fun makeDue(id: Long, spelling: String, dueAt: Long, status: CardStatus = CardStatus.REVIEW): DueWord =
    DueWord(
        word = Word(id = id, spelling = spelling, translation = "n. $spelling"),
        state = StudyState(
            wordId = id,
            status = status,
            stability = 2.0,
            difficulty = 5.0,
            dueAt = dueAt,
            lastReviewAt = dueAt - 86_400_000L,
            reps = 1,
            lapses = 0,
        ),
    )

/**
 * A09 到期边界 / 时区 / 每日复习上限的纯 JVM 测试（无 Android）：
 * - AppClock.startOfNextLocalDay 在 Asia/Shanghai、UTC、America/New_York（含夏令时切换日）的本地零点；
 * - 到期边界：dueAt < startOfNextLocalDay(now) → 前 1ms 到期，恰好等于次日零点不算到期；
 * - 跨天时钟推进后原“次日零点”变为今天到期；
 * - loadReviewDueWords 始终按 settings.dailyReviewLimit 传给 getDueWords 并截断批次。
 * 真实 Room + A04 StudyRepositoryImpl 的同口径断言见 ReviewIntegrationTest。
 */
class ReviewDueBoundaryTest {

    @Test
    fun startOfNextLocalDay_matchesExpectedInstants_acrossTimeZones_andBoundaryPredicate() {
        val cases = listOf(
            // 2026-12-20 为冬令时/标准时：上海 UTC+8、UTC、纽约 EST UTC-5。
            Triple(ZoneId.of("Asia/Shanghai"), "2026-12-20T16:00:00Z", "2026-12-21T00:00:00+08:00"),
            Triple(ZoneId.of("UTC"), "2026-12-21T00:00:00Z", "2026-12-21T00:00:00Z"),
            Triple(ZoneId.of("America/New_York"), "2026-12-21T05:00:00Z", "2026-12-21T00:00:00-05:00"),
        )
        for ((zone, expectedBoundaryIso, expectedLocalMidnightIso) in cases) {
            val now = localMillis(2026, 12, 20, 10, 0, 0, zone)
            val clock = ZoneClock(now, zone)
            val boundary = clock.startOfNextLocalDay(now)
            val expectedBoundary = Instant.parse(expectedBoundaryIso).toEpochMilli()
            assertEquals("boundary for $zone", expectedBoundary, boundary)
            assertEquals(
                "local midnight for $zone",
                Instant.parse(expectedLocalMidnightIso).toEpochMilli(),
                boundary,
            )
            assertEquals(boundary - 1, clock.endOfLocalDay(now))

            // dueAt < startOfNextLocalDay(now)：前 1ms 到期；恰好等于次日零点（今天本地 24:00）不算到期。
            assertTrue("boundary-1 must be due for $zone", isDueToday(boundary - 1, clock, now))
            assertFalse("exactly next midnight must NOT be due for $zone", isDueToday(boundary, clock, now))
            assertFalse("boundary+1 must NOT be due for $zone", isDueToday(boundary + 1, clock, now))
        }
    }

    @Test
    fun dstSpringForwardDay_newYork_dayLengthIs23Hours() {
        val zone = ZoneId.of("America/New_York")
        // 2026-03-08 02:00 夏令时开始（EST -05 → EDT -04），当日只有 23 小时。
        val now = localMillis(2026, 3, 8, 10, 0, 0, zone)
        val clock = ZoneClock(now, zone)
        val dayStart = clock.startOfLocalDay(now)
        val boundary = clock.startOfNextLocalDay(now)
        assertEquals(Instant.parse("2026-03-08T05:00:00Z").toEpochMilli(), dayStart)
        assertEquals(Instant.parse("2026-03-09T04:00:00Z").toEpochMilli(), boundary)
        assertEquals(23L * 3_600_000L, boundary - dayStart)
        assertTrue(isDueToday(boundary - 1, clock, now))
        assertFalse(isDueToday(boundary, clock, now))
    }

    @Test
    fun crossMidnightClockAdvance_movesDueWindowForward() {
        val zone = ZoneId.of("Asia/Shanghai")
        val clock = ZoneClock(localMillis(2026, 12, 20, 23, 59, 59, zone), zone)
        // 12-20 的次日零点 = 12-21 00:00 +08（= 12-20 16:00 UTC）。
        val dec21Midnight = Instant.parse("2026-12-20T16:00:00Z").toEpochMilli()
        assertEquals(dec21Midnight, clock.startOfNextLocalDay(clock.now()))
        // 12-21 00:00 到期的词在 12-20 23:59:59 还不算今天到期。
        assertFalse(isDueToday(dec21Midnight, clock, clock.now()))
        assertTrue(isDueToday(dec21Midnight - 1, clock, clock.now()))

        // 时钟跨过零点推进 1 秒 → 12-21 00:00:00：新的“今天”到 12-22 00:00 为止，原 dueAt 变为到期。
        clock.current += 1_000L
        val dec22Midnight = Instant.parse("2026-12-21T16:00:00Z").toEpochMilli()
        assertEquals(dec22Midnight, clock.startOfNextLocalDay(clock.now()))
        assertTrue(isDueToday(dec21Midnight, clock, clock.now()))
        assertFalse(isDueToday(dec22Midnight, clock, clock.now()))
    }

    @Test
    fun changingTimeZone_shiftsLocalMidnightBoundaryForSameInstant() {
        val instant = Instant.parse("2026-12-20T15:30:00Z").toEpochMilli() // 上海 23:30 / UTC 15:30 / 纽约 10:30
        val clock = ZoneClock(instant, ZoneId.of("Asia/Shanghai"))
        val shanghaiBoundary = clock.startOfNextLocalDay(instant)
        clock.setZone(ZoneId.of("UTC"))
        val utcBoundary = clock.startOfNextLocalDay(instant)
        clock.setZone(ZoneId.of("America/New_York"))
        val newYorkBoundary = clock.startOfNextLocalDay(instant)
        // 上海已接近午夜，次日零点最近；UTC 与纽约的次日零点更远。
        assertEquals(Instant.parse("2026-12-20T16:00:00Z").toEpochMilli(), shanghaiBoundary)
        assertEquals(Instant.parse("2026-12-21T00:00:00Z").toEpochMilli(), utcBoundary)
        assertEquals(Instant.parse("2026-12-21T05:00:00Z").toEpochMilli(), newYorkBoundary)
        assertTrue(shanghaiBoundary < utcBoundary)
        assertTrue(utcBoundary < newYorkBoundary)
    }

    @Test
    fun loadReviewDueWords_passesDailyReviewLimitAndTruncatesBatch() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val clock = ZoneClock(localMillis(2026, 12, 20, 10, 0, 0, zone), zone)
        val boundary = clock.startOfNextLocalDay(clock.now())
        val due = (1L..12L).map { id -> makeDue(id, "w$id", dueAt = boundary - 1000L + id) } +
            // 恰好次日零点不算到期；MASTERED 不计入。
            makeDue(90L, "notDue", dueAt = boundary) +
            makeDue(91L, "mastered", dueAt = boundary - 5000L, status = CardStatus.MASTERED)
        val repo = LimitCapturingRepository(clock, due)

        val batch10 = loadReviewDueWords(repo, AppSettings(dailyReviewLimit = 10))
        assertEquals(listOf(10), repo.requestedLimits)
        assertEquals(10, batch10.size)
        assertEquals((1L..10L).map { "w$it" }, batch10.map { it.word.spelling })

        val batch5 = loadReviewDueWords(repo, AppSettings(dailyReviewLimit = 5))
        assertEquals(listOf(10, 5), repo.requestedLimits)
        assertEquals(5, batch5.size)

        val batch200 = loadReviewDueWords(repo, AppSettings.DEFAULTS) // 默认 200
        assertEquals(listOf(10, 5, 200), repo.requestedLimits)
        assertEquals(12, batch200.size) // 12 个到期词全部返回（上限 200 不截断）
        assertTrue(batch200.none { it.word.id >= 90L })

        // 零/负 limit 不返回任何词（由 A04 getDueWords 契约保证）。
        val zero = loadReviewDueWords(repo, AppSettings(dailyReviewLimit = 0))
        assertEquals(0, zero.size)
    }
}
