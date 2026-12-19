package com.moread.app.tts

/** 单个可选语音音色信息 */
data class TtsVoiceOption(
    val name: String,
    val displayName: String,
    val localeTag: String,
    val languageLabel: String,
    val isOffline: Boolean
)

/** 语音朗读实时状态 */
data class TtsPlaybackState(
    val isInitialized: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val bookId: Long? = null,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val sentenceIndex: Int = 0,
    val totalSentences: Int = 0,
    val currentSentenceText: String = "",
    val currentCharOffset: Int = 0,
    val selectedVoiceName: String? = null,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val sleepTimerLabel: String = "不开启",
    val sleepRemainingSeconds: Int? = null,
    val availableVoices: List<TtsVoiceOption> = emptyList(),
    val statusMessage: String? = null
) {
    val isActive: Boolean get() = isPlaying || isPaused
}
