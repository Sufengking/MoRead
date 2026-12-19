package com.moread.app.core.util

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.ContentBlock
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** 单个分页片段 */
data class ReaderPageSlice(
    val pageIndex: Int,
    val charStart: Int,
    val charEnd: Int,
    val text: String,
    val isChapterStart: Boolean = false,
    val chapterHeading: String? = null
)

/** 供语音朗读使用的分句条目 */
data class TtsSentence(
    val index: Int,
    val text: String,
    val charStart: Int,
    val charEnd: Int
)

/**
 * 阅读排版分页、进度换算与语音分句工具（纯 Kotlin，可直接在 JVM 单元测试验证）。
 * 核心目标：以 charOffset 作为锚点，字号/行距/屏幕尺寸变化后仍能精准回到上次读的那句话。
 */
object TextPaginator {

    /**
     * 按当前可视区域尺寸和字号/行距估算每页字符容量并切分页面。
     * 中文按宽度约 1.0em，ASCII 字母数字按约 0.55em 计算。
     */
    fun paginateChapter(
        chapter: BookChapter,
        contentWidthDp: Float,
        contentHeightDp: Float,
        fontSizeSp: Float,
        lineHeightMultiplier: Float,
        paragraphSpacingDp: Float
    ): List<ReaderPageSlice> {
        val fullText = buildChapterDisplayText(chapter)
        if (fullText.isBlank()) {
            return listOf(
                ReaderPageSlice(
                    pageIndex = 0,
                    charStart = 0,
                    charEnd = 0,
                    text = "",
                    isChapterStart = true,
                    chapterHeading = chapter.title
                )
            )
        }

        val safeWidth = max(120f, contentWidthDp)
        val safeHeight = max(180f, contentHeightDp)
        val safeFont = max(10f, fontSizeSp)
        val lineHeightDp = max(safeFont * lineHeightMultiplier, safeFont + 4f)
        val maxLines = max(4, (safeHeight / lineHeightDp).toInt())
        val charsPerLine = max(8f, safeWidth / safeFont)
        val paragraphGapLines = max(0f, paragraphSpacingDp / lineHeightDp)

        val pages = mutableListOf<ReaderPageSlice>()
        var pageStart = 0
        var cursor = 0
        var usedLines = 2.2f // 首页留出章节标题空间
        var isFirstPage = true

        while (cursor < fullText.length) {
            val nextNewline = fullText.indexOf('\n', cursor)
            val paraEnd = if (nextNewline == -1) fullText.length else nextNewline
            val paragraph = fullText.substring(cursor, paraEnd)

            val visualUnits = estimateVisualUnits(paragraph)
            val paraLines = if (paragraph.isBlank()) 0.6f else max(1f, ceil(visualUnits / charsPerLine).toFloat())

            if (usedLines + paraLines <= maxLines || cursor == pageStart) {
                if (usedLines + paraLines > maxLines && paragraph.length > 40) {
                    // 单段过长，按可视行容量做段内切分
                    val availableLines = max(2f, maxLines - usedLines)
                    val splitIndex = findCharSplitIndex(
                        text = fullText,
                        start = cursor,
                        end = paraEnd,
                        targetUnits = availableLines * charsPerLine
                    )
                    pages += ReaderPageSlice(
                        pageIndex = pages.size,
                        charStart = pageStart,
                        charEnd = splitIndex,
                        text = fullText.substring(pageStart, splitIndex).trimEnd(),
                        isChapterStart = isFirstPage,
                        chapterHeading = if (isFirstPage) chapter.title else null
                    )
                    isFirstPage = false
                    pageStart = splitIndex
                    cursor = splitIndex
                    usedLines = 0f
                    continue
                }
                usedLines += paraLines + paragraphGapLines
                cursor = if (nextNewline == -1) fullText.length else nextNewline + 1
            } else {
                pages += ReaderPageSlice(
                    pageIndex = pages.size,
                    charStart = pageStart,
                    charEnd = cursor,
                    text = fullText.substring(pageStart, cursor).trimEnd(),
                    isChapterStart = isFirstPage,
                    chapterHeading = if (isFirstPage) chapter.title else null
                )
                isFirstPage = false
                pageStart = cursor
                usedLines = 0f
            }
        }

        if (pageStart < fullText.length || pages.isEmpty()) {
            pages += ReaderPageSlice(
                pageIndex = pages.size,
                charStart = pageStart,
                charEnd = fullText.length,
                text = fullText.substring(pageStart).trimEnd(),
                isChapterStart = isFirstPage,
                chapterHeading = if (isFirstPage) chapter.title else null
            )
        }
        return pages
    }

