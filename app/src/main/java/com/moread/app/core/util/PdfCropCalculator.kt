package com.moread.app.core.util

/** 裁切后的像素矩形（right / bottom 为开区间） */
data class CropBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/**
 * 纯 Kotlin PDF 白边智能检测工具。
 * 在保持原始横纵比的前提下，剔除教材/扫描 PDF 四周多余的空白页边距，显著放大正文与图表。
 */
object PdfCropCalculator {

    /**
     * 基于 ARGB 像素数组计算有效内容包围盒。
     * @param pixels ARGB_8888 像素数组（长度 = width * height）
     * @param whiteThreshold 判定为非空白墨迹的亮度阈值（0..255，低于该值视作有效像素）
     * @param stride 采样步长，加快大分辨率页面检测速度
     * @param paddingXRatio 左右保留的安全留白比例（相对于原宽）
     * @param paddingYRatio 上下保留的安全留白比例（相对于原高）
     */
    fun detectContentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        whiteThreshold: Int = 238,
        stride: Int = 4,
        paddingXRatio: Float = 0.018f,
        paddingYRatio: Float = 0.014f
    ): CropBounds {
        val full = CropBounds(0, 0, width, height)
        if (width < 40 || height < 40 || pixels.size < width * height) return full

        val step = stride.coerceAtLeast(1)
        val sampledW = (width + step - 1) / step
        val sampledH = (height + step - 1) / step
        val rowInk = IntArray(sampledH)
        val colInk = IntArray(sampledW)

        var sy = 0
        var y = 0
        while (y < height) {
            val rowStart = y * width
            var sx = 0
            var x = 0
            while (x < width) {
                val color = pixels[rowStart + x]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                val lum = (r * 299 + g * 587 + b * 114) / 1000
                if (lum < whiteThreshold) {
                    rowInk[sy]++
                    colInk[sx]++
                }
                x += step
                sx++
            }
            y += step
            sy++
        }

        // 每行/列至少 2 个采样墨迹点，过滤偶发扫描噪点或 1px 脏边框
        val minRowHits = 2
        val minColHits = 2

        val firstRow = rowInk.indexOfFirst { it >= minRowHits }
        val lastRow = rowInk.indexOfLast { it >= minRowHits }
        val firstCol = colInk.indexOfFirst { it >= minColHits }
        val lastCol = colInk.indexOfLast { it >= minColHits }

        if (firstRow < 0 || lastRow < 0 || firstCol < 0 || lastCol < 0) return full

        val padX = (width * paddingXRatio).toInt().coerceAtLeast(6)
        val padY = (height * paddingYRatio).toInt().coerceAtLeast(6)

        var left = (firstCol * step - padX).coerceIn(0, width - 1)
        var right = ((lastCol + 1) * step + padX).coerceIn(left + 1, width)
        var top = (firstRow * step - padY).coerceIn(0, height - 1)
        var bottom = ((lastRow + 1) * step + padY).coerceIn(top + 1, height)

        // 安全保护：避免章节封面/空白页只剩一个页码时过度放大
        if ((right - left) < width * 0.45f) {
            left = (width * 0.12f).toInt()
            right = (width * 0.88f).toInt()
        }
        if ((bottom - top) < height * 0.30f) {
            top = (height * 0.08f).toInt()
            bottom = (height * 0.92f).toInt()
        }

        return CropBounds(left, top, right, bottom)
    }
}
