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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * FictionBook 2 (.fb2 与 .fb2.zip) 解析器：
 * 提取标题、作者、简介、Base64 封面与嵌套 <section> 章节目录。
 */
class Fb2BookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.FB2)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("FB2 文件不存在：${file.name}")
        val rawBytes = if (file.name.lowercase().endsWith(".zip") || isZipFile(file)) {
            ZipFile(file).use { zip ->
                val fb2Entry = zip.entries().toList().firstOrNull {
                    it.name.lowercase().endsWith(".fb2")
                } ?: throw BookParseException("ZIP 压缩包中未找到 .fb2 文件")
                zip.getInputStream(fb2Entry).use { it.readBytes() }
            }
        } else {
            file.readBytes()
        }

        val xml = CharsetDetector.decode(rawBytes)
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        val titleInfo = doc.selectFirst("description > title-info")
        val title = titleInfo?.selectFirst("book-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val author = titleInfo?.select("author")?.mapNotNull { authorEl ->
            val parts = listOfNotNull(
                authorEl.selectFirst("first-name")?.text()?.trim()?.takeIf { it.isNotEmpty() },
                authorEl.selectFirst("middle-name")?.text()?.trim()?.takeIf { it.isNotEmpty() },
                authorEl.selectFirst("last-name")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            )
            parts.joinToString(" ").ifBlank {
                authorEl.selectFirst("nickname")?.text()?.trim()
            }?.takeIf { it.isNotBlank() }
        }?.joinToString(" / ")?.ifBlank { "未知作者" } ?: "未知作者"

        val description = titleInfo?.selectFirst("annotation")?.text()?.trim().orEmpty()

        // Base64 封面
        val coverHref = titleInfo?.selectFirst("coverpage > image")
            ?.let { it.attr("l:href").ifBlank { it.attr("xlink:href") } }
            ?.removePrefix("#")
        var coverBytes: ByteArray? = null
        var coverExt = "jpg"
        if (!coverHref.isNullOrBlank()) {
            val bin = doc.select("binary").firstOrNull { it.attr("id") == coverHref }
            if (bin != null) {
                val contentType = bin.attr("content-type").lowercase()
                coverExt = if (contentType.contains("png")) "png" else "jpg"
                val cleanedB64 = bin.text().replace(Regex("\\s+"), "")
                coverBytes = runCatching { decodeBase64Compat(cleanedB64) }.getOrNull()
            }
        }

        val body = doc.selectFirst("body")
            ?: throw BookParseException("FB2 文件缺少 <body> 正文节点")
        val chapters = mutableListOf<BookChapter>()
        val toc = mutableListOf<TocItem>()

        fun parseSection(section: Element, level: Int) {
            val heading = section.selectFirst("> title")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: "第 ${chapters.size + 1} 节"
            val directBlocks = mutableListOf<ContentBlock>()
            val plain = StringBuilder()

            fun append(blockFactory: (Int) -> ContentBlock, text: String) {
                val clean = HtmlBlockExtractor.normalizeInlineWhitespace(text)
                if (clean.isEmpty()) return
                if (plain.isNotEmpty()) plain.append('\n')
                val start = plain.length
                plain.append(clean)
                directBlocks += blockFactory(start)
            }

            var hasNestedSections = false
            for (child in section.children()) {
                when (child.tagName().lowercase()) {
                    "section" -> {
                        hasNestedSections = true
                        if (directBlocks.isNotEmpty()) {
                            val idx = chapters.size
                            chapters += BookChapter(idx, heading, directBlocks.toList(), plain.toString())
                            toc += TocItem(heading, idx, level = level.coerceAtMost(3))
                            directBlocks.clear()
                            plain.clear()
                        }
                        parseSection(child, level + 1)
                    }
                    "title" -> append({ ContentBlock.Heading(HtmlBlockExtractor.normalizeInlineWhitespace(child.text()), level.coerceAtMost(3), it) }, child.text())
                    "subtitle" -> append({ ContentBlock.Heading(HtmlBlockExtractor.normalizeInlineWhitespace(child.text()), (level + 1).coerceAtMost(4), it) }, child.text())
                    "epigraph", "cite" -> append({ ContentBlock.Paragraph(HtmlBlockExtractor.normalizeInlineWhitespace(child.text()), it, isQuote = true) }, child.text())
                    "poem" -> {
                        child.select("v").forEach { verse ->
                            append({ ContentBlock.Paragraph(HtmlBlockExtractor.normalizeInlineWhitespace(verse.text()), it, isItalic = true, isCentered = true) }, verse.text())
                        }
                    }
                    "empty-line" -> {
                        if (plain.isNotEmpty()) plain.append('\n')
                        val start = plain.length
                        plain.append(" ")
                        directBlocks += ContentBlock.Paragraph("", start)
                    }
                    "p" -> append({ ContentBlock.Paragraph(HtmlBlockExtractor.normalizeInlineWhitespace(child.text()), it) }, child.text())
                }
            }

            if (directBlocks.isNotEmpty() || !hasNestedSections) {
                val idx = chapters.size
                chapters += BookChapter(idx, heading, directBlocks, plain.toString())
                toc += TocItem(heading, idx, level = level.coerceAtMost(3))
            }
        }

        val topSections = body.select("> section")
        if (topSections.isEmpty()) {
            parseSection(body, 0)
        } else {
            topSections.forEach { parseSection(it, 0) }
        }

        return ParsedBook(
            title = title,
            author = author,
            description = description.ifBlank { chapters.firstOrNull()?.plainText?.take(240).orEmpty() },
            coverBytes = coverBytes,
            coverExtension = coverExt,
            chapters = chapters,
            toc = toc,
            pageCount = chapters.size
        )
    }

    private fun isZipFile(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val b = ByteArray(2)
            input.read(b) == 2 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()
        }
    }.getOrDefault(false)

    /** 兼容 API 24+ 及 JVM 单元测试的纯 Kotlin Base64 解码器 */
    private fun decodeBase64Compat(input: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val table = IntArray(128) { -1 }
        alphabet.forEachIndexed { idx, ch -> table[ch.code] = idx }
        val out = ByteArrayOutputStream(input.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (ch in input) {
            if (ch == '=') break
            val code = ch.code
            if (code >= 128) continue
            val val6 = table[code]
            if (val6 < 0) continue
            buffer = (buffer shl 6) or val6
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
