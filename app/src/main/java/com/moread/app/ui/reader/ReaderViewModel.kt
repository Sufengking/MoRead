package com.moread.app.ui.reader

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moread.app.core.model.AutoTurnMode
import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookEntity
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.BookmarkEntity
import com.moread.app.core.model.ComicDirection
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.PdfOrientation
import com.moread.app.core.model.PdfViewMode
import com.moread.app.core.model.ReaderFontFamily
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.model.ReaderThemePreset
import com.moread.app.core.model.ReadingMode
import com.moread.app.core.model.ReadingProgress
import com.moread.app.core.model.SearchMatch
import com.moread.app.core.model.SleepTimerOption
import com.moread.app.core.util.Formatters
import com.moread.app.core.util.TextPaginator
import com.moread.app.data.prefs.ReaderPreferencesRepository
import com.moread.app.data.repository.LibraryRepository
import com.moread.app.data.storage.BookFileStorage
import com.moread.app.parser.CbrBookParser
import com.moread.app.parser.CbzBookParser
import com.moread.app.parser.PdfBookParser
import com.moread.app.tts.TtsController
import com.moread.app.tts.TtsPlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ReaderUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val book: BookEntity? = null,
    val parsedBook: ParsedBook? = null,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val currentScrollOffset: Int = 0,
    val currentProgressPercent: Float = 0f,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val showMenu: Boolean = false,
    val showAutoTurnBar: Boolean = false,
    val isAutoTurnRunning: Boolean = false,
    val autoTurnCountdownRatio: Float = 0f,
    val restoredBannerText: String? = null,
    val snackMessage: String? = null,
    val searchResults: List<SearchMatch> = emptyList(),
    val isSearching: Boolean = false,
    /** 用于通知 Scroll / Paged 组件强制跳转到目标 charOffset */
    val jumpRequestId: Long = 0L,
    val jumpTargetChapter: Int = 0,
    val jumpTargetCharOffset: Int = 0,
    val jumpTargetScrollOffset: Int = 0
) {
    val totalUnits: Int
        get() {
            val parsed = parsedBook ?: return book?.totalUnits?.coerceAtLeast(1) ?: 1
            return when (book?.bookFormat?.renderKind) {
                com.moread.app.core.model.RenderKind.PDF -> parsed.pageCount.coerceAtLeast(1)
                com.moread.app.core.model.RenderKind.COMIC -> parsed.comicEntries.size.coerceAtLeast(1)
                else -> parsed.chapters.size.coerceAtLeast(1)
            }
        }

    val currentChapter: BookChapter?
        get() = parsedBook?.chapters?.getOrNull(currentChapterIndex)

    val currentChapterTitle: String
        get() = when (book?.bookFormat?.renderKind) {
            com.moread.app.core.model.RenderKind.PDF -> "第 ${currentChapterIndex + 1} / $totalUnits 页"
            com.moread.app.core.model.RenderKind.COMIC -> "第 ${currentChapterIndex + 1} / $totalUnits 页"
            else -> currentChapter?.title ?: "第 ${currentChapterIndex + 1} 章"
        }
}

