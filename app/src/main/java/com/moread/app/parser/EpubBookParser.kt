package com.moread.app.parser

import com.moread.app.core.model.BookFormat
import com.moread.app.core.model.ParsedBook
import com.moread.app.core.model.TocItem
import com.moread.app.core.util.CharsetDetector
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

/**
 * EPUB 2 / EPUB 3 解析器：
 * 解析 META-INF/container.xml -> OPF (metadata/manifest/spine) -> NCX / NAV 目录 -> 封面提取 -> XHTML 章节。
 */
class EpubBookParser : BookParser {
    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.EPUB)

    private data class ManifestItem(val id: String, val href: String, val mediaType: String, val properties: String)

    override fun parse(file: File, fallbackTitle: String): ParsedBook {
        if (!file.exists()) throw BookParseException("EPUB 文件不存在：${file.name}")
        return try {
            ZipFile(file).use { zip ->
                val opfPath = findOpfPath(zip)
                    ?: throw BookParseException("EPUB 缺少 container.xml 或 OPF 入口文件")
                val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
                val opfBytes = readZipEntry(zip, opfPath)
                    ?: throw BookParseException("无法读取 OPF 文件：$opfPath")
                val opfDoc = Jsoup.parse(CharsetDetector.decode(opfBytes), "", Parser.xmlParser())

                val title = opfDoc.selectFirst("metadata > dc\\:title, dc\\:title, title")
                    ?.text()?.trim()?.takeIf { it.isNotBlank() } ?: fallbackTitle
                val author = opfDoc.select("metadata > dc\\:creator, dc\\:creator, creator")
                    .map { it.text().trim() }
                    .filter { it.isNotBlank() }
                    .joinToString(" / ")
                    .ifBlank { "未知作者" }
                val description = opfDoc.selectFirst("metadata > dc\\:description, dc\\:description")
                    ?.text()?.let { Jsoup.parse(it).text().trim() }
                    .orEmpty()

                val manifest = mutableMapOf<String, ManifestItem>()
                for (item in opfDoc.select("manifest > item, item")) {
                    val id = item.attr("id")
                    val href = item.attr("href")
                    if (id.isNotBlank() && href.isNotBlank()) {
                        manifest[id] = ManifestItem(
                            id = id,
                            href = resolveRelativePath(opfDir, href),
                            mediaType = item.attr("media-type").lowercase(),
                            properties = item.attr("properties").lowercase()
                        )
                    }
                }

                // 封面提取（兼容 EPUB3 properties="cover-image" 与 EPUB2 meta name="cover"）
                val coverItem = manifest.values.firstOrNull { "cover-image" in it.properties }
                    ?: opfDoc.selectFirst("meta[name=cover]")?.attr("content")?.let { manifest[it] }
                    ?: manifest.values.firstOrNull {
                        it.mediaType.startsWith("image/") && it.href.contains("cover", ignoreCase = true)
                    }
                val coverBytes = coverItem?.let { readZipEntry(zip, it.href) }
                val coverExt = coverItem?.href?.substringAfterLast('.', "jpg")?.lowercase() ?: "jpg"

                // Spine 顺序
                val spineRefs = opfDoc.select("spine > itemref, itemref")
                    .mapNotNull { manifest[it.attr("idref")] }
                    .filter { item ->
                        item.mediaType.contains("html") ||
                            item.mediaType.contains("xml") ||
                            item.href.endsWith(".xhtml", true) ||
                            item.href.endsWith(".html", true) ||
                            item.href.endsWith(".htm", true)
                    }

                if (spineRefs.isEmpty()) {
                    throw BookParseException("EPUB 中未找到可阅读的章节内容")
                }

                // 读取 NCX / NAV 目录标题映射
                val hrefToTitle = parseTocMap(zip, opfDoc, manifest, opfDir)
                val chapters = spineRefs.mapIndexedNotNull { idx, item ->
                    val raw = readZipEntry(zip, item.href) ?: return@mapIndexedNotNull null
                    val html = CharsetDetector.decode(raw)
                    val normalizedHref = item.href.substringBefore('#').lowercase()
                    val chapterTitle = hrefToTitle[normalizedHref]
                        ?: HtmlBlockExtractor.extractTitle(html)
                        ?: "第 ${idx + 1} 章"
                    HtmlBlockExtractor.toChapter(idx, chapterTitle, html)
                }.mapIndexed { idx, ch -> ch.copy(index = idx) }

                if (chapters.isEmpty()) {
                    throw BookParseException("EPUB 章节解析结果为空")
                }

                val toc = chapters.map { TocItem(title = it.title, chapterIndex = it.index, level = 0) }
                ParsedBook(
                    title = title,
                    author = author,
                    description = description,
                    coverBytes = coverBytes,
                    coverExtension = coverExt,
                    chapters = chapters,
                    toc = toc,
                    pageCount = chapters.size
                )
            }
        } catch (e: BookParseException) {
            throw e
        } catch (e: Exception) {
            throw BookParseException("解析 EPUB 失败：${e.message ?: "文件可能已损坏"}", e)
        }
    }

    private fun findOpfPath(zip: ZipFile): String? {
        val containerBytes = readZipEntry(zip, "META-INF/container.xml")
        if (containerBytes != null) {
            val doc = Jsoup.parse(CharsetDetector.decode(containerBytes), "", Parser.xmlParser())
            val path = doc.selectFirst("rootfile")?.attr("full-path")?.trim()
            if (!path.isNullOrBlank()) return path
        }
        return zip.entries().toList().firstOrNull { it.name.lowercase().endsWith(".opf") }?.name
    }

    private fun parseTocMap(
        zip: ZipFile,
        opfDoc: org.jsoup.nodes.Document,
        manifest: Map<String, ManifestItem>,
        opfDir: String
    ): Map<String, String> {
        val map = mutableMapOf<String, String>()

        // 1. EPUB3 nav 文档
        val navItem = manifest.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navBytes = readZipEntry(zip, navItem.href)
            if (navBytes != null) {
                val navDir = navItem.href.substringBeforeLast('/', missingDelimiterValue = "")
                val doc = Jsoup.parse(CharsetDetector.decode(navBytes))
                for (a in doc.select("nav[epub\\:type=toc] a, nav a")) {
                    val href = a.attr("href").substringBefore('#')
                    val label = a.text().trim()
                    if (href.isNotBlank() && label.isNotBlank()) {
                        val full = resolveRelativePath(navDir, href).lowercase()
                        map.putIfAbsent(full, label)
                    }
                }
            }
        }

        // 2. EPUB2 toc.ncx
        val ncxId = opfDoc.selectFirst("spine")?.attr("toc")
        val ncxItem = ncxId?.let { manifest[it] }
            ?: manifest.values.firstOrNull { it.mediaType.contains("dtbncx") || it.href.endsWith(".ncx", true) }
        if (ncxItem != null) {
            val ncxBytes = readZipEntry(zip, ncxItem.href)
            if (ncxBytes != null) {
                val ncxDir = ncxItem.href.substringBeforeLast('/', missingDelimiterValue = "")
                val doc = Jsoup.parse(CharsetDetector.decode(ncxBytes), "", Parser.xmlParser())
                for (point in doc.select("navPoint")) {
                    val label = point.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                    val src = point.selectFirst("content")?.attr("src")?.substringBefore('#').orEmpty()
                    if (label.isNotBlank() && src.isNotBlank()) {
                        val full = resolveRelativePath(ncxDir, src).lowercase()
                        map.putIfAbsent(full, label)
                    }
                }
            }
        }

        // 兜底：防止 OPF 目录未对齐
        if (opfDir.isNotEmpty() && map.isEmpty()) {
            return emptyMap()
        }
        return map
    }

    private fun readZipEntry(zip: ZipFile, path: String): ByteArray? {
        val decodedPath = runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        val entry = zip.getEntry(path)
            ?: zip.getEntry(decodedPath)
            ?: zip.entries().toList().firstOrNull {
                it.name.equals(path, ignoreCase = true) || it.name.equals(decodedPath, ignoreCase = true)
            }
            ?: return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    private fun resolveRelativePath(baseDir: String, relative: String): String {
        val clean = relative.substringBefore('#').replace('\\', '/')
        val combined = if (baseDir.isBlank() || clean.startsWith('/')) clean.trimStart('/') else "$baseDir/$clean"
        val parts = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }
}
