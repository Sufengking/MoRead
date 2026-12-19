package com.moread.app.tts

import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.moread.app.core.model.SleepTimerOption
import com.moread.app.core.util.TtsSentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 离线语音朗读控制器（单例，由 AppContainer 持有，与 TtsService 前台服务协作）。
 * - 使用 Android 系统内置 TextToSpeech，完全离线可用，无需登录/联网
 * - 自动列出设备所有可用音色（优先中文、区分离线与在线音色）
 * - 支持语速、音调、上下句跳转、自动切下一章、定时关闭
 * - 实时回调保存朗读句子索引，下次打开书籍还能接着听
 */
class TtsController(private val appContext: Context) : TextToSpeech.OnInitListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var sentences: List<TtsSentence> = emptyList()
    private var pendingStartAfterInit: Boolean = false
    private var sleepJob: Job? = null
    private var stopAtChapterEnd: Boolean = false
    private var currentVoiceName: String? = null
    private var currentRate: Float = 1.0f
    private var currentPitch: Float = 1.0f

    /** 当一章读完请求切换下一章时的回调 */
    var onRequestNextChapter: ((bookId: Long, nextChapterIndex: Int) -> Unit)? = null

    /** 每朗读/暂停一句时的进度记忆回调 (bookId, chapterIndex, sentenceIndex, charOffset) */
    var onProgressCallback: ((Long, Int, Int, Int) -> Unit)? = null

    private val _state = MutableStateFlow(TtsPlaybackState())
    val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

    fun ensureInitialized() {
        if (tts != null) return
        _state.update { it.copy(statusMessage = "正在初始化语音引擎…") }
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            _state.update {
                it.copy(
                    isInitialized = false,
                    statusMessage = "未检测到可用的系统语音引擎，请前往系统设置安装中文离线语音包。"
                )
            }
            return
        }

        val engine = tts ?: return
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val idx = utteranceId?.removePrefix("sent_")?.toIntOrNull() ?: return
                scope.launch {
                    val sent = sentences.getOrNull(idx) ?: return@launch
                    _state.update {
                        it.copy(
                            isPlaying = true,
                            isPaused = false,
                            sentenceIndex = idx,
                            currentSentenceText = sent.text,
                            currentCharOffset = sent.charStart,
                            statusMessage = null
                        )
                    }
                    notifyProgress()
                }
            }

            override fun onDone(utteranceId: String?) {
                val idx = utteranceId?.removePrefix("sent_")?.toIntOrNull() ?: return
                scope.launch {
                    if (!_state.value.isPlaying) return@launch
                    val nextIdx = idx + 1
                    if (nextIdx < sentences.size) {
                        speakSentence(nextIdx)
                    } else {
                        handleChapterEnd()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                scope.launch {
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            isPaused = true,
                            statusMessage = "当前音色朗读失败，请尝试切换其他离线音色。"
                        )
                    }
                }
            }
        })

        // 加载音色列表（中文优先，离线音色优先）
        val voices = loadVoiceOptions(engine)
        applyVoiceAndParams(engine)
        _state.update {
            it.copy(
                isInitialized = true,
                availableVoices = voices,
                selectedVoiceName = currentVoiceName ?: engine.voice?.name,
                rate = currentRate,
                pitch = currentPitch,
                statusMessage = if (voices.isEmpty()) "系统暂无语音包，请在设置中下载中文离线语音。" else null
            )
        }
        if (pendingStartAfterInit) {
            pendingStartAfterInit = false
            speakSentence(_state.value.sentenceIndex)
        }
    }

    fun startReading(
        bookId: Long,
        bookTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        chapterSentences: List<TtsSentence>,
        startSentenceIndex: Int = 0
    ) {
        if (chapterSentences.isEmpty()) {
            _state.update { it.copy(statusMessage = "当前章节没有可朗读的文字。") }
            return
        }
        ensureInitialized()
        sentences = chapterSentences
        val safeIdx = startSentenceIndex.coerceIn(0, chapterSentences.lastIndex)
        val firstSent = chapterSentences[safeIdx]
        _state.update {
            it.copy(
                bookId = bookId,
                bookTitle = bookTitle,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                sentenceIndex = safeIdx,
                totalSentences = chapterSentences.size,
                currentSentenceText = firstSent.text,
                currentCharOffset = firstSent.charStart,
                isPlaying = true,
                isPaused = false,
                statusMessage = null
            )
        }
        startForegroundService()
        if (_state.value.isInitialized) {
            speakSentence(safeIdx)
        } else {
            pendingStartAfterInit = true
        }
    }

    /** 切换章节时无缝继续朗读 */
    fun continueWithChapter(
        chapterIndex: Int,
        chapterTitle: String,
        chapterSentences: List<TtsSentence>
    ) {
        val bId = _state.value.bookId ?: return
        if (chapterSentences.isEmpty()) {
            stop()
            return
        }
        startReading(bId, _state.value.bookTitle, chapterIndex, chapterTitle, chapterSentences, 0)
    }

    fun pause() {
        tts?.stop()
        _state.update { it.copy(isPlaying = false, isPaused = true) }
        notifyProgress()
        updateNotification()
    }

    fun resume() {
        if (sentences.isEmpty()) return
        ensureInitialized()
        _state.update { it.copy(isPlaying = true, isPaused = false) }
        startForegroundService()
        if (_state.value.isInitialized) {
            speakSentence(_state.value.sentenceIndex.coerceIn(0, sentences.lastIndex))
        } else {
            pendingStartAfterInit = true
        }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else resume()
    }

    fun nextSentence() {
        if (sentences.isEmpty()) return
        val next = (_state.value.sentenceIndex + 1).coerceAtMost(sentences.lastIndex)
        if (next == _state.value.sentenceIndex && _state.value.sentenceIndex == sentences.lastIndex) {
            handleChapterEnd()
            return
        }
        if (_state.value.isPlaying) speakSentence(next) else previewSentenceIndex(next)
    }

    fun previousSentence() {
        if (sentences.isEmpty()) return
        val prev = (_state.value.sentenceIndex - 1).coerceAtLeast(0)
        if (_state.value.isPlaying) speakSentence(prev) else previewSentenceIndex(prev)
    }

    fun stop() {
        pendingStartAfterInit = false
        cancelSleepTimer()
        notifyProgress()
        tts?.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                statusMessage = null
            )
        }
        stopForegroundService()
    }

    fun selectVoice(voiceName: String?) {
        currentVoiceName = voiceName
        val engine = tts
        if (engine != null && _state.value.isInitialized) {
            applyVoiceAndParams(engine)
            _state.update { it.copy(selectedVoiceName = voiceName ?: engine.voice?.name) }
            if (_state.value.isPlaying) {
                speakSentence(_state.value.sentenceIndex)
            }
        } else {
            _state.update { it.copy(selectedVoiceName = voiceName) }
        }
    }

    fun setRate(rate: Float) {
        currentRate = rate.coerceIn(0.5f, 3.0f)
        tts?.setSpeechRate(currentRate)
        _state.update { it.copy(rate = currentRate) }
        if (_state.value.isPlaying) {
            speakSentence(_state.value.sentenceIndex)
        }
    }

    fun setPitch(pitch: Float) {
        currentPitch = pitch.coerceIn(0.5f, 2.0f)
        tts?.setPitch(currentPitch)
        _state.update { it.copy(pitch = currentPitch) }
        if (_state.value.isPlaying) {
            speakSentence(_state.value.sentenceIndex)
        }
    }

    fun previewVoice(sampleText: String = "欢迎使用 Finn阅 离线语音朗读，祝您阅读愉快。") {
        ensureInitialized()
        val engine = tts ?: return
        if (!_state.value.isInitialized) return
        applyVoiceAndParams(engine)
        engine.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "preview")
    }

    fun setSleepTimer(option: SleepTimerOption) {
        cancelSleepTimer()
        when (option.minutes) {
            null -> _state.update { it.copy(sleepTimerLabel = option.label, sleepRemainingSeconds = null) }
            -1 -> {
                stopAtChapterEnd = true
                _state.update { it.copy(sleepTimerLabel = option.label, sleepRemainingSeconds = null) }
            }
            else -> {
                var remaining = option.minutes * 60
                _state.update { it.copy(sleepTimerLabel = option.label, sleepRemainingSeconds = remaining) }
                sleepJob = scope.launch {
                    while (remaining > 0) {
                        delay(1000L)
                        remaining--
                        _state.update { it.copy(sleepRemainingSeconds = remaining) }
                    }
                    pause()
                    _state.update {
                        it.copy(
                            sleepTimerLabel = "定时已结束",
                            sleepRemainingSeconds = null
                        )
                    }
                }
            }
        }
    }

    fun openSystemTtsSettings() {
        val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        stopAtChapterEnd = false
    }

    private fun previewSentenceIndex(idx: Int) {
        val sent = sentences.getOrNull(idx) ?: return
        _state.update {
            it.copy(
                sentenceIndex = idx,
                currentSentenceText = sent.text,
                currentCharOffset = sent.charStart
            )
        }
        notifyProgress()
        updateNotification()
    }

    private fun speakSentence(idx: Int) {
        val engine = tts ?: return
        val sent = sentences.getOrNull(idx) ?: return
        applyVoiceAndParams(engine)
        _state.update {
            it.copy(
                sentenceIndex = idx,
                currentSentenceText = sent.text,
                currentCharOffset = sent.charStart,
                isPlaying = true,
                isPaused = false
            )
        }
        engine.speak(sent.text, TextToSpeech.QUEUE_FLUSH, null, "sent_$idx")
        updateNotification()
    }

    private fun handleChapterEnd() {
        if (stopAtChapterEnd) {
            stopAtChapterEnd = false
            pause()
            _state.update { it.copy(sleepTimerLabel = "本章结束已停", statusMessage = "已读完本章，定时关闭生效。") }
            return
        }
        val s = _state.value
        val bId = s.bookId
        val callback = onRequestNextChapter
        if (bId != null && callback != null) {
            callback(bId, s.chapterIndex + 1)
        } else {
            stop()
        }
    }

    private fun notifyProgress() {
        val s = _state.value
        val bId = s.bookId ?: return
        onProgressCallback?.invoke(bId, s.chapterIndex, s.sentenceIndex, s.currentCharOffset)
    }

    private fun applyVoiceAndParams(engine: TextToSpeech) {
        val desired = currentVoiceName
        if (!desired.isNullOrBlank()) {
            val matched = engine.voices?.firstOrNull { it.name == desired }
            if (matched != null) {
                runCatching { engine.voice = matched }
            }
        } else {
            // 默认优先中文离线音色
            val zhVoice = engine.voices?.firstOrNull {
                it.locale.language == "zh" && !it.isNetworkConnectionRequired
            } ?: engine.voices?.firstOrNull { it.locale.language == "zh" }
            if (zhVoice != null) {
                runCatching { engine.voice = zhVoice }
            } else {
                runCatching { engine.language = Locale.SIMPLIFIED_CHINESE }
            }
        }
        engine.setSpeechRate(currentRate)
        engine.setPitch(currentPitch)
    }

    private fun loadVoiceOptions(engine: TextToSpeech): List<TtsVoiceOption> {
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull().orEmpty()
        return rawVoices
            .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .map { voice ->
                val lang = voice.locale.language.lowercase()
                val label = when {
                    lang == "zh" && voice.locale.country.equals("TW", true) -> "中文（繁体/台湾）"
                    lang == "zh" && voice.locale.country.equals("HK", true) -> "中文（粤语/香港）"
                    lang == "zh" -> "中文（普通话）"
                    lang == "en" -> "英语（${voice.locale.country.ifBlank { "通用" }}）"
                    else -> voice.locale.displayName
                }
                val offline = !voice.isNetworkConnectionRequired
                val shortName = voice.name
                    .substringAfterLast('-')
                    .substringAfterLast('#')
                    .ifBlank { voice.name }
                TtsVoiceOption(
                    name = voice.name,
                    displayName = "$label · $shortName",
                    localeTag = voice.locale.toLanguageTag(),
                    languageLabel = label,
                    isOffline = offline
                )
            }
            .sortedWith(
                compareByDescending<TtsVoiceOption> { it.localeTag.startsWith("zh") }
                    .thenByDescending { it.isOffline }
                    .thenBy { it.languageLabel }
                    .thenBy { it.displayName }
            )
    }

    private fun startForegroundService() {
        val intent = Intent(appContext, TtsService::class.java).apply {
            action = TtsService.ACTION_START
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        }
    }

    private fun updateNotification() {
        if (!_state.value.isActive) return
        val intent = Intent(appContext, TtsService::class.java).apply {
            action = TtsService.ACTION_UPDATE
        }
        runCatching { appContext.startService(intent) }
    }

    private fun stopForegroundService() {
        val intent = Intent(appContext, TtsService::class.java)
        runCatching { appContext.stopService(intent) }
    }
}
