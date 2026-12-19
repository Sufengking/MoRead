package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import java.io.File

/**
 * DjVu 解析器：
 * 1. 纯 Kotlin 校验 AT&TFORM / DJVM / DJVU 容器魔数与 IFF Chunk 结构，统计页数；
 * 2. 若文档包含未压缩 TXTa 文本层，直接提取为可阅读、可朗读内容；
 * 3. 若已接入可选 NativeDjVuEngine (DjVuLibre NDK)，则自动调用原生渲染；
 * 4. 对于仅含 IW44/JB2 压缩图像的 DjVu 且未内置 NDK 库时，给出清晰友好提示。
 */
class DjVuBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.DJVU)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("DjVu 文件不存在：${file.name}")
        val bytes = file.readBytes()
        val info = inspectDjVuContainer(bytes)
            ?: throw BookParseException("不是有效的 DjVu 文件（缺少 AT&TFORM 文件头）")

        val chapters = mutableListOf<BookChapter>()
        val toc = mutableListOf<TocItem>()

        if (NativeDjVuEngine.isAvailable) {
            val handle = NativeDjVuEngine.nativeOpen(file.absolutePath)
            if (handle != 0L) {
                try {
                    val count = NativeDjVuEngine.nativeGetPageCount(handle).coerceAtLeast(1)
                    for (i in 0 until count) {
                        val txt = NativeDjVuEngine.nativeGetPageText(handle, i).orEmpty().trim()
                        chapters += BookChapter(
                            index = i,
                            title = "第 ${i + 1} 页",
                            blocks = if (txt.isEmpty()) emptyList() else listOf(ContentBlock.Paragraph(txt, 0)),
                            plainText = txt
                        )
                        toc += TocItem("第 ${i + 1} 页", i)
                    }
                    return ParsedBook(
                        title = fallbackTitle,
                        author = "DjVu 文档",
                        description = "DjVu 文档 · 共 $count 页（原生引擎渲染）",
                        chapters = chapters,
                        toc = toc,
                        pageCount = count,
                        djVuImageOnly = false
                    )
                } finally {
                    NativeDjVuEngine.nativeClose(handle)
                }
            }
        }

        // 纯 Kotlin 回退路径：提取 TXTa 未压缩文本层
        if (info.textChunks.isNotEmpty()) {
            info.textChunks.forEachIndexed { idx, text ->
                val blocks = text.split('\n').mapNotNull { line ->
                    val t = line.trim()
                    if (t.isEmpty()) null else t
                }
                val plain = StringBuilder()
                val contentBlocks = blocks.map { line ->
                    if (plain.isNotEmpty()) plain.append('\n')
                    val start = plain.length
                    plain.append(line)
                    ContentBlock.Paragraph(line, start)
                }
                chapters += BookChapter(idx, "第 ${idx + 1} 页", contentBlocks, plain.toString())
                toc += TocItem("第 ${idx + 1} 页", idx)
            }
        }

        val pageCount = maxOf(info.pageCount, chapters.size, 1)
        val hasImageOnly = chapters.isEmpty()
        val notice = if (hasImageOnly) {
            "检测到 ${info.formType} 格式 DjVu 文档（共 $pageCount 页），当前版本已解析文档结构。" +
                "该文件正文为 IW44/JB2 压缩扫描图像，未包含未压缩文本层 (TXTa)；" +
                "如需直接查看扫描图像页面，请按工程说明接入 DjVuLibre NDK 模块，或转为 PDF 后导入。"
        } else {
            "已从 DjVu 提取 ${chapters.size} 页内嵌文本层，支持排版与语音朗读。"
        }

        if (chapters.isEmpty()) {
            chapters += BookChapter(0, fallbackTitle, listOf(ContentBlock.Paragraph(notice, 0)), notice)
            toc += TocItem(fallbackTitle, 0)
        }

        return ParsedBook(
            title = fallbackTitle,
            author = "DjVu 文档",
            description = "DjVu 文档 · 共 $pageCount 页",
            chapters = chapters,
            toc = toc,
            pageCount = pageCount,
            noticeMessage = notice,
            djVuImageOnly = hasImageOnly
        )
    }

    data class DjVuInfo(
        val formType: String,
        val pageCount: Int,
        val textChunks: List<String>
    )

    companion object {
        /** 解析 AT&TFORM IFF 容器，提取子类型、页数与 TXTa 文本块 */
        fun inspectDjVuContainer(data: ByteArray): DjVuInfo? {
            if (data.size < 16) return null
            val magic = String(data, 0, 8, Charsets.ISO_8859_1)
            if (magic != "AT&TFORM") return null
            val formType = String(data, 12, 4, Charsets.ISO_8859_1)
            if (formType != "DJVU" && formType != "DJVM" && formType != "PM44" && formType != "BM44") {
                return null
            }

            val textChunks = mutableListOf<String>()
            var pageCount = if (formType == "DJVU") 1 else 0

            fun scanChunks(start: Int, end: Int) {
                var pos = start
                while (pos + 8 <= end) {
                    val id = String(data, pos, 4, Charsets.ISO_8859_1)
                    val len = ((data[pos + 4].toInt() and 0xFF) shl 24) or
                        ((data[pos + 5].toInt() and 0xFF) shl 16) or
                        ((data[pos + 6].toInt() and 0xFF) shl 8) or
                        (data[pos + 7].toInt() and 0xFF)
                    val payloadStart = pos + 8
                    if (len < 0 || len > end - payloadStart) break

                    when (id) {
                        "FORM" -> if (len >= 4) {
                            val sub = String(data, payloadStart, 4, Charsets.ISO_8859_1)
                            if (sub == "DJVU") pageCount++
                            scanChunks(payloadStart + 4, payloadStart + len)
                        }
                        "TXTa" -> if (len > 3) {
                            // TXTa 前 3 字节为文本总长度 (24-bit BE)，之后为 UTF-8 正文
                            val txtLen = ((data[payloadStart].toInt() and 0xFF) shl 16) or
                                ((data[payloadStart + 1].toInt() and 0xFF) shl 8) or
                                (data[payloadStart + 2].toInt() and 0xFF)
                            val bodyStart = payloadStart + 3
                            val bodyEnd = minOf(bodyStart + txtLen, payloadStart + len)
                            if (bodyEnd > bodyStart) {
                                val text = CharsetDetector.decode(data.copyOfRange(bodyStart, bodyEnd)).trim()
                                if (text.isNotEmpty()) textChunks += text
                            }
                        }
                    }
                    // IFF chunk 按偶数字节对齐
                    val paddedLen = if ((len and 1) == 1) len + 1 else len
                    pos = payloadStart + paddedLen
                }
            }

            scanChunks(16, data.size)
            return DjVuInfo(
                formType = formType,
                pageCount = pageCount.coerceAtLeast(1),
                textChunks = textChunks
            )
        }
    }
}
