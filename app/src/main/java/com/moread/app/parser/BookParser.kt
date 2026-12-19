package com.moread.app.parser

import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ParsedBook
import java.io.File

/** 统一解析器异常，携带面向用户的中文说明 */
class BookParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface BookParser {
    val supportedFormats: Set<BookFormat>

    /** 仅解析元数据与封面（导入书架时快速调用，避免大文件卡顿） */
    fun parseMetadata(file: File, fallbackTitle: String): ParsedBook =
        parse(file, fallbackTitle)

    /** 完整解析章节/目录/页码 */
    fun parse(file: File, fallbackTitle: String): ParsedBook
}

/** 通用文件头嗅探，在扩展名缺失或误改时兜底识别格式 */
object FormatMagicSniffer {
    fun detectFormat(file: File, fileName: String): BookFormat? {
        BookFormat.fromFileName(fileName)?.let { return it }
        val header = readHeader(file, 96)
        if (header.size < 4) return null

        val ascii = String(header, Charsets.ISO_8859_1)
        return when {
            ascii.startsWith("%PDF-") -> BookFormat.PDF
            ascii.startsWith("AT&TFORM") -> BookFormat.DJVU
            ascii.startsWith("Rar!") -> BookFormat.CBR
            ascii.startsWith("{\\rtf") -> BookFormat.RTF
            header.size >= 68 && (
                ascii.substring(60, 68) == "BOOKMOBI" ||
                    ascii.substring(60, 68) == "TEXtREAd"
                ) -> BookFormat.MOBI
            ascii.trimStart().startsWith("<?xml") && ascii.contains("FictionBook", ignoreCase = true) -> BookFormat.FB2
            ascii.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
                ascii.trimStart().startsWith("<html", ignoreCase = true) -> BookFormat.HTML
            header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() -> sniffZipFormat(file)
            else -> null
        }
    }

    private fun sniffZipFormat(file: File): BookFormat? = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            when {
                zip.getEntry("META-INF/container.xml") != null -> BookFormat.EPUB
                zip.getEntry("word/document.xml") != null -> BookFormat.DOCX
                zip.entries().toList().any { it.name.lowercase().endsWith(".fb2") } -> BookFormat.FB2
                zip.entries().toList().any { isImageEntry(it.name) } -> BookFormat.CBZ
                else -> null
            }
        }
    }.getOrNull()

    fun isImageEntry(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".gif") || lower.endsWith(".bmp")
    }

    private fun readHeader(file: File, maxLen: Int): ByteArray = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(maxLen)
            val n = input.read(buf)
            if (n <= 0) ByteArray(0) else buf.copyOf(n)
        }
    }.getOrDefault(ByteArray(0))
}
