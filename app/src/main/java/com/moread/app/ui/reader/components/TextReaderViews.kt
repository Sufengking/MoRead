package com.moread.app.ui.reader.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.AutoTurnMode
import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ReaderFontFamily
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.util.Formatters
import com.moread.app.core.util.TextPaginator
import com.moread.app.tts.TtsPlaybackState
import com.moread.app.ui.theme.ReaderColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun rememberReaderFontFamily(settings: ReaderSettings): FontFamily =
    remember(settings.fontFamily, settings.customFontPath) {
        when (settings.fontFamily) {
            ReaderFontFamily.SYSTEM -> FontFamily.Default
            ReaderFontFamily.SERIF -> FontFamily.Serif
            ReaderFontFamily.SANS_SERIF -> FontFamily.SansSerif
            ReaderFontFamily.MONOSPACE -> FontFamily.Monospace
            ReaderFontFamily.CUSTOM -> {
                val path = settings.customFontPath
                if (!path.isNullOrBlank() && File(path).exists()) {
                    runCatching {
                        FontFamily(android.graphics.Typeface.createFromFile(path))
                    }.getOrDefault(FontFamily.Serif)
                } else FontFamily.Serif
            }
        }
    }

/**
 * 左右翻页模式（真实分页，以 charOffset 为锚点：改字号/行距后仍停留在上次阅读的那句话）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PagedTextReaderView(
    chapter: BookChapter,
    chapterIndex: Int,
    totalChapters: Int,
    currentCharOffset: Int,
    jumpRequestId: Long,
    settings: ReaderSettings,
    colors: ReaderColors,
    progressPercent: Float,
    ttsState: TtsPlaybackState,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    onPositionChanged: (chapterIndex: Int, charOffset: Int) -> Unit,
    onRequestChapterSwitch: (newChapterIndex: Int, targetCharOffset: Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val fontFamily = rememberReaderFontFamily(settings)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        val horizPad = settings.horizontalMarginDp.dp
        val vertPad = settings.verticalMarginDp.dp
        val contentWidthDp = (maxWidth.value - settings.horizontalMarginDp * 2f).coerceAtLeast(160f)
        val contentHeightDp = (maxHeight.value - settings.verticalMarginDp * 2f - 42f).coerceAtLeast(220f)

        val pages = remember(
            chapter.index,
            contentWidthDp.toInt(),
            contentHeightDp.toInt(),
            settings.fontSizeSp,
            settings.lineHeightMultiplier,
            settings.paragraphSpacingDp
        ) {
            TextPaginator.paginateChapter(
                chapter = chapter,
                contentWidthDp = contentWidthDp,
                contentHeightDp = contentHeightDp,
                fontSizeSp = settings.fontSizeSp,
                lineHeightMultiplier = settings.lineHeightMultiplier,
                paragraphSpacingDp = settings.paragraphSpacingDp
            )
        }

        val initialPage = remember(chapter.index, pages.size, jumpRequestId) {
            TextPaginator.findPageForOffset(pages, currentCharOffset)
        }
        val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { pages.size })

        // 当外部跳转或字号变化重新分页时，锚定回 currentCharOffset 所在页
        LaunchedEffect(jumpRequestId, pages) {
            val target = TextPaginator.findPageForOffset(pages, currentCharOffset)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
        }

        // 上报当前页首字符偏移用于阅读进度记忆
        LaunchedEffect(pagerState, pages) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { pageIdx ->
                    val slice = pages.getOrNull(pageIdx) ?: return@collect
                    onPositionChanged(chapterIndex, slice.charStart)
                }
        }

        // 朗读时自动翻到正在朗读的句子页
        val activeTtsOffset = if (ttsState.isPlaying && ttsState.chapterIndex == chapterIndex) {
            ttsState.currentCharOffset
        } else -1
        LaunchedEffect(activeTtsOffset) {
            if (activeTtsOffset >= 0) {
                val target = TextPaginator.findPageForOffset(pages, activeTtsOffset)
                if (target != pagerState.currentPage) {
                    pagerState.animateScrollToPage(target)
                }
            }
        }

        fun goNext() {
            if (pagerState.currentPage < pages.lastIndex) {
                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            } else if (chapterIndex < totalChapters - 1) {
                onRequestChapterSwitch(chapterIndex + 1, 0)
            }
        }

        fun goPrev() {
            if (pagerState.currentPage > 0) {
                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
            } else if (chapterIndex > 0) {
                onRequestChapterSwitch(chapterIndex - 1, Int.MAX_VALUE)
            }
        }

        LaunchedEffect(autoTurnNextPageEvent, pages.size, chapterIndex) {
            autoTurnNextPageEvent.collect { goNext() }
        }

        LaunchedEffect(volumePageEvent, pages.size, chapterIndex) {
            volumePageEvent.collect { dir ->
                if (dir > 0) goNext() else goPrev()
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(chapterIndex, pages.size) {
                    detectTapGestures { offset ->
                        val ratio = offset.x / size.width.coerceAtLeast(1)
                        when {
                            ratio < 0.30f -> goPrev()
                            ratio > 0.70f -> goNext()
                            else -> onCenterTap()
                        }
                    }
                }
        ) { pageIdx ->
            val slice = pages[pageIdx]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizPad, vertical = vertPad)
            ) {
                // 页眉：章节标题
                Text(
                    text = chapter.title,
                    fontSize = 11.sp,
                    color = colors.secondaryText.copy(alpha = 0.75f),
                    maxLines = 1
                )
                Spacer(Modifier.height(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    if (slice.isChapterStart && !slice.chapterHeading.isNullOrBlank()) {
                        Text(
                            text = slice.chapterHeading,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = (settings.fontSizeSp + 4f).sp,
                            lineHeight = (settings.fontSizeSp * 1.45f).sp,
                            color = colors.text
                        )
                        Spacer(Modifier.height(14.dp))
                    }

                    val highlightSentence = if (ttsState.isActive && ttsState.chapterIndex == chapterIndex) {
                        ttsState.currentSentenceText
                    } else ""

                    val paragraphs = slice.text.split('\n')
                    paragraphs.forEach { para ->
                        if (para.isNotBlank()) {
                            val displayPara = if (settings.firstLineIndent && !para.startsWith("　") && !para.startsWith("─")) {
                                "　　$para"
                            } else para
                            val annotated = buildHighlightedText(
                                text = displayPara,
                                highlight = highlightSentence,
                                highlightBg = colors.accent.copy(alpha = 0.24f)
                            )
                            Text(
                                text = annotated,
                                style = TextStyle(
                                    fontFamily = fontFamily,
                                    fontSize = settings.fontSizeSp.sp,
                                    lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                                    color = colors.text
                                )
                            )
                            Spacer(Modifier.height(settings.paragraphSpacingDp.dp))
                        }
                    }
                }

                // 页脚：本页与全书进度
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${pageIdx + 1} / ${pages.size}",
                        fontSize = 11.sp,
                        color = colors.secondaryText.copy(alpha = 0.75f)
                    )
                    Text(
                        text = Formatters.formatPercent(progressPercent),
                        fontSize = 11.sp,
                        color = colors.secondaryText.copy(alpha = 0.75f)
                    )
                }
            }
        }
    }
}

/**
 * 上下滚动模式（支持平滑自动滚屏、精准块/字符偏移记忆与朗读高亮跟随）。
 */
