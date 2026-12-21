package com.personal.offlinevocab.core.model

import java.time.Instant
import java.time.ZoneId

/**
 * 可注入时钟（时间与随机数必须注入；核心算法与仓库层一律通过它取当前时间）。
 * 派生方法提供基于 zoneId 的默认实现；测试可注入固定 now() 的 Fake。
 * “今天本地 24:00” = startOfNextLocalDay(now)；“due_at <= 今天本地 24:00” 等价于 dueAt < startOfNextLocalDay(now)。
 */
interface AppClock {
    /** 当前时间，epoch 毫秒。 */
    fun now(): Long

    /** 本地时区。 */
    fun zoneId(): ZoneId

    /** 给定时刻所在本地日期的 00:00:00.000（epoch 毫秒）。 */
    fun startOfLocalDay(epochMs: Long): Long {
        val zone = zoneId()
        return Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** 下一个本地日期的 00:00:00.000（epoch 毫秒），即“今天本地 24:00”。 */
    fun startOfNextLocalDay(epochMs: Long): Long {
        val zone = zoneId()
        return Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** 今天本地 24:00 前的最后一毫秒（startOfNextLocalDay - 1）。 */
    fun endOfLocalDay(epochMs: Long): Long = startOfNextLocalDay(epochMs) - 1

    /** 本地日期字符串 yyyy-MM-dd，用于 daily_stat.day。 */
    fun localDayString(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(zoneId()).toLocalDate().toString()
}
