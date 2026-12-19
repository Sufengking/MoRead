package com.moread.app.parser

import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset

/**
 * 纯 Kotlin PalmDB / PalmDOC / MOBI / AZW / AZW3 (KF8) 解析器。
 * - 支持未压缩 (compression = 1) 与 PalmDOC LZ77 解压 (compression = 2)
 * - 完整解析 MOBI Header 与 EXTH 元数据（书名、作者、简介、封面记录偏移）
 * - 准确检测 DRM 加密标记 (encryption != 0)，并给出清晰中文提示
 * - 对 HUFF/CDIC 高压缩算法给出诊断信息
 * - 支持将正文 HTML 自动按标题/分页符拆分为章节与目录
 */
class MobiBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(
        BookFormat.MOBI,
        BookFormat.AZW,
        BookFormat.AZW3
    )

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("电子书文件不存在：${file.name}")
        val data = file.readBytes()
        if (data.size < 78) throw BookParseException("文件过小，不是有效的 MOBI/AZW/AZW3 电子书")

        val palmType = readAscii(data, 60, 8)
        if (palmType != "BOOKMOBI" && palmType != "TEXtREAd") {
            throw BookParseException("不支持的 PalmDB 类型：$palmType")
        }

        val numRecords = readUInt16(data, 76)
        if (numRecords <= 0 || 78 + numRecords * 8 > data.size) {
            throw BookParseException("MOBI 记录表已损坏")
        }
        val recordOffsets = IntArray(numRecords) { idx ->
            readUInt32(data, 78 + idx * 8).toInt()
        }

        fun getRecord(index: Int): ByteArray {
            if (index !in 0 until numRecords) return ByteArray(0)
            val start = recordOffsets[index]
            val end = if (index + 1 < numRecords) recordOffsets[index + 1] else data.size
            if (start < 0 || end <= start || end > data.size) return ByteArray(0)
            return data.copyOfRange(start, end)
        }

        val rec0 = getRecord(0)
        if (rec0.size < 16) throw BookParseException("MOBI 头部记录 (Record 0) 不完整")

        val compression = readUInt16(rec0, 0)
        val textRecordCount = readUInt16(rec0, 8)
        val encryptionType = readUInt16(rec0, 12)

        if (encryptionType != 0) {
            throw BookParseException("该 Kindle 书籍受 DRM 版权加密保护（encryption=$encryptionType），Finn阅 仅支持打开无 DRM 的 MOBI/AZW/AZW3 书籍。")
        }
        if (compression == 17480) {
            throw BookParseException("该文件采用 HUFF/CDIC 高压缩算法，暂不支持直接解析；建议在电脑端使用 Calibre 转换为 EPUB 后导入。")
        }
        if (compression != 1 && compression != 2) {
            throw BookParseException("不支持的 MOBI 压缩方式：$compression")
        }

        // 解析 MOBI header + EXTH 元数据
        var title = readNullTerminatedAscii(data, 0, 32).ifBlank { fallbackTitle }
        var author = "未知作者"
        var description = ""
        var charset = Charsets.UTF_8
        var firstImageIndex = -1
        var coverOffset = -1
        var trailingFlags = 0
        var mobiHeaderEnd = 0

        if (rec0.size >= 132 && readAscii(rec0, 16, 4) == "MOBI") {
            val mobiHeaderLen = readUInt32(rec0, 20).toInt()
            mobiHeaderEnd = 16 + mobiHeaderLen
            val textEncoding = readUInt32(rec0, 28).toInt()
            charset = if (textEncoding == 1252) Charset.forName("windows-1252") else Charsets.UTF_8

            val fullNameOffset = readUInt32(rec0, 84).toInt()
            val fullNameLength = readUInt32(rec0, 88).toInt()
            if (fullNameOffset > 0 && fullNameLength > 0 && fullNameOffset + fullNameLength <= rec0.size) {
                val parsedTitle = String(rec0, fullNameOffset, fullNameLength, charset).trim()
                if (parsedTitle.isNotBlank()) title = parsedTitle
            }

            if (rec0.size >= 112) {
                firstImageIndex = readUInt32(rec0, 108).toInt()
            }
            val exthFlags = if (rec0.size >= 132) readUInt32(rec0, 128).toInt() else 0
            if (mobiHeaderLen >= 228 && rec0.size >= 244) {
                trailingFlags = readUInt16(rec0, 242)
            }

            // 读取 EXTH 扩展元数据
            if ((exthFlags and 0x40) != 0 && mobiHeaderEnd + 12 <= rec0.size && readAscii(rec0, mobiHeaderEnd, 4) == "EXTH") {
                val exthRecordCount = readUInt32(rec0, mobiHeaderEnd + 8).toInt()
                var pos = mobiHeaderEnd + 12
                repeat(exthRecordCount.coerceAtMost(200)) {
                    if (pos + 8 > rec0.size) return@repeat
                    val recType = readUInt32(rec0, pos).toInt()
                    val recLen = readUInt32(rec0, pos + 4).toInt()
                    val payloadStart = pos + 8
                    val payloadLen = (recLen - 8).coerceAtLeast(0)
                    if (payloadStart + payloadLen > rec0.size) return@repeat
                    when (recType) {
                        100 -> author = String(rec0, payloadStart, payloadLen, charset).trim().ifBlank { author }
                        103 -> description = String(rec0, payloadStart, payloadLen, charset).trim()
                        201 -> if (payloadLen >= 4) coverOffset = readUInt32(rec0, payloadStart).toInt()
                        503 -> {
                            val updatedTitle = String(rec0, payloadStart, payloadLen, charset).trim()
                            if (updatedTitle.isNotBlank()) title = updatedTitle
                        }
                    }
                    pos += recLen.coerceAtLeast(8)
                }
            }
        }

        // 解压全部正文记录
        val rawBody = ByteArrayOutputStream()
        val lastTextRec = minOf(textRecordCount, numRecords - 1)
        for (i in 1..lastTextRec) {
            var rec = getRecord(i)
            if (rec.isEmpty()) continue
            rec = trimTrailingEntries(rec, trailingFlags)
            if (compression == 1) {
                rawBody.write(rec)
            } else {
                rawBody.write(decompressPalmDocLz77(rec))
            }
        }

        val htmlBytes = rawBody.toByteArray()
        val htmlText = if (charset == Charsets.UTF_8) {
            CharsetDetector.decode(htmlBytes)
        } else {
            String(htmlBytes, charset)
        }

        // 封面提取
        var coverBytes: ByteArray? = null
        if (firstImageIndex >= 0 && coverOffset >= 0) {
            val coverRecIdx = firstImageIndex + coverOffset
            if (coverRecIdx in 0 until numRecords) {
                val candidate = getRecord(coverRecIdx)
                if (looksLikeImage(candidate)) coverBytes = candidate
            }
        }

        val chapters = splitMobiHtmlIntoChapters(htmlText, title)
        val toc = chapters.map { TocItem(title = it.title, chapterIndex = it.index, level = 0) }
        return ParsedBook(
            title = title,
            author = author,
            description = description.ifBlank { chapters.firstOrNull()?.plainText?.take(240).orEmpty() },
            coverBytes = coverBytes,
            coverExtension = "jpg",
            chapters = chapters,
            toc = toc,
            pageCount = chapters.size
        )
    }

    private fun splitMobiHtmlIntoChapters(html: String, fallbackTitle: String): List<BookChapter> {
        val pageBreakRegex = Regex("""<mbp:pagebreak\s*/?>""", RegexOption.IGNORE_CASE)
        val rawParts = html.split(pageBreakRegex).filter { it.isNotBlank() }
        val chapters = mutableListOf<BookChapter>()

        if (rawParts.size > 1) {
            rawParts.forEach { part ->
                val title = HtmlBlockExtractor.extractTitle(part) ?: "第 ${chapters.size + 1} 章"
                val chapter = HtmlBlockExtractor.toChapter(chapters.size, title, part)
                if (chapter.plainText.isNotBlank()) {
                    chapters += chapter.copy(index = chapters.size)
                }
            }
        } else {
            val single = HtmlBlockExtractor.toChapter(0, fallbackTitle, html)
            if (single.plainText.length > 15_000) {
                // 长文本按约 12,000 字拆分，避免单章过长
                var idx = 0
                val blocks = single.blocks
                var bucket = mutableListOf<com.moread.app.core.model.ContentBlock>()
                val plain = StringBuilder()
                for (b in blocks) {
                    val t = when (b) {
                        is com.moread.app.core.model.ContentBlock.Heading -> b.text
                        is com.moread.app.core.model.ContentBlock.Paragraph -> b.text
                        is com.moread.app.core.model.ContentBlock.Divider -> "────────"
                    }
                    if (plain.isNotEmpty()) plain.append('\n')
                    val start = plain.length
                    plain.append(t)
                    bucket += when (b) {
                        is com.moread.app.core.model.ContentBlock.Heading -> b.copy(charStart = start)
                        is com.moread.app.core.model.ContentBlock.Paragraph -> b.copy(charStart = start)
                        is com.moread.app.core.model.ContentBlock.Divider -> b.copy(charStart = start)
                    }
                    if (plain.length >= 12_000) {
                        val title = bucket.filterIsInstance<com.moread.app.core.model.ContentBlock.Heading>()
                            .firstOrNull()?.text ?: "第 ${idx + 1} 部分"
                        chapters += BookChapter(idx++, title, bucket, plain.toString())
                        bucket = mutableListOf()
                        plain.clear()
                    }
                }
                if (bucket.isNotEmpty()) {
                    chapters += BookChapter(idx, "第 ${idx + 1} 部分", bucket, plain.toString())
                }
            } else {
                chapters += single
            }
        }

        if (chapters.isEmpty()) {
            chapters += BookChapter(
                0,
                fallbackTitle,
                listOf(com.moread.app.core.model.ContentBlock.Paragraph("（未提取到可阅读文本，可能为纯图像版或不支持的 KF8 压缩格式）", 0)),
                "（未提取到可阅读文本）"
            )
        }
        return chapters
    }

    /** 去除 MOBI 记录尾部多字节重叠 / extra data bytes */
    private fun trimTrailingEntries(record: ByteArray, trailingFlags: Int): ByteArray {
        var size = record.size
        var flags = trailingFlags shr 1
        while (flags != 0 && size > 0) {
            if ((flags and 1) != 0) {
                var num = 0
                var shift = 0
                var i = size - 1
                while (i >= 0 && shift < 28) {
                    val b = record[i].toInt() and 0xFF
                    num = num or ((b and 0x7F) shl shift)
                    shift += 7
                    i--
                    if ((b and 0x80) != 0) break
                }
                size = (size - num).coerceAtLeast(0)
            }
            flags = flags shr 1
        }
        if ((trailingFlags and 1) != 0 && size > 0) {
            val overlap = record[size - 1].toInt() and 0x03
            size = (size - overlap - 1).coerceAtLeast(0)
        }
        return if (size == record.size) record else record.copyOf(size)
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isJpg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()
        val isGif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte()
        return isJpg || isPng || isGif
    }

    companion object {
        /** PalmDOC LZ77 标准解压算法 */
        fun decompressPalmDocLz77(input: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(input.size * 2)
            var i = 0
            while (i < input.size) {
                val c = input[i++].toInt() and 0xFF
                when {
                    c == 0 -> out.write(0)
                    c in 1..8 -> {
                        val end = minOf(i + c, input.size)
                        out.write(input, i, end - i)
                        i = end
                    }
                    c in 0x09..0x7F -> out.write(c)
                    c in 0x80..0xBF -> {
                        if (i >= input.size) break
                        val next = input[i++].toInt() and 0xFF
                        val pair = ((c and 0x3F) shl 8) or next
                        val distance = pair shr 3
                        val length = (pair and 0x07) + 3
                        if (distance <= 0) continue
                        val current = out.toByteArray()
                        val start = current.size - distance
                        if (start < 0) continue
                        val temp = ByteArray(length)
                        for (k in 0 until length) {
                            val srcIdx = start + k
                            temp[k] = if (srcIdx < current.size) {
                                current[srcIdx]
                            } else {
                                temp[srcIdx - current.size]
                            }
                        }
                        out.write(temp)
                    }
                    else -> {
                        out.write(' '.code)
                        out.write(c xor 0x80)
                    }
                }
            }
            return out.toByteArray()
        }

        private fun readUInt16(data: ByteArray, offset: Int): Int =
            ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

        private fun readUInt32(data: ByteArray, offset: Int): Long =
            ((data[offset].toLong() and 0xFF) shl 24) or
                ((data[offset + 1].toLong() and 0xFF) shl 16) or
                ((data[offset + 2].toLong() and 0xFF) shl 8) or
                (data[offset + 3].toLong() and 0xFF)

        private fun readAscii(data: ByteArray, offset: Int, len: Int): String =
            if (offset + len <= data.size) String(data, offset, len, Charsets.ISO_8859_1) else ""

        private fun readNullTerminatedAscii(data: ByteArray, offset: Int, maxLen: Int): String {
            val end = minOf(data.size, offset + maxLen)
            var idx = offset
            while (idx < end && data[idx] != 0.toByte()) idx++
            return String(data, offset, idx - offset, Charsets.ISO_8859_1).trim()
        }
    }
}