@Composable
fun ScrollTextReaderView(
    chapter: BookChapter,
    chapterIndex: Int,
    totalChapters: Int,
    jumpRequestId: Long,
    jumpTargetCharOffset: Int,
    jumpTargetScrollOffset: Int,
    settings: ReaderSettings,
    colors: ReaderColors,
    isAutoTurnRunning: Boolean,
    ttsState: TtsPlaybackState,
    volumePageEvent: SharedFlow<Int>,
    onPositionChanged: (chapterIndex: Int, charOffset: Int, scrollOffset: Int) -> Unit,
    onRequestChapterSwitch: (newChapterIndex: Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val fontFamily = rememberReaderFontFamily(settings)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 恢复上次阅读块位置
    LaunchedEffect(chapter.index, jumpRequestId) {
        val blocks = chapter.blocks
        if (blocks.isEmpty()) return@LaunchedEffect
        val targetBlockIdx = blocks.indexOfLast { it.charStart <= jumpTargetCharOffset }
            .coerceAtLeast(0)
        listState.scrollToItem(targetBlockIdx + 1, jumpTargetScrollOffset.coerceAtLeast(0))
    }

    // 实时记忆当前滚动位置（转为精确 charOffset + scrollOffset）
    LaunchedEffect(listState, chapter.index) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collect { (itemIdx, pixelOffset) ->
                val blockIdx = (itemIdx - 1).coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0))
                val charStart = chapter.blocks.getOrNull(blockIdx)?.charStart ?: 0
                onPositionChanged(chapterIndex, charStart, pixelOffset)
            }
    }

    // 平滑自动滚屏
    LaunchedEffect(isAutoTurnRunning, settings.autoTurnMode, settings.autoScrollSpeedPxPerSec) {
        if (isAutoTurnRunning && settings.autoTurnMode == AutoTurnMode.SMOOTH_SCROLL) {
            val frameMs = 16L
            while (true) {
                val delta = settings.autoScrollSpeedPxPerSec * (frameMs / 1000f)
                val scrolled = listState.scrollBy(delta)
                if (scrolled == 0f && !listState.canScrollForward) {
                    if (chapterIndex < totalChapters - 1) {
                        onRequestChapterSwitch(chapterIndex + 1)
                    }
                    break
                }
                delay(frameMs)
            }
        }
    }

    // 音量键翻屏
    LaunchedEffect(volumePageEvent) {
        volumePageEvent.collect { dir ->
            val distance = (listState.layoutInfo.viewportSize.height * 0.85f).coerceAtLeast(300f)
            scope.launch {
                listState.scrollBy(if (dir > 0) distance else -distance)
            }
        }
    }

    // TTS 朗读自动滚到正在念的那一段
    LaunchedEffect(ttsState.currentCharOffset, ttsState.isPlaying) {
        if (ttsState.isPlaying && ttsState.chapterIndex == chapterIndex && chapter.blocks.isNotEmpty()) {
            val blockIdx = chapter.blocks.indexOfLast { it.charStart <= ttsState.currentCharOffset }
                .coerceAtLeast(0)
            listState.animateScrollToItem(blockIdx + 1)
        }
    }

    val highlightSentence = if (ttsState.isActive && ttsState.chapterIndex == chapterIndex) {
        ttsState.currentSentenceText
    } else ""

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val ratio = offset.y / size.height.coerceAtLeast(1)
                    if (ratio in 0.25f..0.75f) onCenterTap()
                }
            }
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                horizontal = settings.horizontalMarginDp.dp,
                vertical = settings.verticalMarginDp.dp
            ),
            verticalArrangement = Arrangement.spacedBy(settings.paragraphSpacingDp.dp)
        ) {
            item(key = "chapter_header_${chapter.index}") {
                Text(
                    text = chapter.title,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = (settings.fontSizeSp + 5f).sp,
                    lineHeight = (settings.fontSizeSp * 1.45f).sp,
                    color = colors.text,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            itemsIndexed(chapter.blocks, key = { idx, b -> "${chapter.index}_${idx}_${b.charStart}" }) { _, block ->
                when (block) {
                    is ContentBlock.Heading -> Text(
                        text = block.text,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = (settings.fontSizeSp + (4 - block.level).coerceAtLeast(1)).sp,
                        lineHeight = (settings.fontSizeSp * 1.45f).sp,
                        color = colors.text,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    is ContentBlock.Divider -> HorizontalDivider(
                        color = colors.secondaryText.copy(alpha = 0.28f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    is ContentBlock.Paragraph -> {
                        val display = if (settings.firstLineIndent && !block.isCode && !block.isCentered && !block.isQuote) {
                            "　　${block.text}"
                        } else block.text
                        val annotated = buildHighlightedText(
                            text = display,
                            highlight = highlightSentence,
                            highlightBg = colors.accent.copy(alpha = 0.24f)
                        )
                        val baseModifier = if (block.isQuote || block.isCode) {
                            Modifier
                                .fillMaxWidth()
                                .background(colors.surface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        } else Modifier.fillMaxWidth()
                        Text(
                            text = annotated,
                            modifier = baseModifier,
                            style = TextStyle(
                                fontFamily = if (block.isCode) FontFamily.Monospace else fontFamily,
                                fontSize = (if (block.isCode) (settings.fontSizeSp - 2f).coerceAtLeast(12f) else settings.fontSizeSp).sp,
                                lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                                fontWeight = if (block.isBold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (block.isItalic || block.isQuote) FontStyle.Italic else FontStyle.Normal,
                                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                                color = if (block.isQuote) colors.secondaryText else colors.text
                            )
                        )
                    }
                }
            }

            item(key = "chapter_footer_${chapter.index}") {
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (chapterIndex > 0) {
                        TextButton(onClick = { onRequestChapterSwitch(chapterIndex - 1) }) {
                            Text("上一章", color = colors.accent)
                        }
                    } else Spacer(Modifier.height(1.dp))
                    if (chapterIndex < totalChapters - 1) {
                        TextButton(onClick = { onRequestChapterSwitch(chapterIndex + 1) }) {
                            Text("下一章", color = colors.accent)
                        }
                    } else {
                        Text("已至全书末尾", fontSize = 12.sp, color = colors.secondaryText)
                    }
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

private fun buildHighlightedText(
    text: String,
    highlight: String,
    highlightBg: Color
) = buildAnnotatedString {
    val cleanQuery = highlight.trim().take(24)
    if (cleanQuery.length < 2) {
        append(text)
        return@buildAnnotatedString
    }
    val idx = text.indexOf(cleanQuery)
    if (idx < 0) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, idx))
    withStyle(SpanStyle(background = highlightBg)) {
        append(text.substring(idx, text.length.coerceAtMost(idx + highlight.length)))
    }
    val end = idx + highlight.length
    if (end < text.length) append(text.substring(end))
}
