package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.ContentBlock
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * 公共 HTML/XHTML -> BookChapter 转换器，被 HTML / EPUB / MOBI / AZW3 共同复用。
 */
object HtmlBlockExtractor {

    private val blockTags = setOf(
        "p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6",
        "li", "blockquote", "pre", "tr", "hr", "br"
    )

    fun extractTitle(html: String): String? = runCatching {
        val doc = Jsoup.parse(html)
        doc.title().trim().takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1, h2")?.text()?.trim()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun extractBlocks(html: String): Pair<List<ContentBlock>, String> {
        val doc = Jsoup.parse(html)
        doc.select("script, style, noscript, svg, head").remove()
        val body = doc.body() ?: return emptyList<ContentBlock>() to ""

        val blocks = mutableListOf<ContentBlock>()
        val plain = StringBuilder()

        fun appendLine(blockFactory: (Int) -> ContentBlock, text: String) {
            val cleaned = normalizeInlineWhitespace(text)
            if (cleaned.isEmpty()) return
            if (plain.isNotEmpty()) plain.append('\n')
            val start = plain.length
            plain.append(cleaned)
            blocks += blockFactory(start)
        }

        fun visit(node: Node) {
            if (node is TextNode) {
                val t = node.text()
                if (t.isNotBlank()) {
                    appendLine({ ContentBlock.Paragraph(normalizeInlineWhitespace(t), it) }, t)
                }
                return
            }
            if (node !is Element) return
            val tag = node.tagName().lowercase()
            when {
                tag in setOf("h1", "h2", "h3", "h4", "h5", "h6") -> {
                    val level = tag.drop(1).toIntOrNull()?.minus(1)?.coerceIn(0, 5) ?: 0
                    val text = node.text()
                    appendLine({ ContentBlock.Heading(normalizeInlineWhitespace(text), level, it) }, text)
                }
                tag == "hr" -> {
                    if (plain.isNotEmpty()) plain.append('\n')
                    val start = plain.length
                    plain.append("────────")
                    blocks += ContentBlock.Divider(start)
                }
                tag == "blockquote" -> {
                    val text = node.text()
                    appendLine({ ContentBlock.Paragraph(normalizeInlineWhitespace(text), it, isQuote = true) }, text)
                }
                tag == "pre" -> {
                    val code = node.wholeText().trimEnd()
                    if (code.isNotBlank()) {
                        if (plain.isNotEmpty()) plain.append('\n')
                        val start = plain.length
                        plain.append(code)
                        blocks += ContentBlock.Paragraph(code, start, isCode = true)
                    }
                }
                tag == "li" -> {
                    val text = "• " + node.text().trim()
                    appendLine({ ContentBlock.Paragraph(normalizeInlineWhitespace(text), it) }, text)
                }
                tag == "tr" -> {
                    val cells = node.select("> th, > td").map { it.text().trim() }.filter { it.isNotEmpty() }
                    if (cells.isNotEmpty()) {
                        val rowText = cells.joinToString("  |  ")
                        appendLine({ ContentBlock.Paragraph(rowText, it) }, rowText)
                    }
                }
                tag == "p" -> {
                    val text = node.text()
                    val alignCenter = node.attr("align").equals("center", ignoreCase = true) ||
                        node.attr("style").contains("text-align:center", ignoreCase = true) ||
                        node.attr("style").contains("text-align: center", ignoreCase = true)
                    val isBoldOnly = node.children().isNotEmpty() &&
                        node.select("b, strong").text().trim() == text.trim() && text.length < 80
                    appendLine(
                        { ContentBlock.Paragraph(normalizeInlineWhitespace(text), it, isBold = isBoldOnly, isCentered = alignCenter) },
                        text
                    )
                }
                tag == "mbp:pagebreak" -> {
                    if (plain.isNotEmpty()) plain.append('\n')
                    val start = plain.length
                    plain.append("────────")
                    blocks += ContentBlock.Divider(start)
                }
                else -> {
                    val hasBlockChildren = node.children().any { it.tagName().lowercase() in blockTags }
                    if (!hasBlockChildren) {
                        val text = node.text()
                        if (text.isNotBlank()) {
                            appendLine({ ContentBlock.Paragraph(normalizeInlineWhitespace(text), it) }, text)
                        }
                    } else {
                        for (child in node.childNodes()) {
                            visit(child)
                        }
                    }
                }
            }
        }

        for (child in body.childNodes()) {
            visit(child)
        }

        if (blocks.isEmpty()) {
            val fallback = body.text().trim()
            if (fallback.isNotEmpty()) {
                blocks += ContentBlock.Paragraph(fallback, 0)
                plain.append(fallback)
            }
        }
        return blocks to plain.toString()
    }

    fun toChapter(index: Int, title: String, html: String): BookChapter {
        val (blocks, plain) = extractBlocks(html)
        return BookChapter(
            index = index,
            title = title.ifBlank { "第 ${index + 1} 章" },
            blocks = blocks,
            plainText = plain
        )
    }

    fun normalizeInlineWhitespace(raw: String): String =
        raw.replace('\u00A0', ' ')
            .replace(Regex("[\\t\\r\\n]+"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()
}
