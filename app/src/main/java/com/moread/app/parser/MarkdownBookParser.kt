package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import java.io.File

/** Markdown 扩展解析器：自动识别各级标题、引用、代码块与分割线 */
class MarkdownBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.MARKDOWN)

    private val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
    private val dividerRegex = Regex("""^([-*_])\1{2,}\s*$""")

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        val text = CharsetDetector.decode(file.readBytes()).replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n')

        val chapters = mutableListOf<BookChapter>()
        val toc = mutableListOf<TocItem>()
        var currentTitle = fallbackTitle
        var blocks = mutableListOf<ContentBlock>()
        var plain = StringBuilder()
        var inCodeBlock = false
        val codeBuf = StringBuilder()

        fun flush() {
            if (blocks.isEmpty()) return
            val idx = chapters.size
            chapters += BookChapter(idx, currentTitle, blocks, plain.toString())
            toc += TocItem(currentTitle, idx, level = 0)
            blocks = mutableListOf()
            plain = StringBuilder()
        }

        for (raw in lines) {
            val line = raw.trimEnd()
            if (line.trimStart().startsWith("```")) {
                if (inCodeBlock) {
                    val code = codeBuf.toString().trimEnd()
                    if (code.isNotEmpty()) {
                        if (plain.isNotEmpty()) plain.append('\n')
                        val start = plain.length
                        plain.append(code)
                        blocks += ContentBlock.Paragraph(code, start, isCode = true)
                    }
                    codeBuf.clear()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
                continue
            }
            if (inCodeBlock) {
                codeBuf.append(line).append('\n')
                continue
            }
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val headingMatch = headingRegex.find(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length - 1
                val hText = stripInlineMarkdown(headingMatch.groupValues[2].trim())
                if (level <= 1 && blocks.size >= 2) {
                    flush()
                    currentTitle = hText
                } else if (level == 0 && blocks.isEmpty()) {
                    currentTitle = hText
                }
                if (plain.isNotEmpty()) plain.append('\n')
                val start = plain.length
                plain.append(hText)
                blocks += ContentBlock.Heading(hText, level, start)
                continue
            }
            if (dividerRegex.matches(trimmed)) {
                if (plain.isNotEmpty()) plain.append('\n')
                val start = plain.length
                plain.append("────────")
                blocks += ContentBlock.Divider(start)
                continue
            }
            val isQuote = trimmed.startsWith(">")
            val content = stripInlineMarkdown(if (isQuote) trimmed.removePrefix(">").trim() else trimmed)
            if (plain.isNotEmpty()) plain.append('\n')
            val start = plain.length
            plain.append(content)
            blocks += ContentBlock.Paragraph(content, start, isQuote = isQuote)
        }
        flush()

        if (chapters.isEmpty()) {
            chapters += BookChapter(0, fallbackTitle, listOf(ContentBlock.Paragraph("（空文档）", 0)), "（空文档）")
            toc += TocItem(fallbackTitle, 0)
        }
        return ParsedBook(
            title = currentTitle.takeIf { chapters.size == 1 } ?: fallbackTitle,
            chapters = chapters,
            toc = toc,
            pageCount = chapters.size
        )
    }

    private fun stripInlineMarkdown(s: String): String =
        s.replace(Regex("""\*\*(.+?)\*\*"""), "$1")
            .replace(Regex("""__(.+?)__"""), "$1")
            .replace(Regex("""`(.+?)`"""), "$1")
            .replace(Regex("""\[(.+?)]\((.+?)\)"""), "$1")
}
