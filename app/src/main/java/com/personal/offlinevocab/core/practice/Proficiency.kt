package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.StudyState

/**
 * 熟练度圆点（v2.2 §5.5，纯展示）：由 FSRS 稳定性换算 L0–L7 八颗圆点。
 * MASTERED → 7；否则 stability < 1 → 0，< 3 → 1，< 7 → 2，< 14 → 3，< 30 → 4，< 60 → 5，< 120 → 6，其余 7。
 */
object Proficiency {
    const val MAX_LEVEL = 7

    fun dotLevel(status: CardStatus, stability: Double): Int {
        if (status == CardStatus.MASTERED) return MAX_LEVEL
        return when {
            stability < 1.0 -> 0
            stability < 3.0 -> 1
            stability < 7.0 -> 2
            stability < 14.0 -> 3
            stability < 30.0 -> 4
            stability < 60.0 -> 5
            stability < 120.0 -> 6
            else -> 7
        }
    }

    /** 无学习记录的词显示 0 颗。 */
    fun dotLevel(state: StudyState?): Int =
        if (state == null) 0 else dotLevel(state.status, state.stability)
}
