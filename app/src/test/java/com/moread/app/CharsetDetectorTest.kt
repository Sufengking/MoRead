package com.moread.app

import com.moread.app.core.util.CharsetDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class CharsetDetectorTest {

    @Test
    fun detectsUtf8WithBom() {
        val raw = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "第一章 墨阅测试".toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(raw))
        assertEquals("第一章 墨阅测试", CharsetDetector.decode(raw))
    }

    @Test
    fun detectsGb18030ChineseNovel() {
        val sample = "第一章 江湖夜雨十年灯。这是一个用于测试简体中文编码识别的长段落，包含我们常用的汉字和标点符号。".repeat(3)
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))
        val decoded = CharsetDetector.decode(gbBytes)
        assertTrue(decoded.contains("江湖夜雨十年灯"))
    }

    @Test
    fun detectsUtf16LeBom() {
        val sample = "Hello 墨阅"
        val raw = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, CharsetDetector.detect(raw))
        assertEquals(sample, CharsetDetector.decode(raw))
    }

    @Test
    fun detectsHtmlMetaCharset() {
        val html = "<html><head><meta charset=\"gbk\"></head><body>中文测试</body></html>"
        val bytes = html.toByteArray(Charset.forName("GB18030"))
        assertEquals(Charset.forName("GB18030"), CharsetDetector.detect(bytes))
    }
}
