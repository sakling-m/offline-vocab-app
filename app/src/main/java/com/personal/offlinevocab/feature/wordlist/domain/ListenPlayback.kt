package com.personal.offlinevocab.feature.wordlist.domain

import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.RandomSource
import kotlinx.coroutines.delay

/** 听音播放阶段（A13 听音模式状态机）。 */
enum class ListenPhase {
    /** 已停止（用户点停止，或数据就绪且 TTS 可用但尚未开始）。 */
    IDLE,

    /** 播放中：已朗读当前词，正在等待间隔后自动推进下一词。 */
    PLAYING,

    /** 已暂停：不朗读、不自动推进。 */
    PAUSED,

    /** 顺序播放已到末尾（循环/随机不会进入）。 */
    FINISHED,

    /** TTS 未就绪（INITIALIZING/UNAVAILABLE）：已降级，不朗读、不等待、不自动推进。 */
    TTS_UNAVAILABLE,
}

/** 听音播放顺序（M8 / 原版 PlayOrder）：顺序播放一轮、顺序循环、随机循环。 */
enum class PlayOrder(val label: String) {
    /** 顺序播放：按词表顺序逐词朗读，播放到最后一个词后结束。 */
    SEQUENTIAL("顺序播放"),

    /** 循环播放：按词表顺序逐词朗读，末尾回到第一个词继续。 */
    LOOP("循环播放"),

    /** 随机播放：每轮用注入随机源洗牌，一轮结束自动进入下一轮（重新洗牌），避免跨轮紧邻重复。 */
    RANDOM("随机播放"),
}

/** 听音推进结果。 */
sealed interface ListenAdvance {
    /** 前进/后退到指定词下标（0-based，对应词表顺序）。 */
    data class Moved(val wordIndex: Int) : ListenAdvance

    /** 顺序播放已到达末尾（循环/随机不会返回本结果）。 */
    data object Finished : ListenAdvance
}

/**
 * 听音播放队列（纯 Kotlin，使用注入 [RandomSource]，可固定种子测试）：
 * - 持有一个播放序列 `playlist`（词下标的排列）与游标 `cursor`；
 * - [SEQUENTIAL] / [LOOP] 按自然顺序 0..size-1；
 * - [RANDOM] 每轮用 Fisher–Yates 洗牌，末尾自动进入下一轮（`round + 1`）并重新洗牌；
 * - [setOrder] 切换顺序时保留当前词作为当前项（随机模式下把当前词放在新一轮首位，避免切换即重复）；
 * - [restart] 回到当前序列第一个词（不改随机轮次）。
 */
class ListenSequencer(
    val size: Int,
    order: PlayOrder = PlayOrder.SEQUENTIAL,
    private val random: RandomSource,
) {
    var order: PlayOrder = order
        private set
    var playlist: List<Int> = emptyList()
        private set
    var cursor: Int = 0
        private set
    var round: Int = 1
        private set

    init {
        require(size >= 0) { "size must be >= 0" }
        playlist = when (order) {
            PlayOrder.RANDOM -> if (size > 0) shuffleRange((0 until size).toList(), random) else emptyList()
            PlayOrder.SEQUENTIAL, PlayOrder.LOOP -> List(size) { it }
        }
    }

    val currentWordIndex: Int?
        get() = playlist.getOrNull(cursor)

    /** 切换播放顺序并保留当前词；随机模式从当前词开始新一轮随机序列。 */
    fun setOrder(newOrder: PlayOrder) {
        if (newOrder == order) return
        val current = currentWordIndex
        order = newOrder
        when (newOrder) {
            PlayOrder.SEQUENTIAL, PlayOrder.LOOP -> {
                playlist = List(size) { it }
                cursor = (current ?: 0).coerceIn(0, (size - 1).coerceAtLeast(0))
            }
            PlayOrder.RANDOM -> {
                playlist = if (size == 0) {
                    emptyList()
                } else {
                    val others = (0 until size).filter { it != current }
                    val shuffledOthers = shuffleRange(others, random)
                    if (current != null) listOf(current) + shuffledOthers else shuffleRange((0 until size).toList(), random)
                }
                cursor = 0
                round = 1
            }
        }
    }

    /** 下一个词；顺序播放到达末尾返回 [ListenAdvance.Finished]（游标保持在最后一个词）。 */
    fun next(): ListenAdvance {
        if (size == 0 || playlist.isEmpty()) return ListenAdvance.Finished
        if (cursor < size - 1) {
            cursor += 1
            return ListenAdvance.Moved(playlist[cursor])
        }
        return when (order) {
            PlayOrder.SEQUENTIAL -> ListenAdvance.Finished
            PlayOrder.LOOP -> {
                cursor = 0
                ListenAdvance.Moved(playlist[0])
            }
            PlayOrder.RANDOM -> {
                val previous = playlist[cursor]
                val reshuffled = shuffleRange((0 until size).toList(), random).toMutableList()
                if (size > 1 && reshuffled[0] == previous) {
                    val tmp = reshuffled[0]
                    reshuffled[0] = reshuffled[1]
                    reshuffled[1] = tmp
                }
                playlist = reshuffled
                cursor = 0
                round += 1
                ListenAdvance.Moved(playlist[0])
            }
        }
    }

    /** 上一个词；顺序模式在第一词时停留原词，循环/随机模式从第一词回绕到末尾。 */
    fun previous(): ListenAdvance {
        if (size == 0 || playlist.isEmpty()) return ListenAdvance.Finished
        return when {
            cursor > 0 -> {
                cursor -= 1
                ListenAdvance.Moved(playlist[cursor])
            }
            order == PlayOrder.SEQUENTIAL -> ListenAdvance.Moved(playlist[0])
            else -> {
                cursor = size - 1
                ListenAdvance.Moved(playlist[cursor])
            }
        }
    }

    /** 回到当前播放序列的第一个词（停止后重新开始使用）。 */
    fun restart() {
        if (size == 0) return
        cursor = 0
    }

    private fun shuffleRange(source: List<Int>, rng: RandomSource): List<Int> {
        if (source.size <= 1) return source.toList()
        val arr = source.toMutableList()
        for (i in arr.size - 1 downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = arr[i]
            arr[i] = arr[j]
            arr[j] = tmp
        }
        return arr
    }
}

/** 听音间隔可注入延时（生产 = kotlinx.coroutines.delay；测试可注入可控实现，避免真实等待）。 */
fun interface ListenDelay {
    suspend fun delayMillis(millis: Long)

    companion object {
        /** 生产默认：协程延时。 */
        val Default: ListenDelay = ListenDelay { millis -> delay(millis) }
    }
}

/** 合法听音间隔（秒）：2 / 4 / 6；非法值回退默认 2。 */
fun normalizeListenIntervalSeconds(seconds: Int): Int =
    if (seconds in AppSettings.LISTEN_INTERVALS) seconds else AppSettings.DEFAULTS.listenIntervalSeconds

/** 听音间隔毫秒。 */
fun listenIntervalMillis(seconds: Int): Long = normalizeListenIntervalSeconds(seconds) * 1000L

/** TTS 非 READY 时的降级提示；READY 返回 null。 */
fun listenDegradedMessage(status: TtsStatus): String? = when (status) {
    TtsStatus.READY -> null
    TtsStatus.INITIALIZING -> "正在初始化语音引擎，初始化完成后将自动开始朗读…"
    TtsStatus.UNAVAILABLE ->
        "当前设备 TTS 不可用（未找到可用的离线英文语音），听音模式已停用自动朗读；浏览、筛选与拼写练习仍可使用。"
}
