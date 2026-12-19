package com.moread.app.parser

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.moread.app.core.model.BookChapter
import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ContentBlock
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * PDF 解析器：
 * - 页面视觉渲染由 Android 原生 PdfRenderer 承担（零额外 C++ 体积，清晰高效）
 * - 元数据与文本提取（用于书内全文搜索与 TTS 语音朗读）由 pdfbox-android 提供
 */
class PdfBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.PDF)

    override fun parseMetadata(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("PDF 文件不存在：${file.name}")
        return try {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use {
                PdfRenderer(it).use { renderer ->
                    val count = renderer.pageCount
                    val coverBytes = if (count > 0) renderThumbnail(renderer, 0) else null
                    val meta = readPdfBoxMeta(file)
                    ParsedBook(
                        title = meta.first?.takeIf { s -> s.isNotBlank() } ?: fallbackTitle,
                        author = meta.second?.takeIf { s -> s.isNotBlank() } ?: "未知作者",
                        description = "PDF 文档 · 共 $count 页",
                        coverBytes = coverBytes,
                        coverExtension = "png",
                        pageCount = count
                    )
                }
            }
        } catch (e: SecurityException) {
            throw BookParseException("该 PDF 已加密受密码保护，暂无法打开。", e)
        } catch (e: Exception) {
            throw BookParseException("无法解析 PDF 文件：${e.message ?: "文件可能已损坏"}", e)
        }
    }

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        val meta = parseMetadata(file, fallbackTitle)
        val toc = (0 until meta.pageCount).map {
            TocItem(title = "第 ${it + 1} 页", chapterIndex = it)
        }
        return meta.copy(toc = toc)
    }

    /** 按需提取单页文本（用于 PDF 语音朗读与搜索，避免大文件启动慢） */
    fun extractPageText(file: File, pageIndex: Int): String = runCatching {
        PDDocument.load(file).use { doc ->
            if (pageIndex !in 0 until doc.numberOfPages) return@use ""
            val stripper = PDFTextStripper().apply {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
            }
            stripper.getText(doc).trim()
        }
    }.getOrDefault("")

    /** 全文提取（供书内搜索使用，按页上限保护） */
    fun extractAllPagesAsChapters(file: File, maxPages: Int = 300): List<BookChapter> = runCatching {
        PDDocument.load(file).use { doc ->
            val count = minOf(doc.numberOfPages, maxPages)
            (0 until count).map { idx ->
                val stripper = PDFTextStripper().apply {
                    startPage = idx + 1
                    endPage = idx + 1
                }
                val text = stripper.getText(doc).trim()
                BookChapter(
                    index = idx,
                    title = "第 ${idx + 1} 页",
                    blocks = if (text.isBlank()) emptyList() else listOf(ContentBlock.Paragraph(text, 0)),
                    plainText = text
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun readPdfBoxMeta(file: File): Pair<String?, String?> = runCatching {
        PDDocument.load(file).use { doc ->
            val info = doc.documentInformation
            info?.title to info?.author
        }
    }.getOrDefault(null to null)

    private fun renderThumbnail(renderer: PdfRenderer, pageIndex: Int): ByteArray? = runCatching {
        renderer.openPage(pageIndex).use { page ->
            val maxW = 360
            val scale = maxW.toFloat() / page.width.coerceAtLeast(1)
            val h = (page.height * scale).toInt().coerceIn(100, 600)
            val bmp = Bitmap.createBitmap(maxW, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            bmp.recycle()
            out.toByteArray()
        }
    }.getOrNull()
}
