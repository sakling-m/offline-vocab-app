package com.personal.offlinevocab.feature.wordlist.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.offlinevocab.core.audio.SpeechPlayer
import com.personal.offlinevocab.core.audio.TtsStatus
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.AppSettings
import com.personal.offlinevocab.core.model.RandomSource
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordListMode
import com.personal.offlinevocab.core.model.WordListScope
import com.personal.offlinevocab.core.practice.SeededRandomSource
import com.personal.offlinevocab.core.repository.SettingsRepository
import com.personal.offlinevocab.core.repository.WordRepository
import com.personal.offlinevocab.core.repository.impl.SystemAppClock
import com.personal.offlinevocab.feature.wordlist.domain.ListenAdvance
import com.personal.offlinevocab.feature.wordlist.domain.ListenDelay
import com.personal.offlinevocab.feature.wordlist.domain.ListenPhase
import com.personal.offlinevocab.feature.wordlist.domain.ListenSequencer
import com.personal.offlinevocab.feature.wordlist.domain.PlayOrder
import com.personal.offlinevocab.feature.wordlist.domain.WordListGateway
import com.personal.offlinevocab.feature.wordlist.domain.WordListQueryFactory
import com.personal.offlinevocab.feature.wordlist.domain.listenDegradedMessage
import com.personal.offlinevocab.feature.wordlist.domain.listenIntervalMillis
import com.personal.offlinevocab.feature.wordlist.domain.normalizeListenIntervalSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A13 听音模式 ViewModel（F8 / ListWordListen + PlayOrder；M8 验收 25）。
 *
 * - 数据：经 [WordListGateway] 使用 `WordListQueryFactory.selectionFor(LISTEN, scope)` 的统一查询；
 * - 自动逐词朗读：数据加载完成且 `speechPlayer.status == READY` 时自动开始；朗读当前词后等待
 *   `listenIntervalSeconds`（2/4/6 秒，来自设置并可在页内切换持久化），再推进到下一词；
 *   可用性只看 `status`，不以 `speak()` 返回值判断；语速读 `settings.speechRate` 并 `setRate`；
 * - 播放顺序：[PlayOrder] 顺序播放一轮/循环/随机循环（随机使用注入 [RandomSource]，固定种子可复现）；
 * - 控制：播放/暂停/继续、上一词、下一词、停止、重读当前词；
 * - 降级：TTS 非 READY（INITIALIZING/UNAVAILABLE）时不朗读、不启动等待循环、不卡死，展示明确提示；
 *   TTS 变为 READY 后从当前词自动开始；变为不可用时取消等待并 `stop()`；
 * - 生命周期：`onLeave()`（返回/离开组合）与 `onCleared()` 均取消等待协程并 `stop()`；前台切后台由
 *   页面生命周期回调 [onPauseFromBackground] 暂停。共享单例 SpeechPlayer 只 stop、绝不 release；
 * - 仓库访问在注入 [ioDispatcher] 执行；等待使用可注入 [ListenDelay]（生产 = 协程 delay）。
 */
