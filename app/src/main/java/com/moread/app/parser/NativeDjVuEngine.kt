package com.moread.app.parser

import android.graphics.Bitmap

/**
 * 可选的 DjVuLibre 原生 NDK 渲染桥接接口。
 * 若开发者按 app/src/main/cpp/README_DJVU_NDK.md 编译了 libmoread_djvu.so，
 * 这里会自动启用 IW44 / JB2 扫描图像页面的光栅化渲染。
 */
object NativeDjVuEngine {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("moread_djvu")
        true
    }.getOrDefault(false)

    external fun nativeOpen(path: String): Long
    external fun nativeGetPageCount(handle: Long): Int
    external fun nativeGetPageText(handle: Long, pageIndex: Int): String?
    external fun nativeRenderPage(handle: Long, pageIndex: Int, bitmap: Bitmap): Boolean
    external fun nativeClose(handle: Long)
}
