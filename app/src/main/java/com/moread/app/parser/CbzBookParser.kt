package com.moread.app.parser

import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.NaturalOrderComparator
import java.io.File
import java.util.zip.ZipFile

/**
 * CBZ (ZIP 漫画包) 解析器：
 * 按自然序排序全部图片页，提取第一页作为封面，阅读时按需流式读取。
 */
class CbzBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.CBZ)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("CBZ 文件不存在：${file.name}")
        return try {
            ZipFile(file).use { zip ->
                val entries = zip.entries().toList()
                    .filter { !it.isDirectory && FormatMagicSniffer.isImageEntry(it.name) && !it.name.contains("__MACOSX") }
                    .map { it.name }
                    .sortedWith(NaturalOrderComparator)
                if (entries.isEmpty()) {
                    throw BookParseException("CBZ 压缩包中未找到图片页面")
                }
                val firstEntry = zip.getEntry(entries.first())
                val coverBytes = firstEntry?.let { zip.getInputStream(it).use { s -> s.readBytes() } }
                val coverExt = entries.first().substringAfterLast('.', "jpg").lowercase()
                val toc = entries.mapIndexed { idx, _ -> TocItem("第 ${idx + 1} 页", idx) }
                ParsedBook(
                    title = fallbackTitle,
                    author = "漫画归档",
                    description = "CBZ 漫画 · 共 ${entries.size} 页",
                    coverBytes = coverBytes,
                    coverExtension = coverExt,
                    pageCount = entries.size,
                    comicEntries = entries,
                    toc = toc
                )
            }
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException("解析 CBZ 失败：${e.message ?: "文件可能已损坏"}", e)
        }
    }

    fun readEntryBytes(file: File, entryName: String): ByteArray? = runCatching {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(entryName) ?: return@use null
            zip.getInputStream(entry).use { it.readBytes() }
        }
    }.getOrNull()
}