class ListenViewModel(
    private val scope: WordListScope,
    wordRepository: WordRepository,
    private val settingsRepository: SettingsRepository,
    private val speechPlayer: SpeechPlayer,
    clock: AppClock = SystemAppClock(),
    private val randomSource: RandomSource = SeededRandomSource(clock.now()),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val listenDelay: ListenDelay = ListenDelay.Default,
) : ViewModel() {

    private val gateway = WordListGateway(wordRepository, ioDispatcher)
    private val selection = WordListQueryFactory.selectionFor(WordListMode.LISTEN, scope)

    private val initialStatus = speechPlayer.status.value
    private val _ui = MutableStateFlow(
        ListenUiState(
            scope = scope,
            playOrder = PlayOrder.SEQUENTIAL,
            intervalSeconds = AppSettings.DEFAULTS.listenIntervalSeconds,
            keepScreenOn = AppSettings.DEFAULTS.listenKeepScreenOn,
            ttsReady = initialStatus == TtsStatus.READY,
            ttsStatus = initialStatus,
            degradedMessage = listenDegradedMessage(initialStatus),
        ),
    )
    val state: StateFlow<ListenUiState> = _ui.asStateFlow()

    private var words: List<Word> = emptyList()
    private var sequencer: ListenSequencer? = null
    private var playbackJob: Job? = null
    private var loadJob: Job? = null
    private var loadGeneration: Int = 0
    private var latestIntervalSeconds: Int = AppSettings.DEFAULTS.listenIntervalSeconds

    init {
        viewModelScope.launch {
            speechPlayer.status.collect { status -> handleTtsStatus(status) }
        }
        viewModelScope.launch {
            try {
                settingsRepository.observeSettings()
                    .flowOn(ioDispatcher)
                    .collect { settings -> applySettings(settings) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 设置读取失败时保留默认间隔/常亮，不影响降级与播放。
            }
        }
        loadWords()
    }

    // ---------------------------------------------------------------- 用户操作

    /** 播放/暂停/继续/重新播放（按当前阶段分派）。 */
    fun onTogglePlayPause() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT || words.isEmpty()) return
        when (current.phase) {
            ListenPhase.PLAYING -> pause()
            ListenPhase.PAUSED, ListenPhase.IDLE -> startPlayback(speakCurrent = true)
            ListenPhase.FINISHED -> {
                sequencer?.restart()
                publishCurrent()
                startPlayback(speakCurrent = true)
            }
            ListenPhase.TTS_UNAVAILABLE -> {
                if (speechPlayer.status.value == TtsStatus.READY) startPlayback(speakCurrent = true)
            }
        }
    }

    /** 下一词：播放中会切到下一词并朗读、重新开始间隔等待；暂停/停止/降级时仅切换显示词。 */
    fun onNext() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT) return
        val seq = sequencer ?: return
        if (current.phase == ListenPhase.FINISHED) return
        when (seq.next()) {
            is ListenAdvance.Finished -> {
                cancelPlaybackJob()
                speechPlayer.stop()
                publishCurrent()
                _ui.update { it.copy(phase = ListenPhase.FINISHED, notice = "已播放完所有单词") }
            }
            is ListenAdvance.Moved -> handleManualMove(current.phase)
        }
    }

    /** 上一词；顺序模式下在第一词停留原词，循环/随机模式回绕到末尾。 */
    fun onPrevious() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT) return
        val seq = sequencer ?: return
        if (current.phase == ListenPhase.FINISHED) {
            seq.previous()
            cancelPlaybackJob()
            publishCurrent()
            _ui.update { it.copy(phase = ListenPhase.PAUSED, notice = null) }
            return
        }
        seq.previous()
        handleManualMove(current.phase)
    }

    /** 停止：取消等待、停止朗读并把播放位置重置到当前序列第一个词。 */
    fun onStop() {
        val current = _ui.value
        if (current.loadMode != WordListLoadMode.CONTENT) return
        cancelPlaybackJob()
        speechPlayer.stop()
        sequencer?.restart()
        val ready = speechPlayer.status.value == TtsStatus.READY
        publishCurrent()
        _ui.update {
            it.copy(
                phase = if (ready) ListenPhase.IDLE else ListenPhase.TTS_UNAVAILABLE,
                notice = if (ready) "已停止播放" else null,
            )
        }
    }

    /** 手动重读当前词（仅 TTS READY 时提交给播放器）。 */
    fun onReplayCurrent() {
        if (_ui.value.loadMode != WordListLoadMode.CONTENT) return
        speakCurrentWord()
    }

    /** 切换播放间隔（2/4/6 秒）：校验后调用 SettingsRepository 持久化，由设置流回写状态。 */
    fun onIntervalChange(seconds: Int) {
        if (seconds !in AppSettings.LISTEN_INTERVALS) return
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { settingsRepository.setListenIntervalSeconds(seconds) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 写入失败保持原设置，不崩溃。
            }
        }
    }

    /** 切换播放顺序（不改设置表；会话内生效）。 */
    fun onPlayOrderChange(order: PlayOrder) {
        val seq = sequencer
        if (seq != null) {
            seq.setOrder(order)
            publishCurrent()
        }
        _ui.update { it.copy(playOrder = order) }
    }

    /** 切换听音常亮（持久化到 SettingsRepository）。 */
    fun onKeepScreenOnChange(enabled: Boolean) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { settingsRepository.setListenKeepScreenOn(enabled) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 写入失败保持原设置。
            }
        }
    }

    /** 加载失败重试。 */
    fun onRetry() {
        loadWords()
    }

    /** 页面切后台（ON_STOP）：若正在自动播放则暂停并停止朗读，避免后台残留。 */
    fun onPauseFromBackground() {
        if (_ui.value.loadMode == WordListLoadMode.CONTENT && _ui.value.phase == ListenPhase.PLAYING) {
            pause()
        }
    }

    /** 退出听音页/离开组合：取消等待并停止朗读（只 stop，不 release 共享单例）。 */
    fun onLeave() {
        cancelPlaybackJob()
        speechPlayer.stop()
        if (_ui.value.loadMode == WordListLoadMode.CONTENT && _ui.value.phase == ListenPhase.PLAYING) {
            _ui.update { it.copy(phase = ListenPhase.PAUSED, notice = null) }
        }
    }

    override fun onCleared() {
        cancelPlaybackJob()
        loadJob?.cancel()
        speechPlayer.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- 内部流程

    private fun applySettings(settings: AppSettings) {
        latestIntervalSeconds = normalizeListenIntervalSeconds(settings.listenIntervalSeconds)
        speechPlayer.setRate(settings.speechRate)
        _ui.update {
            it.copy(
                intervalSeconds = latestIntervalSeconds,
                keepScreenOn = settings.listenKeepScreenOn,
                showEnglishDefinition = settings.showEnglishDefinition,
            )
        }
    }

    private fun handleTtsStatus(status: TtsStatus) {
        val ready = status == TtsStatus.READY
        val previous = _ui.value
        _ui.update {
            it.copy(
                ttsReady = ready,
                ttsStatus = status,
                degradedMessage = listenDegradedMessage(status),
            )
        }
        if (!ready) {
            val wasPlaying = previous.phase == ListenPhase.PLAYING
            cancelPlaybackJob()
            if (wasPlaying) {
                speechPlayer.stop()
                _ui.update { it.copy(phase = ListenPhase.TTS_UNAVAILABLE) }
            }
        } else {
            val current = _ui.value
            if (current.loadMode == WordListLoadMode.CONTENT &&
                previous.phase == ListenPhase.TTS_UNAVAILABLE &&
                sequencer != null
            ) {
                startPlayback(speakCurrent = true)
            }
        }
    }

    private fun loadWords() {
        loadJob?.cancel()
        cancelPlaybackJob()
        val generation = ++loadGeneration
        _ui.update {
            it.copy(
                loadMode = WordListLoadMode.LOADING,
                phase = ListenPhase.IDLE,
                errorMessage = null,
                notice = null,
                currentWord = null,
                position = 0,
                total = 0,
                round = 1,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val items = gateway.all(selection)
                if (generation != loadGeneration) return@launch
                applyLoaded(items.map { it.word })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != loadGeneration) return@launch
                cancelPlaybackJob()
                _ui.update {
                    it.copy(
                        loadMode = WordListLoadMode.ERROR,
                        errorMessage = e.message ?: "未知错误",
                    )
                }
            }
        }
    }

    private fun applyLoaded(loaded: List<Word>) {
        words = loaded
        cancelPlaybackJob()
        val status = speechPlayer.status.value
        if (loaded.isEmpty()) {
            sequencer = null
            _ui.update {
                it.copy(
                    loadMode = WordListLoadMode.EMPTY,
                    phase = if (status == TtsStatus.READY) ListenPhase.IDLE else ListenPhase.TTS_UNAVAILABLE,
                    currentWord = null,
                    position = 0,
                    total = 0,
                    ttsReady = status == TtsStatus.READY,
                    ttsStatus = status,
                    degradedMessage = listenDegradedMessage(status),
                    errorMessage = null,
                )
            }
            return
        }
        val order = _ui.value.playOrder
        sequencer = ListenSequencer(size = loaded.size, order = order, random = randomSource)
        _ui.update {
            it.copy(
                loadMode = WordListLoadMode.CONTENT,
                total = loaded.size,
                ttsReady = status == TtsStatus.READY,
                ttsStatus = status,
                degradedMessage = listenDegradedMessage(status),
                errorMessage = null,
            )
        }
        publishCurrent()
        if (status == TtsStatus.READY) {
            startPlayback(speakCurrent = true)
        } else {
            _ui.update { it.copy(phase = ListenPhase.TTS_UNAVAILABLE) }
        }
    }

    private fun startPlayback(speakCurrent: Boolean) {
        if (words.isEmpty()) return
        val status = speechPlayer.status.value
        if (status != TtsStatus.READY) {
            cancelPlaybackJob()
            _ui.update {
                it.copy(
                    phase = ListenPhase.TTS_UNAVAILABLE,
                    ttsReady = false,
                    ttsStatus = status,
                    degradedMessage = listenDegradedMessage(status),
                )
            }
            return
        }
        cancelPlaybackJob()
        publishCurrent()
        _ui.update {
            it.copy(
                phase = ListenPhase.PLAYING,
                ttsReady = true,
                ttsStatus = status,
                degradedMessage = null,
                notice = null,
            )
        }
        if (speakCurrent) speakCurrentWord()
        launchAdvanceLoop()
    }

    private fun launchAdvanceLoop() {
        playbackJob?.cancel()
        val job = viewModelScope.launch {
            while (isActive) {
                listenDelay.delayMillis(listenIntervalMillis(latestIntervalSeconds))
                if (!isActive) break
                if (speechPlayer.status.value != TtsStatus.READY) break
                val seq = sequencer ?: break
                when (seq.next()) {
                    is ListenAdvance.Finished -> {
                        speechPlayer.stop()
                        publishCurrent()
                        _ui.update { it.copy(phase = ListenPhase.FINISHED, notice = "已播放完所有单词") }
                        break
                    }
                    is ListenAdvance.Moved -> {
                        publishCurrent()
                        speakCurrentWord()
                    }
                }
            }
        }
        playbackJob = job
    }

    private fun pause() {
        cancelPlaybackJob()
        speechPlayer.stop()
        _ui.update { it.copy(phase = ListenPhase.PAUSED, notice = null) }
    }

    private fun handleManualMove(previousPhase: ListenPhase) {
        cancelPlaybackJob()
        publishCurrent()
        if (previousPhase == ListenPhase.PLAYING && speechPlayer.status.value == TtsStatus.READY) {
            _ui.update { it.copy(phase = ListenPhase.PLAYING, notice = null) }
            speakCurrentWord()
            launchAdvanceLoop()
        } else {
            _ui.update { it.copy(phase = previousPhase, notice = null) }
        }
    }

    private fun speakCurrentWord() {
        if (speechPlayer.status.value != TtsStatus.READY) return
        val word = currentWord() ?: return
        if (word.spelling.isBlank()) return
        // 每次新词都以 interrupt=true 打断上一条，保证「上一词/下一词/暂停」立即生效。
        speechPlayer.speak(word.spelling)
    }

    private fun currentWord(): Word? = sequencer?.currentWordIndex?.let { words.getOrNull(it) }

    private fun publishCurrent() {
        val seq = sequencer ?: return
        val wordIndex = seq.currentWordIndex
        _ui.update {
            it.copy(
                currentWord = wordIndex?.let { index -> words.getOrNull(index) },
                position = if (wordIndex != null) seq.cursor + 1 else 0,
                total = words.size,
                round = seq.round,
                playOrder = seq.order,
            )
        }
    }

    private fun cancelPlaybackJob() {
        playbackJob?.cancel()
        playbackJob = null
    }
}
