package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

/**
 * DOCX (OOXML) 解析器：
 * 读取 docProps/core.xml 元数据与 word/document.xml 正文（Heading 样式分章目录、粗斜体、居中、表格）。
 */
class DocxBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.DOCX)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("DOCX 文件不存在：${file.name}")
        return try {
            ZipFile(file).use { zip ->
                val coreEntry = zip.getEntry("docProps/core.xml")
                var title = fallbackTitle
                var author = "未知作者"
                var desc = ""
                if (coreEntry != null) {
                    val coreXml = CharsetDetector.decode(zip.getInputStream(coreEntry).use { it.readBytes() })
                    val coreDoc = Jsoup.parse(coreXml, "", Parser.xmlParser())
                    coreDoc.selectFirst("dc\\:title")?.text()?.trim()?.takeIf { it.isNotBlank() }?.let { title = it }
                    coreDoc.selectFirst("dc\\:creator")?.text()?.trim()?.takeIf { it.isNotBlank() }?.let { author = it }
                    coreDoc.selectFirst("dc\\:description")?.text()?.trim()?.let { desc = it }
                }

                val docEntry = zip.getEntry("word/document.xml")
                    ?: throw BookParseException("DOCX 文件缺少 word/document.xml")
                val docXml = CharsetDetector.decode(zip.getInputStream(docEntry).use { it.readBytes() })
                val doc = Jsoup.parse(docXml, "", Parser.xmlParser())
                val body = doc.selectFirst("w\\:body")
                    ?: throw BookParseException("DOCX 正文结构异常")

                val chapters = mutableListOf<BookChapter>()
                val toc = mutableListOf<TocItem>()
                var currentTitle = title
                var blocks = mutableListOf<ContentBlock>()
                var plain = StringBuilder()

                fun flushChapter() {
                    if (blocks.isEmpty()) return
                    val idx = chapters.size
                    chapters += BookChapter(idx, currentTitle, blocks, plain.toString())
                    toc += TocItem(currentTitle, idx, level = 0)
                    blocks = mutableListOf()
                    plain = StringBuilder()
                }

                fun appendText(factory: (Int) -> ContentBlock, text: String) {
                    if (text.isBlank()) return
                    if (plain.isNotEmpty()) plain.append('\n')
                    val start = plain.length
                    plain.append(text)
                    blocks += factory(start)
                }

                for (child in body.children()) {
                    when (child.tagName()) {
                        "w:p" -> {
                            val text = extractParagraphText(child)
                            if (text.isBlank()) continue
                            val styleVal = child.selectFirst("w\\:pPr > w\\:pStyle")?.attr("w:val").orEmpty()
                            val headingLevel = parseHeadingLevel(styleVal)
                            val isCentered = child.selectFirst("w\\:pPr > w\\:jc")?.attr("w:val") == "center"
                            val hasBold = child.select("w\\:r > w\\:rPr > w\\:b").isNotEmpty()
                            val hasItalic = child.select("w\\:r > w\\:rPr > w\\:i").isNotEmpty()

                            if (headingLevel != null) {
                                if (headingLevel <= 1 && blocks.size >= 2) {
                                    flushChapter()
                                    currentTitle = text
                                } else if (headingLevel == 0 && blocks.isEmpty()) {
                                    currentTitle = text
                                }
                                appendText({ ContentBlock.Heading(text, headingLevel, it) }, text)
                            } else {
                                appendText(
                                    {
                                        ContentBlock.Paragraph(
                                            text = text,
                                            charStart = it,
                                            isBold = hasBold && text.length < 80,
                                            isItalic = hasItalic,
                                            isCentered = isCentered
                                        )
                                    },
                                    text
                                )
                            }
                        }
                        "w:tbl" -> {
                            for (row in child.select("> w\\:tr")) {
                                val cells = row.select("> w\\:tc").map { tc ->
                                    tc.select("w\\:p").map { extractParagraphText(it) }
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                }.filter { it.isNotBlank() }
                                if (cells.isNotEmpty()) {
                                    val rowText = cells.joinToString("  |  ")
                                    appendText({ ContentBlock.Paragraph(rowText, it) }, rowText)
                                }
                            }
                        }
                    }
                }
                flushChapter()

                if (chapters.isEmpty()) {
                    chapters += BookChapter(0, title, listOf(ContentBlock.Paragraph("（空文档）", 0)), "（空文档）")
                    toc += TocItem(title, 0)
                }

                ParsedBook(
                    title = title,
                    author = author,
                    description = desc.ifBlank { chapters.first().plainText.take(240) },
                    chapters = chapters,
                    toc = toc,
                    pageCount = chapters.size
                )
            }
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException("解析 DOCX 失败：${e.message ?: "文件可能已损坏"}", e)
        }
    }

    private fun extractParagraphText(p: Element): String {
        val sb = StringBuilder()
        for (node in p.select("w\\:t, w\\:tab, w\\:br")) {
            when (node.tagName()) {
                "w:t" -> sb.append(node.text())
                "w:tab" -> sb.append("    ")
                "w:br" -> sb.append(" ")
            }
        }
        return sb.toString().trim()
    }

    private fun parseHeadingLevel(style: String): Int? {
        val lower = style.lowercase()
        return when {
            lower == "title" || lower == "heading1" || lower == "1" || lower == "标题1" -> 0
            lower == "subtitle" || lower == "heading2" || lower == "2" || lower == "标题2" -> 1
            lower == "heading3" || lower == "3" || lower == "标题3" -> 2
            lower == "heading4" || lower == "4" || lower == "标题4" -> 3
            lower.startsWith("heading") -> lower.removePrefix("heading").toIntOrNull()?.minus(1)?.coerceIn(0, 4)
            else -> null
        }
    }
}
