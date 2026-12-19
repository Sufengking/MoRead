package com.moread.app

import com.moread.app.core.util.PdfCropCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCropCalculatorTest {

    @Test
    fun cropsWideWhiteMarginsWhileKeepingContent() {
        val w = 200
        val h = 300
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF101010.toInt()
        val pixels = IntArray(w * h) { white }

        // 模拟中间区域的正文与电路图（四周各有较大白边）
        for (y in 60 until 230) {
            for (x in 30 until 170) {
                if (y % 8 == 0 && x % 4 == 0) {
                    pixels[y * w + x] = black
                }
            }
        }
        // 在左上角放 1 个孤立噪点，不应破坏裁边
        pixels[4 * w + 4] = black

        val bounds = PdfCropCalculator.detectContentBounds(pixels, w, h, stride = 2)
        assertTrue("left should be cropped past white margin, got ${bounds.left}", bounds.left in 18..34)
        assertTrue("right should be cropped before white edge, got ${bounds.right}", bounds.right in 168..182)
        assertTrue("top should be cropped past white margin, got ${bounds.top}", bounds.top in 48..64)
        assertTrue("bottom should be cropped before white edge, got ${bounds.bottom}", bounds.bottom in 226..242)
    }

    @Test
    fun blankPageFallsBackToFullBounds() {
        val w = 120
        val h = 160
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        val bounds = PdfCropCalculator.detectContentBounds(pixels, w, h)
        assertEquals(0, bounds.left)
        assertEquals(0, bounds.top)
        assertEquals(w, bounds.right)
        assertEquals(h, bounds.bottom)
    }
}
