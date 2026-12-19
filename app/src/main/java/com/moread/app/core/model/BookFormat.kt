package com.moread.app.core.model

import kotlinx.serialization.Serializable

/**
 * Finn阅 支持的全部电子书格式。
 * 区分三种渲染模式：
 * - TEXT：流式文本排版（支持自由调字号、行距、主题、滚动/分页、TTS 语音朗读）
 * - PDF：原版版式渲染（PdfRenderer 高清绘制 + PDFBox 文本提取供搜索与 TTS）
 * - COMIC：图片漫画归档（CBZ/CBR 流式缩放解码 + 多方向翻页）
 * - DJVU：DjVu 文档容器（元数据与 TXTa 文本层解析 + 可选 DjVuLibre NDK 渲染）
 */
enum class RenderKind {
    TEXT,
    PDF,
    COMIC,
    DJVU
}

@Serializable
enum class BookFormat(
    val displayName: String,
    val extensions: List<String>,
    val mimeTypes: List<String>,
    val renderKind: RenderKind,
    val supportsTts: Boolean,
    val supportsReflow: Boolean,
    val note: String
) {
    EPUB(
        displayName = "EPUB",
        extensions = listOf("epub"),
        mimeTypes = listOf("application/epub+zip"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "完整支持目录、封面、章节排版、搜索与语音朗读"
    ),
    PDF(
        displayName = "PDF",
        extensions = listOf("pdf"),
        mimeTypes = listOf("application/pdf"),
        renderKind = RenderKind.PDF,
        supportsTts = true,
        supportsReflow = false,
        note = "原生 PdfRenderer 渲染并支持缩放；支持提取文字用于搜索与语音朗读"
    ),
    TXT(
        displayName = "TXT",
        extensions = listOf("txt"),
        mimeTypes = listOf("text/plain"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "自动识别 UTF-8 / UTF-16 / GB18030 / Big5 编码与智能分章"
    ),
    AZW3(
        displayName = "AZW3",
        extensions = listOf("azw3", "kf8"),
        mimeTypes = listOf("application/vnd.amazon.ebook"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "内置纯 Kotlin PalmDOC/KF8 解析器（仅限无 DRM 书籍）"
    ),
    AZW(
        displayName = "AZW",
        extensions = listOf("azw"),
        mimeTypes = listOf("application/vnd.amazon.ebook"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "内置纯 Kotlin PalmDOC/MOBI 解析器（仅限无 DRM 书籍）"
    ),
    MOBI(
        displayName = "MOBI",
        extensions = listOf("mobi", "prc"),
        mimeTypes = listOf("application/x-mobipocket-ebook"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "支持未压缩与 PalmDOC LZ77 解压、封面与 EXTH 元数据（无 DRM）"
    ),
    FB2(
        displayName = "FB2",
        extensions = listOf("fb2"),
        mimeTypes = listOf("application/x-fictionbook+xml"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "支持 .fb2 与 .fb2.zip，提取简介、封面、嵌套章节目录"
    ),
    CBZ(
        displayName = "CBZ",
        extensions = listOf("cbz"),
        mimeTypes = listOf("application/vnd.comicbook+zip"),
        renderKind = RenderKind.COMIC,
        supportsTts = false,
        supportsReflow = false,
        note = "ZIP 漫画归档，自然序分页、LRU 内存缓存与双指缩放"
    ),
    CBR(
        displayName = "CBR",
        extensions = listOf("cbr"),
        mimeTypes = listOf("application/vnd.comicbook-rar"),
        renderKind = RenderKind.COMIC,
        supportsTts = false,
        supportsReflow = false,
        note = "支持 RAR4 漫画归档（junrar）；RAR5 加密包会给出友好提示"
    ),
    DJVU(
        displayName = "DjVu",
        extensions = listOf("djvu", "djv"),
        mimeTypes = listOf("image/vnd.djvu", "image/x-djvu"),
        renderKind = RenderKind.DJVU,
        supportsTts = true,
        supportsReflow = false,
        note = "解析容器元数据与 TXTa 文本层；扫描图像渲染需接入可选 DjVuLibre NDK"
    ),
    HTML(
        displayName = "HTML",
        extensions = listOf("html", "htm", "xhtml"),
        mimeTypes = listOf("text/html", "application/xhtml+xml"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "基于 Jsoup 解析标题目录、段落、列表、引用与表格"
    ),
    DOCX(
        displayName = "DOCX",
        extensions = listOf("docx"),
        mimeTypes = listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "完整解析 Word 标题样式目录、段落、粗斜体与表格"
    ),
    MARKDOWN(
        displayName = "MD",
        extensions = listOf("md", "markdown"),
        mimeTypes = listOf("text/markdown"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "扩展支持：自动识别标题生成目录、代码块与引用"
    ),
    RTF(
        displayName = "RTF",
        extensions = listOf("rtf"),
        mimeTypes = listOf("application/rtf"),
        renderKind = RenderKind.TEXT,
        supportsTts = true,
        supportsReflow = true,
        note = "扩展支持：提取 RTF 正文文本与 Unicode/十六进制中文字符"
    );

    companion object {
        fun fromFileName(fileName: String): BookFormat? {
            val lower = fileName.lowercase()
            if (lower.endsWith(".fb2.zip")) return FB2
            val ext = lower.substringAfterLast('.', missingDelimiterValue = "")
            if (ext.isEmpty()) return null
            return entries.firstOrNull { ext in it.extensions }
        }

        fun fromMimeType(mimeType: String?): BookFormat? {
            if (mimeType.isNullOrBlank()) return null
            val normalized = mimeType.substringBefore(';').trim().lowercase()
            return entries.firstOrNull { normalized in it.mimeTypes }
        }

        /** SAF 打开文件选择器时放行任意 MIME 类型以兼容部分文件管理器 */
        val safMimeTypes: Array<String> = arrayOf("*/*")
    }
}
