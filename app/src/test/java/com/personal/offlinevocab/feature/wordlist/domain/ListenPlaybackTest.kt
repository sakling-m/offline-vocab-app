package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.practice.SeededRandomSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A13 纯 JVM：听音播放队列（顺序/循环/随机）、固定随机种子、间隔归一化与降级文案。 */
class ListenPlaybackTest {

    @Test
    fun sequential_advancesInOrder_thenFinishesAtEnd() {
        val seq = ListenSequencer(size = 4, order = PlayOrder.SEQUENTIAL, random = SeededRandomSource(1))
        assertEquals(0, seq.currentWordIndex)
        assertEquals(ListenAdvance.Moved(1), seq.next())
        assertEquals(ListenAdvance.Moved(2), seq.next())
        assertEquals(ListenAdvance.Moved(3), seq.next())
        assertEquals(ListenAdvance.Finished, seq.next())
        // 到达末尾后游标保持最后一个词。
        assertEquals(3, seq.currentWordIndex)
        // 第一词处上一词停留原词。
        seq.restart()
        assertEquals(0, seq.currentWordIndex)
        assertEquals(ListenAdvance.Moved(0), seq.previous())
        // 停止重置回当前序列第一个词。
        seq.next()
        assertEquals(1, seq.currentWordIndex)
        seq.restart()
        assertEquals(0, seq.currentWordIndex)
    }

    @Test
    fun loop_wrapsForwardAndBackward() {
        val seq = ListenSequencer(size = 3, order = PlayOrder.LOOP, random = SeededRandomSource(1))
        assertEquals(ListenAdvance.Moved(1), seq.next())
        assertEquals(ListenAdvance.Moved(2), seq.next())
        assertEquals(ListenAdvance.Moved(0), seq.next())
        assertEquals(1, seq.round)
        assertEquals(ListenAdvance.Moved(2), seq.previous())
        assertEquals(ListenAdvance.Moved(1), seq.previous())
        assertEquals(ListenAdvance.Moved(0), seq.previous())
    }

    @Test
    fun random_deterministicWithFixedSeed_isPermutationAndAvoidsImmediateRepeatAcrossRounds() {
        val randomA = SeededRandomSource(2026L)
        val randomB = SeededRandomSource(2026L)
        val seqA = ListenSequencer(size = 6, order = PlayOrder.RANDOM, random = randomA)
        val seqB = ListenSequencer(size = 6, order = PlayOrder.RANDOM, random = randomB)
        assertEquals(seqA.playlist, seqB.playlist)
        assertEquals((0 until 6).toList(), seqA.playlist.sorted())

        val played = mutableListOf<Int>()
        played += seqA.currentWordIndex!!
        repeat(11) {
            val adv = seqA.next()
            assertTrue(adv is ListenAdvance.Moved)
            played += (adv as ListenAdvance.Moved).wordIndex
        }
        // 每连续 6 个词是一轮完整排列（每词恰好一次）。
        for (roundStart in listOf(0, 6)) {
            assertEquals((0 until 6).toList(), played.subList(roundStart, roundStart + 6).sorted())
        }
        // 跨轮首尾不立即重复。
        assertNotEquals(played[5], played[6])
        assertNotEquals(played[11], played[0])
        // 第 2 轮结束进入第 3 轮。
        assertEquals(2, seqA.round)
        val lastOfRound2 = played.last()
        val firstOfRound3 = (seqA.next() as ListenAdvance.Moved).wordIndex
        assertEquals(3, seqA.round)
        assertNotEquals(lastOfRound2, firstOfRound3)
        assertEquals(6, seqA.playlist.sorted().distinct().size)
    }

    @Test
    fun random_differentSeedsProduceDifferentPermutations() {
        val a = ListenSequencer(size = 8, order = PlayOrder.RANDOM, random = SeededRandomSource(1L))
        val b = ListenSequencer(size = 8, order = PlayOrder.RANDOM, random = SeededRandomSource(99L))
        assertNotEquals(a.playlist, b.playlist)
    }