    /** 根据 charOffset 找到所在页索引 */
    fun findPageForOffset(pages: List<ReaderPageSlice>, charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        val clamped = charOffset.coerceAtLeast(0)
        val idx = pages.indexOfFirst { clamped < it.charEnd || it === pages.last() }
        return if (idx == -1) pages.lastIndex else idx
    }

    /** 计算全书综合进度 (0f..1f) */
    fun computeOverallProgress(
        chapterIndex: Int,
        totalChapters: Int,
        charOffsetInChapter: Int,
        chapterLength: Int
    ): Float {
        if (totalChapters <= 0) return 0f
        val safeChapterIdx = chapterIndex.coerceIn(0, totalChapters - 1)
        val intra = if (chapterLength <= 0) 0f else (charOffsetInChapter.toFloat() / chapterLength).coerceIn(0f, 1f)
        return ((safeChapterIdx + intra) / totalChapters.toFloat()).coerceIn(0f, 1f)
    }

    /** 按中英文句号/问号/叹号/换行拆分成适合 TTS 朗读的句子列表 */
    fun splitIntoSentences(text: String, maxSentenceLen: Int = 260): List<TtsSentence> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<TtsSentence>()
        val delimiters = setOf('。', '！', '？', '；', '!', '?', ';', '\n')
        var start = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val shouldBreak = ch in delimiters || (i - start >= maxSentenceLen && (ch == '，' || ch == ',' || ch == ' '))
            if (shouldBreak) {
                // 吞并连续的右引号/右括号
                var end = i + 1
                while (end < text.length && text[end] in setOf('”', '’', '」', '』', ')', '）', '"', '\'')) {
                    end++
                }
                val slice = text.substring(start, end).trim()
                if (slice.isNotEmpty()) {
                    result += TtsSentence(
                        index = result.size,
                        text = slice,
                        charStart = start,
                        charEnd = end
                    )
                }
                start = end
                i = end
                continue
            }
            i++
        }
        if (start < text.length) {
            val tail = text.substring(start).trim()
            if (tail.isNotEmpty()) {
                result += TtsSentence(
                    index = result.size,
                    text = tail,
                    charStart = start,
                    charEnd = text.length
                )
            }
        }
        return result
    }

    /** 构建用于展示与分页的章节文本，并与 ContentBlock.charStart 对齐 */
    fun buildChapterDisplayText(chapter: BookChapter): String {
        if (chapter.plainText.isNotEmpty()) return chapter.plainText
        return buildString {
            chapter.blocks.forEachIndexed { idx, block ->
                if (idx > 0) append('\n')
                when (block) {
                    is ContentBlock.Heading -> append(block.text)
                    is ContentBlock.Paragraph -> append(block.text)
                    is ContentBlock.Divider -> append("────────")
                }
            }
        }
    }

    private fun estimateVisualUnits(text: String): Float {
        var units = 0f
        for (ch in text) {
            units += when {
                ch.code < 0x80 -> if (ch == ' ') 0.35f else 0.56f
                else -> 1.02f
            }
        }
        return units
    }

    private fun findCharSplitIndex(text: String, start: Int, end: Int, targetUnits: Float): Int {
        var units = 0f
        var idx = start
        var lastPunct = -1
        while (idx < end && units < targetUnits) {
            val ch = text[idx]
            units += if (ch.code < 0x80) 0.56f else 1.02f
            if (ch in setOf('。', '！', '？', '，', '；', '、', '.', ',', ' ', '”')) {
                lastPunct = idx + 1
            }
            idx++
        }
        val minCut = min(end, start + 12)
        return when {
            lastPunct > minCut && lastPunct >= idx - 32 -> lastPunct
            idx <= start -> min(end, start + 1)
            else -> idx
        }
    }
}
