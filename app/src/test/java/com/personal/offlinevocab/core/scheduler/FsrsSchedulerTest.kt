package com.personal.offlinevocab.core.scheduler

import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.Rating
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import kotlin.math.abs

class FsrsSchedulerTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val scheduler = FsrsScheduler(zone)

    private val golden: JSONObject by lazy {
        val stream = javaClass.classLoader!!.getResourceAsStream("fsrs_golden.json")
            ?: error("fsrs_golden.json not found on test classpath")
        JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    @Test
    fun goldenHeader_pyFsrsVersionAndParametersMatchPinnedConstants() {
        // 官方库版本与 Kotlin 记录的 FSRS_VERSION 对不上时必须失败
        assertEquals(FsrsParams.FSRS_VERSION, golden.getString("py_fsrs_version"))
        assertEquals(FsrsParams.FSRS_ALGORITHM, golden.getString("fsrs_algorithm"))
        val params = golden.getJSONArray("parameters")
        assertEquals(21, params.length())
        assertEquals(21, FsrsParams.PARAMETERS.size)
        for (i in 0 until 21) {
            assertEquals("parameter[$i]", params.getDouble(i), FsrsParams.PARAMETERS[i], 0.0)
        }
        val cfg = golden.getJSONObject("scheduler_config")
        assertEquals(FsrsParams.DESIRED_RETENTION, cfg.getDouble("desired_retention"), 0.0)
        assertEquals(FsrsParams.MAXIMUM_INTERVAL_DAYS, cfg.getInt("maximum_interval"))
        assertEquals(FsrsParams.ENABLE_FUZZING, cfg.getBoolean("enable_fuzzing"))
        assertEquals(0, cfg.getJSONArray("learning_steps").length())
        assertEquals(0, cfg.getJSONArray("relearning_steps").length())
    }

    @Test
    fun goldenCases_all200MatchOfficialPyFsrsWithin1e6() {
        val cases = golden.getJSONArray("cases")
        assertEquals(200, cases.length())
        var firstCount = 0
        var reviewCount = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val wordId = c.getLong("word_id")
            val rating = Rating.fromValue(c.getInt("rating"))!!
            val now = c.getLong("now_ms")
            val expected = c.getJSONObject("expected")

            val result = when (c.getString("kind")) {
                "first" -> {
                    firstCount++
                    scheduler.first(wordId, rating, now)
                }
                "review" -> {
                    reviewCount++
                    val inp = c.getJSONObject("input")
                    val state = CardState(
                        wordId = wordId,
                        status = CardStatus.valueOf(inp.getString("status")),
                        stability = inp.getDouble("stability"),
                        difficulty = inp.getDouble("difficulty"),
                        dueAt = inp.getLong("last_review_at"),
                        lastReviewAt = inp.getLong("last_review_at"),
                        reps = inp.getInt("reps"),
                        lapses = inp.getInt("lapses"),
                    )
                    scheduler.review(state, rating, now)
                }
                else -> error("unknown kind at case $i")
            }

            val tag = "case#$i(${c.getString("kind")},r=${rating.value})"
            assertEquals("$tag stability", expected.getDouble("stability"), result.card.stability, 1e-6)
            assertEquals("$tag difficulty", expected.getDouble("difficulty"), result.card.difficulty, 1e-6)
            assertEquals("$tag scheduledDays", expected.getDouble("scheduled_days"), result.scheduledDays, 1e-6)
            assertEquals("$tag dueAt", expected.getLong("due_at_ms"), result.card.dueAt)
            assertEquals("$tag status", expected.getString("status"), result.card.status.dbValue)
            assertEquals("$tag reps", expected.getInt("reps"), result.card.reps)
            assertEquals("$tag lapses", expected.getInt("lapses"), result.card.lapses)
            assertEquals(wordId, result.card.wordId)
            assertEquals(now, result.card.lastReviewAt)
            if (c.getString("kind") == "review") {
                assertEquals("$tag elapsedDays", expected.getDouble("elapsed_days"), result.elapsedDays, 1e-9)
            } else {
                assertEquals(0.0, result.elapsedDays, 0.0)
            }
            // dueAt 始终是本地零点且严格晚于 now 所在本地日
            val dueLocal = java.time.Instant.ofEpochMilli(result.card.dueAt).atZone(zone)
            assertEquals(0, dueLocal.hour)
            assertEquals(0, dueLocal.minute)
            assertTrue(result.card.dueAt > scheduler.startOfLocalDayPlusDays(now, 0))
        }
        assertEquals(100, firstCount)
        assertEquals(100, reviewCount)
    }

    @Test
    fun ratingMonotonicity_dueAtFollowsAgainHardGoodEasy() {
        val now = 1_797_732_000_000L // 2026-12-20 10:00 +08:00
        // 已学词：S=10, D=5, 10 天前复习
        val base = CardState(
            wordId = 1,
            status = CardStatus.REVIEW,
            stability = 10.0,
            difficulty = 5.0,
            dueAt = now - 86_400_000L,
            lastReviewAt = now - 10 * 86_400_000L,
            reps = 3,
            lapses = 0,
        )
        val again = scheduler.review(base, Rating.AGAIN, now)
        val hard = scheduler.review(base, Rating.HARD, now)
        val good = scheduler.review(base, Rating.GOOD, now)
        val easy = scheduler.review(base, Rating.EASY, now)
        assertTrue("AGAIN < HARD", again.card.dueAt < hard.card.dueAt)
        assertTrue("HARD < GOOD", hard.card.dueAt < good.card.dueAt)
        assertTrue("GOOD < EASY", good.card.dueAt < easy.card.dueAt)
        assertTrue(again.scheduledDays <= hard.scheduledDays && hard.scheduledDays <= good.scheduledDays && good.scheduledDays <= easy.scheduledDays)

        // 新词：EASY > GOOD > HARD >= AGAIN
        val fAgain = scheduler.first(2, Rating.AGAIN, now)
        val fHard = scheduler.first(2, Rating.HARD, now)
        val fGood = scheduler.first(2, Rating.GOOD, now)
        val fEasy = scheduler.first(2, Rating.EASY, now)
        assertTrue(fEasy.card.dueAt > fGood.card.dueAt)
        assertTrue(fGood.card.dueAt > fHard.card.dueAt)
        assertTrue(fHard.card.dueAt >= fAgain.card.dueAt)
        assertEquals(CardStatus.RELEARNING, fAgain.card.status)
        assertEquals(CardStatus.LEARNING, fGood.card.status)
        assertEquals(CardStatus.REVIEW, good.card.status)
        assertEquals(CardStatus.RELEARNING, again.card.status)
    }

    @Test
    fun review_elapsedDaysIsRealFractionalTimeAndRetrievabilityDecays() {
        val zone = ZoneId.of("Asia/Shanghai")
        val s = FsrsScheduler(zone)
        val now = 1_797_732_000_000L
        val state = CardState(
            wordId = 7,
            status = CardStatus.REVIEW,
            stability = 10.0,
            difficulty = 5.0,
            dueAt = now - 86_400_000L,
            lastReviewAt = now - 36 * 3_600_000L, // 1.5 天
            reps = 2,
            lapses = 0,
        )
        val res = s.review(state, Rating.GOOD, now)
        assertEquals(1.5, res.elapsedDays, 0.0)
        // 1.5 天按整数天向下取整为 1 天（与官方 timedelta.days 一致）
        val r = s.retrievability(10.0, 1.0)
        assertTrue(r > 0.0 && r < 1.0)
        assertTrue(s.retrievability(10.0, 5.0) < r)
        assertTrue(s.retrievability(10.0, 0.0) == 1.0)
        assertEquals(s.startOfLocalDayPlusDays(now, res.scheduledDays.toInt()), res.card.dueAt)
    }
}
