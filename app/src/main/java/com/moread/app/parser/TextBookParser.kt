package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import java.io.File

/**
 * TXT 纯文本解析器：
 * 1. 自动识别 UTF-8 / UTF-16 / GB18030 / GBK / Big5 编码；
 * 2. 智能识别中英文章节标题（第X章/回/节/卷/篇、序言、番外、Chapter X 等）；
 * 3. 若文本无明显章节且篇幅很大，自动按约 12,000 字分段避免内存压力。
 */
class TextBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.TXT)

    private val chapterTitleRegex = Regex(
        """^\s*(?:第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷集部篇][^\n]{0,45}|(?:序章|序言|前言|引言|楔子|尾声|后记|番外|结语)[^\n]{0,30}|(?:Chapter|CHAPTER|Part|PART|Book|BOOK)\s+(?:\d+|[IVXLCDM]+)\b[^\n]{0,50})\s*$"""
    )

    override fun parseMetadata(file: File, fallbackTitle: String): ParsedBook {
        val sample = readSample(file, 32 * 1024)
        val text = CharsetDetector.decode(sample)
        val author = extractAuthorHint(text)
        val snippet = text.lineSequence()
            .map { it.trim() }
            .filter { it.length > 10 }
            .take(3)
            .joinToString("\n")
            .take(240)
        return ParsedBook(
            title = fallbackTitle,
            author = author ?: "未知作者",
            description = snippet
        )
    }

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("文件不存在：${file.name}")
        val bytes = file.readBytes()
        val decoded = CharsetDetector.decode(bytes)
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val author = extractAuthorHint(decoded.take(4096)) ?: "未知作者"
        val chapters = splitIntoChapters(decoded, fallbackTitle)
        val toc = chapters.map { TocItem(title = it.title, chapterIndex = it.index, level = 0) }
        val desc = chapters.firstOrNull()?.plainText?.take(240).orEmpty()

        return ParsedBook(
            title = fallbackTitle,
            author = author,
            description = desc,
            chapters = chapters,
            toc = toc,
            pageCount = chapters.size
        )
    }

    internal fun splitIntoChapters(fullText: String, fallbackTitle: String): List<BookChapter> {
        val lines = fullText.split('\n')
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        var currentTitle = "正文"
        var currentLines = mutableListOf<String>()

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.length in 2..60 && chapterTitleRegex.matches(trimmed)) {
                if (currentLines.any { it.isNotBlank() }) {
                    sections += currentTitle to currentLines
                }
                currentTitle = trimmed
                currentLines = mutableListOf()
            } else {
                currentLines += rawLine
            }
        }
        if (currentLines.any { it.isNotBlank() } || sections.isEmpty()) {
            sections += currentTitle to currentLines
        }

        // 如果未检测到章节且文本很长，按字数切分便于进度跳转和分页
        val finalSections = if (sections.size == 1 && fullText.length > 15_000) {
            chunkLines(sections.first().second, targetChars = 12_000)
        } else {
            sections
        }

        return finalSections.mapIndexed { idx, (title, bodyLines) ->
            buildChapterFromLines(idx, if (finalSections.size == 1 && title == "正文") fallbackTitle else title, bodyLines)
        }
    }

    private fun chunkLines(lines: List<String>, targetChars: Int): List<Pair<String, MutableList<String>>> {
        val result = mutableListOf<Pair<String, MutableList<String>>>()
        var buffer = mutableListOf<String>()
        var charCount = 0
        for (line in lines) {
            buffer += line
            charCount += line.length + 1
            if (charCount >= targetChars) {
                result += "第 ${result.size + 1} 部分" to buffer
                buffer = mutableListOf()
                charCount = 0
            }
        }
        if (buffer.any { it.isNotBlank() } || result.isEmpty()) {
            result += "第 ${result.size + 1} 部分" to buffer
        }
        return result
    }

    private fun buildChapterFromLines(index: Int, title: String, lines: List<String>): BookChapter {
        val blocks = mutableListOf<ContentBlock>()
        val plain = StringBuilder()

        for (rawLine in lines) {
            val cleaned = rawLine.trim().replace('\u3000', ' ').trim()
            if (cleaned.isEmpty()) continue
            if (plain.isNotEmpty()) plain.append('\n')
            val start = plain.length
            plain.append(cleaned)
            blocks += ContentBlock.Paragraph(cleaned, start)
        }

        return BookChapter(
            index = index,
            title = title,
            blocks = blocks,
            plainText = plain.toString()
        )
    }

    private fun extractAuthorHint(head: String): String? {
        val match = Regex("""(?:作者|Author)\s*[:：]\s*([^\r\n，,。;；]{1,30})""", RegexOption.IGNORE_CASE)
            .find(head)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun readSample(file: File, maxLen: Int): ByteArray = file.inputStream().use { input ->
        val buf = ByteArray(maxLen)
        val n = input.read(buf)
        if (n <= 0) ByteArray(0) else buf.copyOf(n)
    }
}
