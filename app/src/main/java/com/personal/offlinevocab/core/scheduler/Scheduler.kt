package com.personal.offlinevocab.core.scheduler

import com.personal.offlinevocab.core.model.CardState
import com.personal.offlinevocab.core.model.Rating
import com.personal.offlinevocab.core.model.SchedulingResult

/**
 * 间隔重复排期接口（A05 实现 FSRS，SM-2 仅作降级；不接触数据库）。
 * 纯 Kotlin，可写 JVM 单测。v1 只负责跨天排期：课后新状态 dueAt 最早为次日本地零点，
 * 同一天内的回流由 A08 SessionEngine 负责。
 */
interface Scheduler {
    /** 新词（无历史学习状态）以给定评级首次建立记忆状态。 */
    fun first(wordId: Long, rating: Rating, now: Long): SchedulingResult

    /** 已学词按评级更新记忆状态。 */
    fun review(state: CardState, rating: Rating, now: Long): SchedulingResult
}
