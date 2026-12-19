package com.moread.app.ui.reader.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moread.app.core.model.ComicDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CBZ / CBR 漫画阅读视图：
 * - 支持从左到右、从右到左（日漫）与条漫垂直滚动
 * - inSampleSize 自动降采样 + LRU 内存缓存防 OOM
 * - 精准页码进度记忆
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComicReaderView(
    entries: List<String>,
    currentPage: Int,
    jumpRequestId: Long,
    direction: ComicDirection,
    autoTurnNextPageEvent: SharedFlow<Unit>,
    volumePageEvent: SharedFlow<Int>,
    loadBytes: (entryName: String) -> ByteArray?,
    onPageChanged: (Int) -> Unit,
    onCenterTap: () -> Unit
) {
    val safeCount = entries.size.coerceAtLeast(1)
    val cache = remember(entries) { object : LruCache<Int, Bitmap>(8) {} }

    DisposableEffect(cache) {
        onDispose { cache.evictAll() }
    }

    suspend fun decodePage(index: Int): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(index)?.let { return@withContext it }
        val entry = entries.getOrNull(index) ?: return@withContext null
        val bytes = loadBytes(entry) ?: return@withContext null
        val bmp = decodeSampledBitmap(bytes, maxWidth = 1440, maxHeight = 2600) ?: return@withContext null
        cache.put(index, bmp)
        bmp
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF101113))) {
        if (direction == ComicDirection.VERTICAL) {
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage.coerceIn(0, safeCount - 1))
            LaunchedEffect(jumpRequestId) {
                listState.scrollToItem(currentPage.coerceIn(0, safeCount - 1))
            }
            LaunchedEffect(listState) {
                snapshotFlow { listState.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .collect { onPageChanged(it) }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { onCenterTap() } }
            ) {
                itemsIndexed(entries, key = { idx, name -> "${idx}_$name" }) { idx, _ ->
                    var bmp by remember(idx) { mutableStateOf(cache.get(idx)) }
                    LaunchedEffect(idx) { if (bmp == null) bmp = decodePage(idx) }
                    val image = bmp
                    if (image != null) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = "第 ${idx + 1} 页",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        } else {
            val isRtl = direction == ComicDirection.RIGHT_TO_LEFT
            val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, safeCount - 1), pageCount = { safeCount })
            val scope = rememberCoroutineScope()

            LaunchedEffect(jumpRequestId) {
                val target = currentPage.coerceIn(0, safeCount - 1)
                if (pagerState.currentPage != target) pagerState.scrollToPage(target)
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

            HorizontalPager(
                state = pagerState,
                reverseLayout = isRtl,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isRtl) {
                        detectTapGestures { tap ->
                            val r = tap.x / size.width.coerceAtLeast(1)
                            when {
                                r < 0.28f -> {
                                    val target = if (isRtl) pagerState.currentPage + 1 else pagerState.currentPage - 1
                                    if (target in 0 until safeCount) scope.launch { pagerState.animateScrollToPage(target) }
                                }
                                r > 0.72f -> {
                                    val target = if (isRtl) pagerState.currentPage - 1 else pagerState.currentPage + 1
                                    if (target in 0 until safeCount) scope.launch { pagerState.animateScrollToPage(target) }
                                }
                                else -> onCenterTap()
                            }
                        }
                    }
            ) { pageIdx ->
                var bmp by remember(pageIdx) { mutableStateOf(cache.get(pageIdx)) }
                LaunchedEffect(pageIdx) { if (bmp == null) bmp = decodePage(pageIdx) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val image = bmp
                    if (image != null) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = "第 ${pageIdx + 1} 页",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                }
            }
        }

        Text(
            text = "${currentPage + 1} / $safeCount",
            fontSize = 11.sp,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun decodeSampledBitmap(bytes: ByteArray, maxWidth: Int, maxHeight: Int): Bitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    var sample = 1
    while (opts.outWidth / sample > maxWidth || opts.outHeight / sample > maxHeight) {
        sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
}.getOrNull()
