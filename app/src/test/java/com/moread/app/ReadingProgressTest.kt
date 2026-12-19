package com.moread.app

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.util.TextPaginator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingProgressTest {

    @Test
    fun charOffsetRestoresSameSentenceAfterFontSizeChange() {
        val paragraphs = (1..30).map { "第${it}段：这是一段用于验证阅读进度记忆在字号变化后仍能准确定位的测试文本内容。" }
        val plain = paragraphs.joinToString("\n")
        val chapter = BookChapter(
            index = 0,
            title = "第一章",
            blocks = paragraphs.mapIndexed { idx, p -> ContentBlock.Paragraph(p, plain.indexOf(p)) },
            plainText = plain
        )
        val anchorSentence = "第18段："
        val anchorOffset = plain.indexOf(anchorSentence)
        assertTrue(anchorOffset > 0)

        // 先用 16sp 分页，找到包含第18段的页
        val smallPages = TextPaginator.paginateChapter(chapter, 340f, 620f, 16f, 1.6f, 10f)
        val smallPageIdx = TextPaginator.findPageForOffset(smallPages, anchorOffset)
        assertTrue(anchorOffset in smallPages[smallPageIdx].charStart until smallPages[smallPageIdx].charEnd)

        // 改为 28sp 重新分页后，依然精准回到包含 anchorOffset 的页
        val largePages = TextPaginator.paginateChapter(chapter, 340f, 620f, 28f, 1.6f, 10f)
        val largePageIdx = TextPaginator.findPageForOffset(largePages, anchorOffset)
        assertTrue(largePages.size > smallPages.size)
        assertTrue(anchorOffset in largePages[largePageIdx].charStart until largePages[largePageIdx].charEnd)
    }

    @Test
    fun computesOverallProgressAndSplitsSentencesForTts() {
        val p = TextPaginator.computeOverallProgress(
            chapterIndex = 1,
            totalChapters = 4,
            charOffsetInChapter = 500,
            chapterLength = 1000
        )
        assertEquals(0.375f, p, 0.001f)

        val sentences = TextPaginator.splitIntoSentences("今天天气真好！我们去书店看看吧。你想买哪一本？")
        assertEquals(3, sentences.size)
        assertTrue(sentences[0].text.startsWith("今天天气"))
        assertTrue(sentences[2].text.contains("哪一本"))
    }
}
