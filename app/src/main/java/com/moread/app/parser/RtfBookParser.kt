package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import java.io.File

/**
 * RTF 轻量解析器：忽略字体/颜色/样式控制组，还原段落换行与 Unicode (\uN) 及 \'XX 字符。
 */
class RtfBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.RTF)

    private val skippedGroups = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object",
        "header", "footer", "xmlnstbl", "themedata", "colorschememapping",
        "datastore", "latentstyles", "listtable", "listoverridetable"
    )

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
        val extracted = extractRtfText(raw)
        val blocks = mutableListOf<ContentBlock>()
        val plain = StringBuilder()

        for (line in extracted.split('\n')) {
            val clean = line.trim()
            if (clean.isEmpty()) continue
            if (plain.isNotEmpty()) plain.append('\n')
            val start = plain.length
            plain.append(clean)
            blocks += ContentBlock.Paragraph(clean, start)
        }
        if (blocks.isEmpty()) {
            blocks += ContentBlock.Paragraph("（未提取到可阅读文本）", 0)
            plain.append("（未提取到可阅读文本）")
        }
        val chapter = BookChapter(0, fallbackTitle, blocks, plain.toString())
        return ParsedBook(
            title = fallbackTitle,
            chapters = listOf(chapter),
            toc = listOf(TocItem(fallbackTitle, 0)),
            pageCount = 1
        )
    }

    internal fun extractRtfText(rtf: String): String {
        val out = StringBuilder()
        var i = 0
        var depth = 0
        var skipDepth = Int.MAX_VALUE
        var ucSkip = 1
        val n = rtf.length

        while (i < n) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    depth++
                    i++
                }
                '}' -> {
                    if (depth == skipDepth) skipDepth = Int.MAX_VALUE
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= n) break
                    val next = rtf[i]
                    when {
                        next == '\\' || next == '{' || next == '}' -> {
                            if (depth < skipDepth) out.append(next)
                            i++
                        }
                        next == '\'' && i + 2 < n -> {
                            val hex = rtf.substring(i + 1, i + 3).toIntOrNull(16)
                            if (hex != null && depth < skipDepth) out.append(hex.toChar())
                            i += 3
                        }
                        next == '\n' || next == '\r' -> {
                            if (depth < skipDepth) out.append('\n')
                            i++
                        }
                        next == '*' -> {
                            if (skipDepth == Int.MAX_VALUE) skipDepth = depth
                            i++
                        }
                        next.isLetter() -> {
                            val wordStart = i
                            while (i < n && rtf[i].isLetter()) i++
                            val word = rtf.substring(wordStart, i)
                            var sign = 1
                            if (i < n && rtf[i] == '-') {
                                sign = -1
                                i++
                            }
                            val numStart = i
                            while (i < n && rtf[i].isDigit()) i++
                            val param = if (i > numStart) rtf.substring(numStart, i).toIntOrNull()?.times(sign) else null
                            if (i < n && rtf[i] == ' ') i++

                            if (word in skippedGroups && skipDepth == Int.MAX_VALUE) {
                                skipDepth = depth
                            } else if (depth < skipDepth) {
                                when (word) {
                                    "par", "line", "page" -> out.append('\n')
                                    "tab" -> out.append("    ")
                                    "uc" -> if (param != null) ucSkip = param.coerceIn(0, 8)
                                    "u" -> if (param != null) {
                                        val code = if (param < 0) param + 65536 else param
                                        out.append(code.toChar())
                                        // 跳过紧跟的 fallback 字符
                                        var skipped = 0
                                        while (skipped < ucSkip && i < n) {
                                            if (rtf[i] == '\\' && i + 3 < n && rtf[i + 1] == '\'') i += 4
                                            else i++
                                            skipped++
                                        }
                                    }
                                }
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (depth < skipDepth) out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
