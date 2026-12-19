package com.moread.app.ui.reader.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 原生 Android PdfRenderer PDF 阅读视图：
 * - 高清按屏幕 DPI 渲染，LRU 缓存最近页码
 * - 双指缩放与拖拽平移，双击重置/放大
 * - 精准页码进度记忆与自动翻页联动
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfReaderView(
    filePath: String,
    pageCount: Int,
    currentPage: Int,
    jumpRequestId: Long,
    backgroundColor: Color,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    onPageChanged: (Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val safeCount = pageCount.coerceAtLeast(1)
    val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, safeCount - 1), pageCount = { safeCount })
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx().toInt() }.coerceAtLeast(720)
    val renderMutex = remember { Mutex() }

    val holder = remember(filePath) {
        runCatching {
            val pfd = ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            pfd to renderer
        }.getOrNull()
    }
    val bitmapCache = remember(filePath) {
        object : LruCache<Int, Bitmap>(6) {}
    }

    DisposableEffect(holder) {
        onDispose {
            runCatching { holder?.second?.close() }
            runCatching { holder?.first?.close() }
            bitmapCache.evictAll()
        }
    }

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

    if (holder == null) {
        Box(Modifier.fillMaxSize().background(backgroundColor), contentAlignment = Alignment.Center) {
            Text("PDF 渲染器初始化失败", color = Color.Gray)
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(backgroundColor)) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { pageIdx ->
            var bitmap by remember(pageIdx, filePath) { mutableStateOf(bitmapCache.get(pageIdx)) }
            var scale by remember(pageIdx) { mutableFloatStateOf(1f) }
            var offset by remember(pageIdx) { mutableStateOf(Offset.Zero) }
            val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                scale = (scale * zoomChange).coerceIn(1f, 4f)
                if (scale > 1f) offset += panChange else offset = Offset.Zero
            }

            LaunchedEffect(pageIdx, filePath) {
                if (bitmap != null) return@LaunchedEffect
                val rendered = withContext(Dispatchers.IO) {
                    renderMutex.withLock {
                        bitmapCache.get(pageIdx)?.let { return@withLock it }
                        runCatching {
                            holder.second.openPage(pageIdx).use { page ->
                                val width = screenWidthPx.coerceAtMost(1800)
                                val ratio = width.toFloat() / page.width.coerceAtLeast(1)
                                val height = (page.height * ratio).toInt().coerceIn(200, 3200)
                                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bitmapCache.put(pageIdx, bmp)
                                bmp
                            }
                        }.getOrNull()
                    }
                }
                bitmap = rendered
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
                                } else scale = 2.2f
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

        Text(
            text = "${pagerState.currentPage + 1} / $safeCount",
            fontSize = 11.sp,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .background(Color.Black.copy(alpha = 0.55f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
