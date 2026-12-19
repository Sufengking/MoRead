package com.moread.app.parser

import com.github.junrar.Archive
import com.github.junrar.rarfile.FileHeader
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.NaturalOrderComparator
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * CBR (RAR 漫画包) 解析器：
 * 通过纯 Java 库 junrar 原生读取 RAR4 漫画归档；
 * 若遇到 RAR5 或加密包，给出清晰中文提示并建议转为 CBZ/RAR4。
 */
class CbrBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.CBR)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("CBR 文件不存在：${file.name}")
        return try {
            Archive(file).use { archive ->
                if (archive.isEncrypted) {
                    throw BookParseException("该 CBR 漫画包已加密受密码保护，暂无法打开。")
                }
                val headers = archive.fileHeaders
                    .filter { !it.isDirectory && FormatMagicSniffer.isImageEntry(it.fileName) }
                    .sortedWith { a, b -> NaturalOrderComparator.compare(a.fileName, b.fileName) }
                if (headers.isEmpty()) {
                    throw BookParseException("CBR 归档中未找到图片页面（若为 RAR5 格式，建议解压重打包为 CBZ 后导入）。")
                }
                val coverBytes = readHeaderBytes(archive, headers.first())
                val names = headers.map { it.fileName }
                val coverExt = names.first().substringAfterLast('.', "jpg").lowercase()
                val toc = names.mapIndexed { idx, _ -> TocItem("第 ${idx + 1} 页", idx) }
                ParsedBook(
                    title = fallbackTitle,
                    author = "漫画归档",
                    description = "CBR 漫画 · 共 ${names.size} 页",
                    coverBytes = coverBytes,
                    coverExtension = coverExt,
                    pageCount = names.size,
                    comicEntries = names,
                    toc = toc
                )
            }
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException("解析 CBR 失败：当前内置引擎支持 RAR4，若此文件为 RAR5 格式请转换为 CBZ 后重试（${e.message ?: "未知错误"}）。", e)
        }
    }

    fun readEntryBytes(file: File, entryName: String): ByteArray? = runCatching {
        Archive(file).use { archive ->
            val header = archive.fileHeaders.firstOrNull { it.fileName == entryName } ?: return@use null
            readHeaderBytes(archive, header)
        }
    }.getOrNull()

    private fun readHeaderBytes(archive: Archive, header: FileHeader): ByteArray? = runCatching {
        val out = ByteArrayOutputStream()
        archive.extractFile(header, out)
        out.toByteArray()
    }.getOrNull()
}
