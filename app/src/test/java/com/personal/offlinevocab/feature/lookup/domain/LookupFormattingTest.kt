package com.personal.offlinevocab.feature.lookup.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** A11b 纯 JVM 单测：词性格式化与查词历史/收藏时间文案（固定时刻 + 可切换时区）。 */
class LookupFormattingTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun formatPartOfSpeech_formatsEcdictPosTokens() {
        assertEquals("v.", formatPartOfSpeech("v:100"))
        assertEquals("a.", formatPartOfSpeech("a:80"))
        assertEquals("n. / v.", formatPartOfSpeech("n:50/v:50"))
        assertEquals("v. / n.", formatPartOfSpeech("V:100 / N:50"))
        assertEquals("v.", formatPartOfSpeech("v:100/v:50"))
        assertEquals("n.", formatPartOfSpeech("n."))
        assertEquals("adj. / adv.", formatPartOfSpeech("adj:30,adv:20"))
        assertNull(formatPartOfSpeech(null))
        assertNull(formatPartOfSpeech(""))
        assertNull(formatPartOfSpeech("   "))
        assertNull(formatPartOfSpeech(":"))
        assertNull(formatPartOfSpeech("///"))
    }

    @Test
    fun formatLookupTimeLabel_todayYesterdaySameYearAndCrossYear() {
        // LOOKUP_T0 = 2026-12-20 10:00:00 +08:00
        assertEquals("今天 10:00", formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0, shanghai))
        assertEquals("昨天 10:00", formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0 + LOOKUP_DAY_MS, shanghai))
        assertEquals("12-15 10:00", formatLookupTimeLabel(LOOKUP_T0 - 5 * LOOKUP_DAY_MS, LOOKUP_T0, shanghai))

        val crossYear = ZonedDateTime.of(2025, 12, 31, 10, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        assertEquals("2025-12-31 10:00", formatLookupTimeLabel(crossYear, LOOKUP_T0, shanghai))
    }

    @Test
    fun formatLookupTimeLabel_changesWithInjectedZone_butEpochIsUnchanged() {
        // 同一 epoch：上海 12-20 10:00；UTC 12-20 02:00；纽约 12-19 21:00（EST）。
        assertEquals("今天 02:00", formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0, utc))
        assertEquals("今天 21:00", formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0, newYork))
        assertEquals(
            "昨天 21:00",
            formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0 + LOOKUP_DAY_MS, newYork),
        )
        // 跨时区时“今天/昨天”按各自本地日历日判断：上海次日 00:30 已过纽约的当日。
        val shanghaiNextDayEarly = ZonedDateTime.of(2026, 12, 21, 0, 30, 0, 0, shanghai).toInstant().toEpochMilli()
        assertEquals("昨天 10:00", formatLookupTimeLabel(LOOKUP_T0, shanghaiNextDayEarly, shanghai))
        // 同一时刻在纽约仍是 12-20 11:30（EST），lookedAt 12-19 21:00 → 昨天 21:00。
        assertEquals("昨天 21:00", formatLookupTimeLabel(LOOKUP_T0, shanghaiNextDayEarly, newYork))
        assertEquals("今天 21:00", formatLookupTimeLabel(LOOKUP_T0, LOOKUP_T0, newYork))
    }
}