class ReaderViewModel(
    private val bookId: Long,
    private val repository: LibraryRepository,
    private val preferences: ReaderPreferencesRepository,
    private val storage: BookFileStorage,
    private val ttsController: TtsController
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val settings: StateFlow<ReaderSettings> = preferences.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ReaderSettings()
    )

    val ttsState: StateFlow<TtsPlaybackState> = ttsController.state

    private var saveJob: Job? = null
    private var autoTurnJob: Job? = null
    private var sessionStartMillis: Long = System.currentTimeMillis()
    private var lastTtsSentenceIdx: Int = 0
    private var cachedPdfChapters: List<BookChapter>? = null
    private var hasRestoredInitial: Boolean = false

    val pdfParser: PdfBookParser get() = repository.parserFactory.pdfParser
    val cbzParser: CbzBookParser get() = repository.parserFactory.cbzParser
    val cbrParser: CbrBookParser get() = repository.parserFactory.cbrParser

    init {
        loadBook()
        observeBookmarks()
        wireTtsChapterCallback()
    }

    private fun loadBook() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val entity = repository.getBook(bookId)
            if (entity == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "未找到该书籍记录。") }
                return@launch
            }
            val parsedResult = repository.loadParsedBook(entity)
            parsedResult.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        book = entity,
                        errorMessage = err.message ?: "书籍解析失败"
                    )
                }
                return@launch
            }
            val parsed = parsedResult.getOrThrow()
            val maxIdx = when (entity.bookFormat.renderKind) {
                com.moread.app.core.model.RenderKind.PDF -> (parsed.pageCount - 1).coerceAtLeast(0)
                com.moread.app.core.model.RenderKind.COMIC -> (parsed.comicEntries.size - 1).coerceAtLeast(0)
                else -> (parsed.chapters.size - 1).coerceAtLeast(0)
            }
            val restoredChapter = entity.lastChapterIndex.coerceIn(0, maxIdx)
            val restoredChar = entity.lastCharOffset.coerceAtLeast(0)
            val restoredScroll = entity.lastScrollOffset.coerceAtLeast(0)
            lastTtsSentenceIdx = entity.lastTtsSentenceIndex
            val chapterLen = parsed.chapters.getOrNull(restoredChapter)?.charCount ?: 0
            val progress = TextPaginator.computeOverallProgress(
                chapterIndex = restoredChapter,
                totalChapters = maxIdx + 1,
                charOffsetInChapter = restoredChar,
                chapterLength = chapterLen
            ).let { computed ->
                if (entity.lastProgressPercent > 0f && chapterLen == 0) entity.lastProgressPercent else computed
            }

            val shouldShowRestoreHint = entity.lastReadAt > 0L &&
                (restoredChapter > 0 || restoredChar > 0 || restoredScroll > 0)
            val restoredLabel = if (shouldShowRestoreHint) {
                val chapterLabel = when (entity.bookFormat.renderKind) {
                    com.moread.app.core.model.RenderKind.PDF,
                    com.moread.app.core.model.RenderKind.COMIC -> "第 ${restoredChapter + 1} 页"
                    else -> parsed.chapters.getOrNull(restoredChapter)?.title ?: "第 ${restoredChapter + 1} 章"
                }
                "已回到上次位置：$chapterLabel（${Formatters.formatPercent(progress)}）"
            } else null

            sessionStartMillis = System.currentTimeMillis()
            hasRestoredInitial = true

            _uiState.update {
                it.copy(
                    isLoading = false,
                    book = entity,
                    parsedBook = parsed,
                    currentChapterIndex = restoredChapter,
                    currentCharOffset = restoredChar,
                    currentScrollOffset = restoredScroll,
                    currentProgressPercent = progress,
                    restoredBannerText = restoredLabel,
                    jumpRequestId = it.jumpRequestId + 1,
                    jumpTargetChapter = restoredChapter,
                    jumpTargetCharOffset = restoredChar,
                    jumpTargetScrollOffset = restoredScroll
                )
            }

            // 打开书籍即刻更新 lastReadAt，确保书架“继续阅读”立即可见
            flushProgressNow()
        }
    }

    private fun observeBookmarks() {
        viewModelScope.launch {
            repository.observeBookmarks(bookId).collect { list ->
                _uiState.update { it.copy(bookmarks = list) }
            }
        }
    }

    private fun wireTtsChapterCallback() {
        ttsController.onRequestNextChapter = { targetBookId, nextChapterIdx ->
            if (targetBookId == bookId) {
                viewModelScope.launch {
                    val state = _uiState.value
                    val chapters = state.parsedBook?.chapters ?: return@launch
                    if (nextChapterIdx in chapters.indices) {
                        val nextChapter = chapters[nextChapterIdx]
                        jumpTo(nextChapterIdx, 0)
                        val sents = TextPaginator.splitIntoSentences(nextChapter.plainText)
                        ttsController.continueWithChapter(nextChapterIdx, nextChapter.title, sents)
                    } else if (state.book?.bookFormat == BookFormat.PDF) {
                        val total = state.totalUnits
                        if (nextChapterIdx in 0 until total) {
                            jumpTo(nextChapterIdx, 0)
                            val pageText = withContext(Dispatchers.IO) {
                                pdfParser.extractPageText(File(state.book.filePath), nextChapterIdx)
                            }
                            if (pageText.isNotBlank()) {
                                ttsController.continueWithChapter(
                                    nextChapterIdx,
                                    "第 ${nextChapterIdx + 1} 页",
                                    TextPaginator.splitIntoSentences(pageText)
                                )
                            } else {
                                ttsController.stop()
                                showMessage("下一页为扫描图片，暂无可朗读文字")
                            }
                        } else {
                            ttsController.stop()
                            showMessage("已朗读至全书末尾")
                        }
                    } else {
                        ttsController.stop()
                        showMessage("已朗读至全书末尾")
                    }
                }
            }
        }
    }

    // ---------------- 阅读进度记忆（多点防抖 + 即时刷新） ----------------

    fun onPositionChanged(chapterIndex: Int, charOffset: Int, scrollOffset: Int = 0) {
        if (!hasRestoredInitial) return
        val state = _uiState.value
        val maxIdx = (state.totalUnits - 1).coerceAtLeast(0)
        val safeChapter = chapterIndex.coerceIn(0, maxIdx)
        val chapterLen = state.parsedBook?.chapters?.getOrNull(safeChapter)?.charCount ?: 0
        val safeChar = charOffset.coerceAtLeast(0).let { if (chapterLen > 0) it.coerceAtMost(chapterLen) else it }
        val progress = TextPaginator.computeOverallProgress(
            chapterIndex = safeChapter,
            totalChapters = state.totalUnits,
            charOffsetInChapter = safeChar,
            chapterLength = chapterLen
        )
        _uiState.update {
            it.copy(
                currentChapterIndex = safeChapter,
                currentCharOffset = safeChar,
                currentScrollOffset = scrollOffset.coerceAtLeast(0),
                currentProgressPercent = progress
            )
        }
        scheduleSaveProgress()
    }

    fun jumpTo(chapterIndex: Int, charOffset: Int = 0, scrollOffset: Int = 0) {
        val state = _uiState.value
        val maxIdx = (state.totalUnits - 1).coerceAtLeast(0)
        val safeChapter = chapterIndex.coerceIn(0, maxIdx)
        val chapterLen = state.parsedBook?.chapters?.getOrNull(safeChapter)?.charCount ?: 0
        val safeChar = charOffset.coerceAtLeast(0).let { if (chapterLen > 0) it.coerceAtMost(chapterLen) else it }
        val progress = TextPaginator.computeOverallProgress(safeChapter, state.totalUnits, safeChar, chapterLen)
        _uiState.update {
            it.copy(
                currentChapterIndex = safeChapter,
                currentCharOffset = safeChar,
                currentScrollOffset = scrollOffset,
                currentProgressPercent = progress,
                restoredBannerText = null,
                jumpRequestId = it.jumpRequestId + 1,
                jumpTargetChapter = safeChapter,
                jumpTargetCharOffset = safeChar,
                jumpTargetScrollOffset = scrollOffset
            )
        }
        flushProgressNow()
    }

    fun jumpToPercent(percent: Float) {
        val state = _uiState.value
        val total = state.totalUnits
        val target = ((total - 1) * percent.coerceIn(0f, 1f)).toInt().coerceIn(0, (total - 1).coerceAtLeast(0))
        jumpTo(target, 0, 0)
    }

    fun restartFromBeginning() {
        jumpTo(0, 0, 0)
        showMessage("已回到书籍开头")
    }

    fun dismissRestoreBanner() {
        _uiState.update { it.copy(restoredBannerText = null) }
    }

    private fun scheduleSaveProgress() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(900L)
            persistCurrentProgress()
        }
    }

    /** 立即同步进度到数据库（在退出、切后台、切换章节时调用） */
    fun flushProgressNow() {
        if (!hasRestoredInitial) return
        saveJob?.cancel()
        viewModelScope.launch(NonCancellable) {
            persistCurrentProgress()
        }
    }

    /** 记录本次阅读时长（ON_PAUSE / ON_STOP / onCleared 调用） */
    fun onLifecyclePause() {
        val now = System.currentTimeMillis()
        val elapsedSec = ((now - sessionStartMillis) / 1000L).coerceIn(0L, 3600L * 4)
        sessionStartMillis = now
        flushProgressNow()
        if (elapsedSec >= 3L) {
            viewModelScope.launch(NonCancellable) {
                repository.addReadingDuration(bookId, elapsedSec)
            }
        }
    }

    fun onLifecycleResume() {
        sessionStartMillis = System.currentTimeMillis()
    }

    private suspend fun persistCurrentProgress() {
        val state = _uiState.value
        if (state.book == null || !hasRestoredInitial) return
        val progress = ReadingProgress(
            chapterIndex = state.currentChapterIndex,
            chapterTitle = state.currentChapterTitle,
            charOffset = state.currentCharOffset,
            scrollOffset = state.currentScrollOffset,
            totalUnits = state.totalUnits,
            progressPercent = state.currentProgressPercent,
            ttsSentenceIndex = if (ttsController.state.value.bookId == bookId) {
                ttsController.state.value.sentenceIndex
            } else lastTtsSentenceIdx,
            isFinished = state.currentProgressPercent >= 0.995f
        )
        repository.saveProgress(bookId, progress)
    }

    // ---------------- 菜单与 UI 控制 ----------------

    fun toggleMenu() {
        _uiState.update { it.copy(showMenu = !it.showMenu) }
    }

    fun hideMenu() {
        _uiState.update { it.copy(showMenu = false) }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackMessage = msg) }
    }

    fun consumeSnackMessage() {
        _uiState.update { it.copy(snackMessage = null) }
    }

    // ---------------- 排版与设置 ----------------

    fun setFontSize(sizeSp: Float) = viewModelScope.launch { preferences.updateFontSize(sizeSp) }
    fun stepFontSize(delta: Float) = setFontSize(settings.value.fontSizeSp + delta)
    fun setLineHeight(mult: Float) = viewModelScope.launch { preferences.updateLineHeight(mult) }
    fun setParagraphSpacing(dp: Float) = viewModelScope.launch { preferences.updateParagraphSpacing(dp) }
    fun setHorizontalMargin(dp: Float) = viewModelScope.launch { preferences.updateHorizontalMargin(dp) }
    fun setFirstLineIndent(enabled: Boolean) = viewModelScope.launch { preferences.updateFirstLineIndent(enabled) }
    fun setTheme(preset: ReaderThemePreset) = viewModelScope.launch { preferences.updateTheme(preset) }
    fun setFontFamily(family: ReaderFontFamily) = viewModelScope.launch { preferences.updateFontFamily(family) }
    fun setReadingMode(mode: ReadingMode) {
        flushProgressNow()
        viewModelScope.launch { preferences.updateReadingMode(mode) }
    }
    fun setComicDirection(direction: ComicDirection) = viewModelScope.launch { preferences.updateComicDirection(direction) }
    fun setPdfViewMode(mode: PdfViewMode) {
        flushProgressNow()
        viewModelScope.launch { preferences.updatePdfViewMode(mode) }
    }
    fun setPdfAutoCrop(enabled: Boolean) = viewModelScope.launch { preferences.updatePdfAutoCrop(enabled) }
    fun setPdfMatchThemeBg(enabled: Boolean) = viewModelScope.launch { preferences.updatePdfMatchThemeBg(enabled) }
    fun setPdfOrientation(orientation: PdfOrientation) = viewModelScope.launch { preferences.updatePdfOrientation(orientation) }
    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { preferences.updateKeepScreenOn(enabled) }
    fun setBrightness(useSystem: Boolean, value: Float) = viewModelScope.launch {
        preferences.updateBrightness(useSystem, value)
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storage.copyCustomFont(uri) }
                .onSuccess { file ->
                    preferences.updateFontFamily(ReaderFontFamily.CUSTOM, file.absolutePath)
                    showMessage("已导入自定义字体：${file.name}")
                }
                .onFailure {
                    showMessage("字体导入失败：${it.message ?: "未知错误"}")
                }
        }
    }

    // ---------------- 自动翻页 ----------------

    fun toggleAutoTurnPanel() {
        _uiState.update { it.copy(showAutoTurnBar = !it.showAutoTurnBar, showMenu = false) }
    }

    fun closeAutoTurn() {
        stopAutoTurn()
        _uiState.update { it.copy(showAutoTurnBar = false) }
    }

    fun startAutoTurn() {
        if (settings.value.autoTurnMode == AutoTurnMode.SMOOTH_SCROLL) {
            val renderKind = _uiState.value.book?.bookFormat?.renderKind
            viewModelScope.launch {
                if (renderKind == com.moread.app.core.model.RenderKind.PDF) {
                    if (settings.value.pdfViewMode != PdfViewMode.CONTINUOUS_SCROLL) {
                        preferences.updatePdfViewMode(PdfViewMode.CONTINUOUS_SCROLL)
                    }
                } else if (settings.value.readingMode != ReadingMode.SCROLL) {
                    preferences.updateReadingMode(ReadingMode.SCROLL)
                }
            }
            _uiState.update { it.copy(isAutoTurnRunning = true, showAutoTurnBar = true) }
            autoTurnJob?.cancel()
            return
        }
        autoTurnJob?.cancel()
        _uiState.update { it.copy(isAutoTurnRunning = true, showAutoTurnBar = true, autoTurnCountdownRatio = 0f) }
        autoTurnJob = viewModelScope.launch {
            while (true) {
                val intervalMs = (settings.value.autoTurnIntervalSec * 1000L).coerceAtLeast(2000L)
                val steps = 40
                val stepMs = intervalMs / steps
                for (i in 1..steps) {
                    delay(stepMs)
                    _uiState.update { it.copy(autoTurnCountdownRatio = i.toFloat() / steps) }
                }
                _uiState.update { it.copy(autoTurnCountdownRatio = 0f) }
                _autoTurnNextPageEvent.emit(Unit)
            }
        }
    }

    private val _autoTurnNextPageEvent = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val autoTurnNextPageEvent = _autoTurnNextPageEvent

    fun stopAutoTurn() {
        autoTurnJob?.cancel()
        autoTurnJob = null
        _uiState.update { it.copy(isAutoTurnRunning = false, autoTurnCountdownRatio = 0f) }
    }

    fun toggleAutoTurnRunning() {
        if (_uiState.value.isAutoTurnRunning) stopAutoTurn() else startAutoTurn()
    }

    fun updateAutoTurnConfig(mode: AutoTurnMode, intervalSec: Int, scrollSpeed: Float) {
        viewModelScope.launch {
            preferences.updateAutoTurnConfig(mode, intervalSec, scrollSpeed)
            if (_uiState.value.isAutoTurnRunning) {
                startAutoTurn()
            }
        }
    }

    // ---------------- 语音朗读 (TTS) ----------------

    fun ensureTtsInitialized() {
        ttsController.ensureInitialized()
    }

    fun startOrResumeTtsFromCurrent() {
        val state = _uiState.value
        val book = state.book ?: return
        if (!book.bookFormat.supportsTts) {
            showMessage("${book.bookFormat.displayName} 为纯图像漫画格式，不支持语音朗读")
            return
        }
        viewModelScope.launch {
            val chapterText: String
            val chapterTitle: String
            if (book.bookFormat == BookFormat.PDF) {
                chapterTitle = "第 ${state.currentChapterIndex + 1} 页"
                chapterText = withContext(Dispatchers.IO) {
                    pdfParser.extractPageText(File(book.filePath), state.currentChapterIndex)
                }
            } else {
                val chapter = state.currentChapter
                chapterTitle = chapter?.title.orEmpty()
                chapterText = chapter?.plainText.orEmpty()
            }
            val sentences = TextPaginator.splitIntoSentences(chapterText)
            if (sentences.isEmpty()) {
                showMessage("当前位置没有可朗读的文字内容")
                return@launch
            }
            // 按当前阅读字符偏移定位到最接近的句子开始朗读
            val targetSentIdx = sentences.indexOfFirst { it.charEnd > state.currentCharOffset }
                .takeIf { it >= 0 }
                ?: if (state.currentChapterIndex == book.lastChapterIndex) lastTtsSentenceIdx else 0
            ttsController.startReading(
                bookId = book.id,
                bookTitle = book.title,
                chapterIndex = state.currentChapterIndex,
                chapterTitle = chapterTitle,
                chapterSentences = sentences,
                startSentenceIndex = targetSentIdx
            )
        }
    }

    fun toggleTtsPlayPause() {
        val s = ttsController.state.value
        if (s.bookId == bookId && s.isActive) {
            ttsController.togglePlayPause()
        } else {
            startOrResumeTtsFromCurrent()
        }
    }

    fun stopTts() = ttsController.stop()
    fun ttsNextSentence() = ttsController.nextSentence()
    fun ttsPrevSentence() = ttsController.previousSentence()

    fun selectTtsVoice(voiceName: String?) {
        ttsController.selectVoice(voiceName)
        viewModelScope.launch { preferences.updateTtsVoice(voiceName) }
    }

    fun setTtsRate(rate: Float) {
        ttsController.setRate(rate)
        viewModelScope.launch { preferences.updateTtsRate(rate) }
    }

    fun setTtsPitch(pitch: Float) {
        ttsController.setPitch(pitch)
        viewModelScope.launch { preferences.updateTtsPitch(pitch) }
    }

    fun setTtsSleepTimer(option: SleepTimerOption) = ttsController.setSleepTimer(option)
    fun previewTtsVoice() = ttsController.previewVoice()
    fun openSystemTtsSettings() = ttsController.openSystemTtsSettings()

    // ---------------- 书签 ----------------

    fun addCurrentBookmark(note: String = "") {
        val state = _uiState.value
        val excerpt = state.currentChapter?.plainText
            ?.drop(state.currentCharOffset)
            ?.take(90)
            ?.trim()
            .orEmpty()
            .ifBlank { state.currentChapterTitle }
        viewModelScope.launch {
            repository.addBookmark(
                bookId = bookId,
                chapterIndex = state.currentChapterIndex,
                chapterTitle = state.currentChapterTitle,
                charOffset = state.currentCharOffset,
                progressPercent = state.currentProgressPercent,
                excerpt = excerpt,
                note = note
            )
            showMessage("已添加书签")
        }
    }

    fun deleteBookmark(bookmark: BookmarkEntity) {
        viewModelScope.launch {
            repository.deleteBookmark(bookmark)
            showMessage("已删除书签")
        }
    }

    // ---------------- 书内全文搜索 ----------------

    fun searchInBook(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            val state = _uiState.value
            val chapters = if (state.book?.bookFormat == BookFormat.PDF) {
                cachedPdfChapters ?: withContext(Dispatchers.IO) {
                    pdfParser.extractAllPagesAsChapters(File(state.book.filePath)).also {
                        cachedPdfChapters = it
                    }
                }
            } else {
                state.parsedBook?.chapters.orEmpty()
            }

            val matches = withContext(Dispatchers.Default) {
                val results = mutableListOf<SearchMatch>()
                for (ch in chapters) {
                    var idx = ch.plainText.indexOf(query, ignoreCase = true)
                    while (idx >= 0 && results.size < 120) {
                        val start = (idx - 18).coerceAtLeast(0)
                        val end = (idx + query.length + 28).coerceAtMost(ch.plainText.length)
                        val snippet = ch.plainText.substring(start, end).replace('\n', ' ')
                        results += SearchMatch(
                            chapterIndex = ch.index,
                            chapterTitle = ch.title,
                            charOffset = idx,
                            snippet = (if (start > 0) "…" else "") + snippet + (if (end < ch.plainText.length) "…" else "")
                        )
                        idx = ch.plainText.indexOf(query, idx + query.length, ignoreCase = true)
                    }
                    if (results.size >= 120) break
                }
                results
            }
            _uiState.update { it.copy(searchResults = matches, isSearching = false) }
        }
    }

    override fun onCleared() {
        stopAutoTurn()
        onLifecyclePause()
        super.onCleared()
    }
}
