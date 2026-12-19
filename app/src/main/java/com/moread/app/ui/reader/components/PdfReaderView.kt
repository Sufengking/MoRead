package com.moread.app.ui.reader.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.AutoTurnMode
import com.moread.app.core.model.PdfViewMode
import com.moread.app.core.model.ReaderSettings
import com.moread.app.core.util.PdfCropCalculator
import com.moread.app.ui.theme.ReaderColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 增强型原生 Android PdfRenderer 阅读视图：
 * 1. 连续滚动铺满模式（默认）：页面按原始比例自适应铺满屏幕宽度并无缝衔接，彻底消除上下大面积留白；
 * 2. 单页翻页模式：经典左右翻页；
 * 3. 智能自动裁白边：保持原始横纵比不拉伸，剔除教材/扫描 PDF 多余页边距，字号与图表显著放大；
 * 4. 主题纸色融合：浅色主题将刺眼白底融合为宣纸/豆绿，深色主题自动柔和反色护眼；
 * 5. 双指捏合缩放与双击放大，且精确记忆页码与页内滚动位置。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfReaderView(
    filePath: String,
    pageCount: Int,
    currentPage: Int,
    currentScrollOffset: Int,
    jumpRequestId: Long,
    settings: ReaderSettings,
    colors: ReaderColors,
    isAutoTurnRunning: Boolean,
    hidePageBadge: Boolean,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    onPositionChanged: (pageIndex: Int, scrollOffset: Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val safeCount = pageCount.coerceAtLeast(1)
    val density = LocalDensity.current
    val screenConfig = LocalConfiguration.current
    val targetRenderWidth = with(density) {
        maxOf(screenConfig.screenWidthDp, screenConfig.screenHeightDp / 2).dp.toPx().toInt()
    }.coerceIn(1080, 2200)
    val renderMutex = remember { Mutex() }

    val holder = remember(filePath) {
        runCatching {
            val pfd = ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            pfd to renderer
        }.getOrNull()
    }
    val bitmapCache = remember(filePath) {
        object : LruCache<String, Bitmap>(8) {}
    }

    DisposableEffect(holder) {
        onDispose {
            runCatching { holder?.second?.close() }
            runCatching { holder?.first?.close() }
            bitmapCache.evictAll()
        }
    }

    val pdfColorFilter = remember(settings.pdfMatchThemeBg, colors) {
        if (!settings.pdfMatchThemeBg) null else buildPdfThemeColorFilter(colors)
    }

    if (holder == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.background),
            contentAlignment = Alignment.Center
        ) {
            Text("PDF 渲染器初始化失败", color = colors.secondaryText)
        }
        return
    }

    suspend fun renderPdfPage(pageIdx: Int, autoCrop: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "${pageIdx}_${autoCrop}_$targetRenderWidth"
        bitmapCache.get(cacheKey)?.let { return@withContext it }
        renderMutex.withLock {
            bitmapCache.get(cacheKey)?.let { return@withLock it }
            runCatching {
                holder.second.openPage(pageIdx).use { page ->
                    val width = if (autoCrop) {
                        (targetRenderWidth * 1.25f).toInt().coerceAtMost(2400)
                    } else {
                        targetRenderWidth
                    }
                    val ratio = width.toFloat() / page.width.coerceAtLeast(1)
                    val height = (page.height * ratio).toInt().coerceIn(200, 3800)
                    val rawBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    rawBmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val finalBmp = if (autoCrop) {
                        cropWhiteMargins(rawBmp)
                    } else {
                        rawBmp
                    }
                    bitmapCache.put(cacheKey, finalBmp)
                    finalBmp
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (settings.pdfMatchThemeBg) colors.background else Color(0xFFE8E6E1))
    ) {
        if (settings.pdfViewMode == PdfViewMode.CONTINUOUS_SCROLL) {
            ContinuousPdfScrollContent(
                safeCount = safeCount,
                currentPage = currentPage,
                currentScrollOffset = currentScrollOffset,
                jumpRequestId = jumpRequestId,
                autoCrop = settings.pdfAutoCrop,
                colorFilter = pdfColorFilter,
                colors = colors,
                isAutoTurnRunning = isAutoTurnRunning,
                autoTurnMode = settings.autoTurnMode,
                autoScrollSpeed = settings.autoScrollSpeedPxPerSec,
                autoTurnNextPageEvent = autoTurnNextPageEvent,
                volumePageEvent = volumePageEvent,
                renderPage = { idx, crop -> renderPdfPage(idx, crop) },
                onPositionChanged = onPositionChanged,
                onCenterTap = onCenterTap
            )
        } else {
            SinglePagePdfContent(
                safeCount = safeCount,
                currentPage = currentPage,
                jumpRequestId = jumpRequestId,
                autoCrop = settings.pdfAutoCrop,
                colorFilter = pdfColorFilter,
                autoTurnNextPageEvent = autoTurnNextPageEvent,
                volumePageEvent = volumePageEvent,
                renderPage = { idx, crop -> renderPdfPage(idx, crop) },
                onPageChanged = { pageIdx -> onPositionChanged(pageIdx, 0) },
                onCenterTap = onCenterTap
            )
        }

        if (!hidePageBadge) {
            Text(
                text = "${currentPage.coerceIn(0, safeCount - 1) + 1} / $safeCount",
                fontSize = 11.sp,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 10.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun ContinuousPdfScrollContent(
    safeCount: Int,
    currentPage: Int,
    currentScrollOffset: Int,
    jumpRequestId: Long,
    autoCrop: Boolean,
    colorFilter: ColorFilter?,
    colors: ReaderColors,
    isAutoTurnRunning: Boolean,
    autoTurnMode: AutoTurnMode,
    autoScrollSpeed: Float,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    renderPage: suspend (Int, Boolean) -> Bitmap?,
    onPositionChanged: (Int, Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = currentPage.coerceIn(0, safeCount - 1),
        initialFirstVisibleItemScrollOffset = currentScrollOffset.coerceAtLeast(0)
    )
    val scope = rememberCoroutineScope()

    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
        scale = nextScale
        panOffset = if (nextScale > 1.02f) {
            Offset(panOffset.x + panChange.x, panOffset.y + panChange.y)
        } else {
            Offset.Zero
        }
    }

    LaunchedEffect(jumpRequestId) {
        val targetPage = currentPage.coerceIn(0, safeCount - 1)
        val targetScroll = currentScrollOffset.coerceAtLeast(0)
        if (listState.firstVisibleItemIndex != targetPage || listState.firstVisibleItemScrollOffset != targetScroll) {
            listState.scrollToItem(targetPage, targetScroll)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (pageIdx, offsetPx) ->
                onPositionChanged(pageIdx, offsetPx)
            }
    }

    // 定时翻页：每次滚动大约 88% 视口高度
    LaunchedEffect(autoTurnNextPageEvent) {
        autoTurnNextPageEvent.collect {
            val step = (listState.layoutInfo.viewportSize.height * 0.88f).coerceAtLeast(280f)
            listState.animateScrollBy(step)
        }
    }

    // 平滑自动滚屏
    LaunchedEffect(isAutoTurnRunning, autoTurnMode, autoScrollSpeed) {
        if (isAutoTurnRunning && autoTurnMode == AutoTurnMode.SMOOTH_SCROLL) {
            val frameMs = 16L
            while (true) {
                val delta = autoScrollSpeed * (frameMs / 1000f)
                val scrolled = listState.scrollBy(delta)
                if (scrolled == 0f && !listState.canScrollForward) break
                delay(frameMs)
            }
        }
    }

    LaunchedEffect(volumePageEvent) {
        volumePageEvent.collect { dir ->
            val step = (listState.layoutInfo.viewportSize.height * 0.86f).coerceAtLeast(280f)
            scope.launch {
                listState.animateScrollBy(if (dir > 0) step else -step)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .transformable(state = transformState, canPan = { scale > 1.02f })
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.15f) {
                            scale = 1f
                            panOffset = Offset.Zero
                        } else {
                            scale = 1.85f
                        }
                    },
                    onTap = { tap ->
                        val yRatio = tap.y / size.height.coerceAtLeast(1)
                        val step = (listState.layoutInfo.viewportSize.height * 0.85f).coerceAtLeast(260f)
                        when {
                            scale <= 1.05f && yRatio < 0.22f -> scope.launch { listState.animateScrollBy(-step) }
                            scale <= 1.05f && yRatio > 0.78f -> scope.launch { listState.animateScrollBy(step) }
                            else -> onCenterTap()
                        }
                    }
                )
            }
    ) {
        LazyColumn(
            state = listState,
            userScrollEnabled = scale <= 1.05f,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        ) {
            items(count = safeCount, key = { it }) { pageIdx ->
                var bitmap by remember(pageIdx, autoCrop) { mutableStateOf<Bitmap?>(null) }

                LaunchedEffect(pageIdx, autoCrop) {
                    bitmap = renderPage(pageIdx, autoCrop)
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val bmp = bitmap
                    if (bmp != null) {
                        val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "PDF 第 ${pageIdx + 1} 页",
                            contentScale = ContentScale.FillWidth,
                            colorFilter = colorFilter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect.coerceIn(0.35f, 3.0f))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(420.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.accent)
                        }
                    }
                    // 页间细分隔线，不产生大段空白
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.secondaryText.copy(alpha = 0.22f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SinglePagePdfContent(
    safeCount: Int,
    currentPage: Int,
    jumpRequestId: Long,
    autoCrop: Boolean,
    colorFilter: ColorFilter?,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    renderPage: suspend (Int, Boolean) -> Bitmap?,
    onPageChanged: (Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, safeCount - 1), pageCount = { safeCount })
    val scope = rememberCoroutineScope()

    LaunchedEffect(jumpRequestId) {
        val target = currentPage.coerceIn(0, safeCount - 1)
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { onPageChanged(it) }
    }

    LaunchedEffect(autoTurnNextPageEvent) {
        autoTurnNextPageEvent.collect {
            if (pagerState.currentPage < safeCount - 1) {
                pagerState.animateScrollToPage(pagerState.currentPage + 1)
            }
        }
    }

    LaunchedEffect(volumePageEvent) {
        volumePageEvent.collect { dir ->
            val target = (pagerState.currentPage + dir).coerceIn(0, safeCount - 1)
            scope.launch { pagerState.animateScrollToPage(target) }
        }
    }

    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { pageIdx ->
        var bitmap by remember(pageIdx, autoCrop) { mutableStateOf<Bitmap?>(null) }
        var scale by remember(pageIdx) { mutableFloatStateOf(1f) }
        var offset by remember(pageIdx) { mutableStateOf(Offset.Zero) }
        val transformState = rememberTransformableState { zoomChange, panChange, _ ->
            scale = (scale * zoomChange).coerceIn(1f, 4f)
            offset = if (scale > 1.02f) offset + panChange else Offset.Zero
        }

        LaunchedEffect(pageIdx, autoCrop) {
            bitmap = renderPage(pageIdx, autoCrop)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .transformable(state = transformState, canPan = { scale > 1.02f })
                .pointerInput(pageIdx) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.0f
                            }
                        },
                        onTap = { tap ->
                            val r = tap.x / size.width.coerceAtLeast(1)
                            when {
                                scale <= 1.05f && r < 0.25f && pagerState.currentPage > 0 ->
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                scale <= 1.05f && r > 0.75f && pagerState.currentPage < safeCount - 1 ->
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                else -> onCenterTap()
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF 第 ${pageIdx + 1} 页",
                    contentScale = ContentScale.Fit,
                    colorFilter = colorFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            } else {
                CircularProgressIndicator()
            }
        }
    }
}

private fun cropWhiteMargins(raw: Bitmap): Bitmap {
    val w = raw.width
    val h = raw.height
    val pixels = IntArray(w * h)
    raw.getPixels(pixels, 0, w, 0, 0, w, h)
    val bounds = PdfCropCalculator.detectContentBounds(pixels, w, h)
    val trimmedX = bounds.left > 4 || bounds.right < w - 4
    val trimmedY = bounds.top > 4 || bounds.bottom < h - 4
    if (!trimmedX && !trimmedY) return raw
    return runCatching {
        val cropped = Bitmap.createBitmap(raw, bounds.left, bounds.top, bounds.width, bounds.height)
        if (cropped !== raw) raw.recycle()
        cropped
    }.getOrDefault(raw)
}

/** 将 PDF 白底融合至当前阅读主题背景色；深色主题自动柔和反色 */
private fun buildPdfThemeColorFilter(colors: ReaderColors): ColorFilter {
    val bgR = colors.background.red
    val bgG = colors.background.green
    val bgB = colors.background.blue
    return if (!colors.isDark) {
        // 浅色护眼纸张融合：纯白 -> 主题背景色，黑字保持深黑清晰
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    bgR, 0f, 0f, 0f, 0f,
                    0f, bgG, 0f, 0f, 0f,
                    0f, 0f, bgB, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    } else {
        // 深色主题线性映射：0(黑字) -> text，1(白底) -> background
        val txR = colors.text.red
        val txG = colors.text.green
        val txB = colors.text.blue
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    bgR - txR, 0f, 0f, 0f, txR * 255f,
                    0f, bgG - txG, 0f, 0f, txG * 255f,
                    0f, 0f, bgB - txB, 0f, txB * 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
}
