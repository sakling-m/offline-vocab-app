package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.CardStatus
import com.personal.offlinevocab.core.model.StudyState
import org.junit.Assert.assertEquals
import org.junit.Test

class ProficiencyTest {

    @Test
    fun dotLevel_stabilityBoundariesMatchSpec() {
        val s = CardStatus.REVIEW
        assertEquals(0, Proficiency.dotLevel(s, 0.0))
        assertEquals(0, Proficiency.dotLevel(s, 0.999))
        assertEquals(1, Proficiency.dotLevel(s, 1.0))
        assertEquals(1, Proficiency.dotLevel(s, 2.999))
        assertEquals(2, Proficiency.dotLevel(s, 3.0))
        assertEquals(2, Proficiency.dotLevel(s, 6.999))
        assertEquals(3, Proficiency.dotLevel(s, 7.0))
        assertEquals(3, Proficiency.dotLevel(s, 13.999))
        assertEquals(4, Proficiency.dotLevel(s, 14.0))
        assertEquals(4, Proficiency.dotLevel(s, 29.999))
        assertEquals(5, Proficiency.dotLevel(s, 30.0))
        assertEquals(5, Proficiency.dotLevel(s, 59.999))
        assertEquals(6, Proficiency.dotLevel(s, 60.0))
        assertEquals(6, Proficiency.dotLevel(s, 119.999))
        assertEquals(7, Proficiency.dotLevel(s, 120.0))
        assertEquals(7, Proficiency.dotLevel(s, 10000.0))
    }

    @Test
    fun dotLevel_masteredAlwaysSevenRegardlessOfStabilityOrStatus() {
        assertEquals(7, Proficiency.dotLevel(CardStatus.MASTERED, 0.0))
        assertEquals(7, Proficiency.dotLevel(CardStatus.MASTERED, 0.5))
        assertEquals(7, Proficiency.dotLevel(CardStatus.MASTERED, 200.0))
        assertEquals(0, Proficiency.dotLevel(CardStatus.LEARNING, 0.5))
        assertEquals(1, Proficiency.dotLevel(CardStatus.LEARNING, 1.0))
        assertEquals(2, Proficiency.dotLevel(CardStatus.RELEARNING, 3.0))
    }

    @Test
    fun dotLevel_nullStateIsZero() {
        assertEquals(0, Proficiency.dotLevel(null))
        val state = StudyState(
            wordId = 1,
            status = CardStatus.REVIEW,
            stability = 14.0,
            difficulty = 5.0,
            dueAt = 0,
            lastReviewAt = 0,
            reps = 1,
            lapses = 0,
        )
        assertEquals(4, Proficiency.dotLevel(state))
        assertEquals(4, Proficiency.dotLevel(state.copy(stability = 14.0, status = CardStatus.REVIEW)))
        assertEquals(7, Proficiency.dotLevel(state.copy(status = CardStatus.MASTERED)))
    }
}