    @Test
    fun random_previousWrapsWithinCurrentPlaylist() {
        val seq = ListenSequencer(size = 4, order = PlayOrder.RANDOM, random = SeededRandomSource(7L))
        val first = seq.currentWordIndex!!
        assertEquals(ListenAdvance.Moved(seq.playlist[3]), seq.previous())
        assertEquals(seq.playlist[3], seq.currentWordIndex)
        assertEquals(ListenAdvance.Moved(seq.playlist[2]), seq.previous())
        seq.restart()
        assertEquals(first, seq.currentWordIndex)
    }

    @Test
    fun setOrder_keepsCurrentWord_andRandomStartsNewRoundWithCurrentFirst() {
        val seq = ListenSequencer(size = 5, order = PlayOrder.SEQUENTIAL, random = SeededRandomSource(42L))
        seq.next()
        seq.next()
        assertEquals(2, seq.currentWordIndex)

        seq.setOrder(PlayOrder.LOOP)
        assertEquals(PlayOrder.LOOP, seq.order)
        assertEquals(2, seq.currentWordIndex)
        assertEquals(listOf(0, 1, 2, 3, 4), seq.playlist)

        seq.setOrder(PlayOrder.RANDOM)
        assertEquals(PlayOrder.RANDOM, seq.order)
        assertEquals(2, seq.currentWordIndex)
        assertEquals(2, seq.playlist.first())
        assertEquals((0 until 5).toList(), seq.playlist.sorted())
        assertEquals(1, seq.round)

        // 切回顺序：保留当前词（随机序列第一个 = 2）作为游标。
        seq.setOrder(PlayOrder.SEQUENTIAL)
        assertEquals(2, seq.currentWordIndex)
        assertEquals(0, seq.playlist.first())
        // 重复设置同一顺序不改变状态。
        val snapshot = seq.playlist to seq.cursor
        seq.setOrder(PlayOrder.SEQUENTIAL)
        assertEquals(snapshot, seq.playlist to seq.cursor)
    }

    @Test
    fun emptySequencer_isSafe() {
        val seq = ListenSequencer(size = 0, order = PlayOrder.RANDOM, random = SeededRandomSource(1))
        assertNull(seq.currentWordIndex)
        assertEquals(ListenAdvance.Finished, seq.next())
        assertEquals(ListenAdvance.Finished, seq.previous())
        seq.restart()
        seq.setOrder(PlayOrder.LOOP)
        assertNull(seq.currentWordIndex)
    }

    @Test
    fun singleWord_randomNextRepeatsAndIncrementsRound() {
        val seq = ListenSequencer(size = 1, order = PlayOrder.RANDOM, random = SeededRandomSource(3))
        assertEquals(0, seq.currentWordIndex)
        assertEquals(ListenAdvance.Moved(0), seq.next())
        assertEquals(2, seq.round)
    }

    @Test
    fun intervalNormalization_andMillis() {
        assertEquals(2, normalizeListenIntervalSeconds(2))
        assertEquals(4, normalizeListenIntervalSeconds(4))
        assertEquals(6, normalizeListenIntervalSeconds(6))
        assertEquals(2, normalizeListenIntervalSeconds(0))
        assertEquals(2, normalizeListenIntervalSeconds(3))
        assertEquals(2, normalizeListenIntervalSeconds(99))
        assertEquals(4_000L, listenIntervalMillis(4))
        assertEquals(6_000L, listenIntervalMillis(6))
        assertEquals(2_000L, listenIntervalMillis(-1))
    }

    @Test
    fun degradedMessages_readyIsNull_unavailableMentionsTts() {
        assertNull(listenDegradedMessage(TtsStatus.READY))
        assertTrue(listenDegradedMessage(TtsStatus.INITIALIZING)!!.contains("初始化"))
        val unavailable = listenDegradedMessage(TtsStatus.UNAVAILABLE)!!
        assertTrue(unavailable.contains("TTS 不可用"))
        assertTrue(unavailable.contains("离线英文语音"))
    }

    @Test
    fun playOrderLabels() {
        assertEquals(
            listOf("顺序播放", "循环播放", "随机播放"),
            PlayOrder.entries.map { it.label },
        )
    }
}
