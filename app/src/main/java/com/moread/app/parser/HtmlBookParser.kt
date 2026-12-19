package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import org.jsoup.Jsoup
import java.io.File

/** HTML / HTM / XHTML 解析器：自动按标题拆分章节并生成目录 */
class HtmlBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.HTML)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("HTML 文件不存在：${file.name}")
        val html = CharsetDetector.decode(file.readBytes())
        val doc = Jsoup.parse(html)
        val title = doc.title().trim().takeIf { it.isNotBlank() } ?: fallbackTitle
        val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()
            ?.takeIf { it.isNotBlank() } ?: "未知作者"
        val desc = doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()

        val (allBlocks, _) = HtmlBlockExtractor.extractBlocks(html)
        val chapters = mutableListOf<BookChapter>()
        val toc = mutableListOf<TocItem>()

        var currentTitle = title
        var currentBlocks = mutableListOf<ContentBlock>()
        var currentPlain = StringBuilder()

        fun flushChapter() {
            if (currentBlocks.isEmpty()) return
            val idx = chapters.size
            chapters += BookChapter(
                index = idx,
                title = currentTitle,
                blocks = currentBlocks,
                plainText = currentPlain.toString()
            )
            toc += TocItem(title = currentTitle, chapterIndex = idx, level = 0)
            currentBlocks = mutableListOf()
            currentPlain = StringBuilder()
        }

        for (block in allBlocks) {
            if (block is ContentBlock.Heading && block.level <= 1 && currentBlocks.size > 2) {
                flushChapter()
                currentTitle = block.text
            } else if (block is ContentBlock.Heading && block.level == 0 && currentBlocks.isEmpty()) {
                currentTitle = block.text
            }
            if (currentPlain.isNotEmpty()) currentPlain.append('\n')
            val start = currentPlain.length
            val rebased = when (block) {
                is ContentBlock.Heading -> {
                    currentPlain.append(block.text)
                    block.copy(charStart = start)
                }
                is ContentBlock.Paragraph -> {
                    currentPlain.append(block.text)
                    block.copy(charStart = start)
                }
                is ContentBlock.Divider -> {
                    currentPlain.append("────────")
                    block.copy(charStart = start)
                }
            }
            currentBlocks += rebased
        }
        flushChapter()

        if (chapters.isEmpty()) {
            chapters += BookChapter(0, title, listOf(ContentBlock.Paragraph("（空文档）", 0)), "（空文档）")
            toc += TocItem(title, 0)
        }

        return ParsedBook(
            title = title,
            author = author,
            description = desc.ifBlank { chapters.first().plainText.take(240) },
            chapters = chapters,
            toc = toc,
            pageCount = chapters.size
        )
    }
}
