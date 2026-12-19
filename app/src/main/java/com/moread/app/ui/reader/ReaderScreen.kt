package com.moread.app.ui.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.PdfOrientation
import com.moread.app.core.model.ReadingMode
import com.moread.app.core.model.RenderKind
import com.moread.app.ui.reader.components.AutoTurnControlBar
import com.moread.app.ui.reader.components.AutoTurnTopIndicator
import com.moread.app.ui.reader.components.ComicReaderView
import com.moread.app.ui.reader.components.InBookSearchSheet
import com.moread.app.ui.reader.components.PagedTextReaderView
import com.moread.app.ui.reader.components.PdfReaderView
import com.moread.app.ui.reader.components.ReaderBottomBar
import com.moread.app.ui.reader.components.ReaderTopBar
import com.moread.app.ui.reader.components.ScrollTextReaderView
import com.moread.app.ui.reader.components.TocAndBookmarksSheet
import com.moread.app.ui.reader.components.TtsControlSheet
import com.moread.app.ui.reader.components.TypographySheet
import com.moread.app.ui.theme.toColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import java.io.File

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    volumePageEvent: SharedFlow<Int>,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val ttsState by viewModel.ttsState.collectAsState()
    val colors = settings.themePreset.toColors()
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showTocSheet by remember { mutableStateOf(false) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(viewModel::importCustomFont)
    }

    // 生命周期监听：退后台/锁屏/退出时立刻持久化阅读进度与时长
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleResume()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.onLifecyclePause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onLifecyclePause()
        }
    }

    // 状态栏与导航栏图标随阅读主题深浅自动切换（避免浅底白字看不清）
    DisposableEffect(colors.isDark, view) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !colors.isDark
            controller.isAppearanceLightNavigationBars = !colors.isDark
        }
        onDispose { }
    }

    // PDF 屏幕方向锁定（支持一键切换横屏看图表公式，退出阅读页自动恢复）
    val currentRenderKind = state.book?.bookFormat?.renderKind
    DisposableEffect(currentRenderKind, settings.pdfOrientation) {
        if (currentRenderKind == RenderKind.PDF && activity != null) {
            activity.requestedOrientation = when (settings.pdfOrientation) {
                PdfOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                PdfOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                PdfOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        onDispose {
            if (currentRenderKind == RenderKind.PDF && activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    // 屏幕常亮与亮度覆盖（退出阅读页时自动还原）
    DisposableEffect(settings.keepScreenOn, settings.useSystemBrightness, settings.screenBrightness, state.isAutoTurnRunning) {
        val window = activity?.window
        if (window != null) {
            if (settings.keepScreenOn || state.isAutoTurnRunning) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val lp = window.attributes
            lp.screenBrightness = if (settings.useSystemBrightness) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                settings.screenBrightness.coerceIn(0.05f, 1.0f)
            }
            window.attributes = lp
        }
        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }

    // 拦截返回键：先收起菜单/自动翻页，再即时保存并退出
    BackHandler {
        when {
            state.showMenu -> viewModel.hideMenu()
            state.showAutoTurnBar -> viewModel.closeAutoTurn()
            else -> {
                viewModel.onLifecyclePause()
                onBack()
            }
        }
    }

    LaunchedEffect(state.snackMessage) {
        val msg = state.snackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackMessage()
    }

    // “已回到上次阅读位置”提示条 6 秒后自动淡出
    LaunchedEffect(state.restoredBannerText) {
        if (state.restoredBannerText != null) {
            delay(6000L)
            viewModel.dismissRestoreBanner()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .systemBarsPadding()
    ) {
        when {
            state.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = colors.accent)
                    Spacer(Modifier.height(12.dp))
                    Text("正在解析书籍…", color = colors.secondaryText)
                }
            }
            state.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        color = colors.text,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onBack) { Text("返回书架") }
                }
            }
            state.book != null && state.parsedBook != null -> {
                val book = state.book!!
                val parsed = state.parsedBook!!
                val renderKind = book.bookFormat.renderKind

                when (renderKind) {
                    RenderKind.PDF -> PdfReaderView(
                        filePath = book.filePath,
                        pageCount = parsed.pageCount,
                        currentPage = state.currentChapterIndex,
                        currentScrollOffset = state.currentScrollOffset,
                        jumpRequestId = state.jumpRequestId,
                        settings = settings,
                        colors = colors,
                        isAutoTurnRunning = state.isAutoTurnRunning,
                        hidePageBadge = state.restoredBannerText != null || state.showMenu || state.showAutoTurnBar,
                        autoTurnNextPageEvent = viewModel.autoTurnNextPageEvent,
                        volumePageEvent = volumePageEvent,
                        onPositionChanged = { pageIdx, scrollOff -> viewModel.onPositionChanged(pageIdx, 0, scrollOff) },
                        onCenterTap = viewModel::toggleMenu
                    )
                    RenderKind.COMIC -> ComicReaderView(
                        entries = parsed.comicEntries,
                        currentPage = state.currentChapterIndex,
                        jumpRequestId = state.jumpRequestId,
                        direction = settings.comicDirection,
                        autoTurnNextPageEvent = viewModel.autoTurnNextPageEvent,
                        volumePageEvent = volumePageEvent,
                        loadBytes = { entryName ->
                            val file = File(book.filePath)
                            if (book.bookFormat == BookFormat.CBR) {
                                viewModel.cbrParser.readEntryBytes(file, entryName)
                            } else {
                                viewModel.cbzParser.readEntryBytes(file, entryName)
                            }
                        },
                        onPageChanged = { pageIdx -> viewModel.onPositionChanged(pageIdx, 0, 0) },
                        onCenterTap = viewModel::toggleMenu
                    )
                    RenderKind.TEXT, RenderKind.DJVU -> {
                        val chapter = state.currentChapter ?: parsed.chapters.first()
                        if (settings.readingMode == ReadingMode.PAGED) {
                            PagedTextReaderView(
                                chapter = chapter,
                                chapterIndex = state.currentChapterIndex,
                                totalChapters = state.totalUnits,
                                currentCharOffset = state.currentCharOffset,
                                jumpRequestId = state.jumpRequestId,
                                settings = settings,
                                colors = colors,
                                progressPercent = state.currentProgressPercent,
                                ttsState = ttsState,
                                autoTurnNextPageEvent = viewModel.autoTurnNextPageEvent,
                                volumePageEvent = volumePageEvent,
                                onPositionChanged = { chIdx, charOff ->
                                    viewModel.onPositionChanged(chIdx, charOff, 0)
                                },
                                onRequestChapterSwitch = { nextIdx, targetOffset ->
                                    viewModel.jumpTo(nextIdx, targetOffset, 0)
                                },
                                onCenterTap = viewModel::toggleMenu
                            )
                        } else {
                            ScrollTextReaderView(
                                chapter = chapter,
                                chapterIndex = state.currentChapterIndex,
                                totalChapters = state.totalUnits,
                                jumpRequestId = state.jumpRequestId,
                                jumpTargetCharOffset = state.jumpTargetCharOffset,
                                jumpTargetScrollOffset = state.jumpTargetScrollOffset,
                                settings = settings,
                                colors = colors,
                                isAutoTurnRunning = state.isAutoTurnRunning,
                                ttsState = ttsState,
                                volumePageEvent = volumePageEvent,
                                onPositionChanged = { chIdx, charOff, scrollOff ->
                                    viewModel.onPositionChanged(chIdx, charOff, scrollOff)
                                },
                                onRequestChapterSwitch = { nextIdx ->
                                    viewModel.jumpTo(nextIdx, 0, 0)
                                },
                                onCenterTap = viewModel::toggleMenu
                            )
                        }
                    }
                }

                // 自动翻页顶部细进度指示条
                if (state.isAutoTurnRunning) {
                    AutoTurnTopIndicator(
                        ratio = state.autoTurnCountdownRatio,
                        colors = colors,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                // 恢复进度提醒浮条（中途退出后下次打开直接提示已续读）
                AnimatedVisibility(
                    visible = state.restoredBannerText != null && !state.showMenu,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 22.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surface.copy(alpha = 0.96f),
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.restoredBannerText.orEmpty(),
                                fontSize = 12.sp,
                                color = colors.text,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            TextButton(onClick = viewModel::restartFromBeginning) {
                                Text("从头读", fontSize = 12.sp, color = colors.accent)
                            }
                            IconButton(onClick = viewModel::dismissRestoreBanner) {
                                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.secondaryText)
                            }
                        }
                    }
                }

                // 顶部菜单栏
                AnimatedVisibility(
                    visible = state.showMenu,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    ReaderTopBar(
                        title = book.title,
                        chapterTitle = state.currentChapterTitle,
                        colors = colors,
                        onBack = {
                            viewModel.onLifecyclePause()
                            onBack()
                        },
                        onSearch = {
                            viewModel.hideMenu()
                            showSearchSheet = true
                        },
                        onAddBookmark = { viewModel.addCurrentBookmark() }
                    )
                }

                // 底部菜单栏
                AnimatedVisibility(
                    visible = state.showMenu,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    ReaderBottomBar(
                        chapterIndex = state.currentChapterIndex,
                        totalUnits = state.totalUnits,
                        progressPercent = state.currentProgressPercent,
                        supportsTts = book.bookFormat.supportsTts,
                        colors = colors,
                        prevLabel = if (renderKind == RenderKind.PDF || renderKind == RenderKind.COMIC) "上一页" else "上一章",
                        nextLabel = if (renderKind == RenderKind.PDF || renderKind == RenderKind.COMIC) "下一页" else "下一章",
                        typographyLabel = if (renderKind == RenderKind.PDF) "显示/排版" else "字体/主题",
                        onPrevChapter = { viewModel.jumpTo((state.currentChapterIndex - 1).coerceAtLeast(0)) },
                        onNextChapter = { viewModel.jumpTo((state.currentChapterIndex + 1).coerceAtMost(state.totalUnits - 1)) },
                        onSeekPercent = viewModel::jumpToPercent,
                        onOpenToc = {
                            viewModel.hideMenu()
                            showTocSheet = true
                        },
                        onOpenTypography = {
                            viewModel.hideMenu()
                            showTypographySheet = true
                        },
                        onToggleAutoTurn = viewModel::toggleAutoTurnPanel,
                        onOpenTts = {
                            viewModel.hideMenu()
                            viewModel.ensureTtsInitialized()
                            showTtsSheet = true
                        }
                    )
                }

                // 自动翻页悬浮控制卡
                AnimatedVisibility(
                    visible = state.showAutoTurnBar && !state.showMenu,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    AutoTurnControlBar(
                        isRunning = state.isAutoTurnRunning,
                        settings = settings,
                        colors = colors,
                        onToggleRunning = viewModel::toggleAutoTurnRunning,
                        onClose = viewModel::closeAutoTurn,
                        onConfigChange = viewModel::updateAutoTurnConfig
                    )
                }

                // 弹层：目录 & 书签
                if (showTocSheet) {
                    TocAndBookmarksSheet(
                        toc = parsed.toc,
                        bookmarks = state.bookmarks,
                        currentChapterIndex = state.currentChapterIndex,
                        onDismiss = { showTocSheet = false },
                        onSelectToc = { item ->
                            viewModel.jumpTo(item.chapterIndex, item.charOffset, 0)
                            showTocSheet = false
                        },
                        onSelectBookmark = { bm ->
                            viewModel.jumpTo(bm.chapterIndex, bm.charOffset, 0)
                            showTocSheet = false
                        },
                        onDeleteBookmark = viewModel::deleteBookmark
                    )
                }

                // 弹层：字体 / 排版 / 主题 / 亮度
                if (showTypographySheet) {
                    TypographySheet(
                        settings = settings,
                        renderKind = renderKind,
                        onDismiss = { showTypographySheet = false },
                        onFontSizeChange = viewModel::setFontSize,
                        onStepFontSize = viewModel::stepFontSize,
                        onLineHeightChange = viewModel::setLineHeight,
                        onParagraphSpacingChange = viewModel::setParagraphSpacing,
                        onMarginChange = viewModel::setHorizontalMargin,
                        onFirstLineIndentChange = viewModel::setFirstLineIndent,
                        onThemeChange = viewModel::setTheme,
                        onFontFamilyChange = viewModel::setFontFamily,
                        onImportCustomFont = { fontPicker.launch(arrayOf("*/*")) },
                        onReadingModeChange = viewModel::setReadingMode,
                        onComicDirectionChange = viewModel::setComicDirection,
                        onPdfViewModeChange = viewModel::setPdfViewMode,
                        onPdfAutoCropChange = viewModel::setPdfAutoCrop,
                        onPdfMatchThemeBgChange = viewModel::setPdfMatchThemeBg,
                        onPdfOrientationChange = viewModel::setPdfOrientation,
                        onKeepScreenOnChange = viewModel::setKeepScreenOn,
                        onBrightnessChange = viewModel::setBrightness
                    )
                }

                // 弹层：语音朗读 (TTS)
                if (showTtsSheet) {
                    TtsControlSheet(
                        ttsState = ttsState,
                        onDismiss = { showTtsSheet = false },
                        onPlayPause = viewModel::toggleTtsPlayPause,
                        onPrevSentence = viewModel::ttsPrevSentence,
                        onNextSentence = viewModel::ttsNextSentence,
                        onStop = viewModel::stopTts,
                        onSelectVoice = viewModel::selectTtsVoice,
                        onRateChange = viewModel::setTtsRate,
                        onPitchChange = viewModel::setTtsPitch,
                        onSleepTimerSelect = viewModel::setTtsSleepTimer,
                        onPreviewVoice = viewModel::previewTtsVoice,
                        onOpenSystemTtsSettings = viewModel::openSystemTtsSettings
                    )
                }

                // 弹层：书内搜索
                if (showSearchSheet) {
                    InBookSearchSheet(
                        results = state.searchResults,
                        isSearching = state.isSearching,
                        onDismiss = { showSearchSheet = false },
                        onSearch = viewModel::searchInBook,
                        onSelectMatch = { match ->
                            viewModel.jumpTo(match.chapterIndex, match.charOffset, 0)
                            showSearchSheet = false
                        }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp)
        )
    }
}
