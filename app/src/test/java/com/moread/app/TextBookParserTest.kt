package com.moread.app

import com.moread.app.parser.TextBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TextBookParserTest {

    @Test
    fun splitsChineseChaptersCorrectly() {
        val temp = File.createTempFile("sample_novel", ".txt")
        try {
            temp.writeText(
                """
                作者：墨阅测试者

                序章 初遇
                这是序章内容。

                第一章 春风拂面
                第一段内容。
                第二段内容。

                第二章 山雨欲来
                第三段内容。
                """.trimIndent()
            )
            val parsed = TextBookParser().parse(temp, "测试小说")
            assertEquals("墨阅测试者", parsed.author)
            assertTrue(parsed.chapters.size >= 3)
            assertTrue(parsed.chapters.any { it.title.contains("第一章") })
            assertTrue(parsed.chapters.any { it.title.contains("第二章") })
        } finally {
            temp.delete()
        }
    }
}
