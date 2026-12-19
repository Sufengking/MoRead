package com.moread.app

import com.moread.app.parser.CbzBookParser
import com.moread.app.parser.DocxBookParser
import com.moread.app.parser.EpubBookParser
import com.moread.app.parser.Fb2BookParser
import com.moread.app.parser.HtmlBookParser
import com.moread.app.parser.MarkdownBookParser
import com.moread.app.parser.RtfBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MultiFormatParsersTest {

    @Test
    fun parsesMinimalEpub() {
        val file = File.createTempFile("book", ".epub")
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                zip.writeEntry("mimetype", "application/epub+zip")
                zip.writeEntry(
                    "META-INF/container.xml",
                    """<?xml version="1.0"?><container version="1.0"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
                )
                zip.writeEntry(
                    "OEBPS/content.opf",
                    """
                    <package xmlns="http://www.idpf.org/2007/opf">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>山海经选</dc:title>
                        <dc:creator>佚名</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine><itemref idref="ch1"/></spine>
                    </package>
                    """.trimIndent()
                )
                zip.writeEntry(
                    "OEBPS/ch1.xhtml",
                    "<html><head><title>南山经</title></head><body><h1>南山经</h1><p>南山经之首曰鹊山。</p></body></html>"
                )
            }
            val parsed = EpubBookParser().parse(file, "fallback")
            assertEquals("山海经选", parsed.title)
            assertEquals("佚名", parsed.author)
            assertEquals(1, parsed.chapters.size)
            assertTrue(parsed.chapters.first().plainText.contains("鹊山"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesFb2Document() {
        val file = File.createTempFile("sample", ".fb2")
        try {
            file.writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
                  <description>
                    <title-info>
                      <book-title>FB2 测试书</book-title>
                      <author><first-name>张</first-name><last-name>三</last-name></author>
                    </title-info>
                  </description>
                  <body>
                    <section>
                      <title><p>第一章</p></title>
                      <p>这是一段 FictionBook 正文。</p>
                    </section>
                  </body>
                </FictionBook>
                """.trimIndent()
            )
            val parsed = Fb2BookParser().parse(file, "fallback")
            assertEquals("FB2 测试书", parsed.title)
            assertEquals("张 三", parsed.author)
            assertTrue(parsed.chapters.first().plainText.contains("FictionBook"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesDocxDocument() {
        val file = File.createTempFile("sample", ".docx")
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                zip.writeEntry(
                    "docProps/core.xml",
                    """<?xml version="1.0"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>DOCX 文档</dc:title><dc:creator>李四</dc:creator></cp:coreProperties>"""
                )
                zip.writeEntry(
                    "word/document.xml",
                    """
                    <?xml version="1.0"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>引言</w:t></w:r></w:p>
                        <w:p><w:r><w:t>这是 Word 文档正文内容。</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                    """.trimIndent()
                )
            }
            val parsed = DocxBookParser().parse(file, "fallback")
            assertEquals("DOCX 文档", parsed.title)
            assertEquals("李四", parsed.author)
            assertTrue(parsed.chapters.first().plainText.contains("Word 文档正文"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesCbzEntriesInNaturalOrder() {
        val file = File.createTempFile("comic", ".cbz")
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                zip.writeEntry("ch1/10.jpg", "ten")
                zip.writeEntry("ch1/2.jpg", "two")
                zip.writeEntry("ch1/1.jpg", "one")
            }
            val parsed = CbzBookParser().parse(file, "漫画")
            assertEquals(listOf("ch1/1.jpg", "ch1/2.jpg", "ch1/10.jpg"), parsed.comicEntries)
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesHtmlMarkdownAndRtf() {
        val htmlFile = File.createTempFile("sample", ".html")
        val mdFile = File.createTempFile("sample", ".md")
        val rtfFile = File.createTempFile("sample", ".rtf")
        try {
            htmlFile.writeText("<html><head><title>网页书</title></head><body><h1>章节一</h1><p>正文段落。</p></body></html>")
            val htmlParsed = HtmlBookParser().parse(htmlFile, "fallback")
            assertEquals("网页书", htmlParsed.title)
            assertTrue(htmlParsed.chapters.first().plainText.contains("正文段落"))

            mdFile.writeText("# 标题一\n\n这是 **Markdown** 内容。")
            val mdParsed = MarkdownBookParser().parse(mdFile, "fallback")
            assertTrue(mdParsed.chapters.first().plainText.contains("Markdown"))

            rtfFile.writeText("""{\rtf1\ansi {\fonttbl{\f0 Arial;}} Hello \par World\par}""")
            val rtfParsed = RtfBookParser().parse(rtfFile, "fallback")
            assertTrue(rtfParsed.chapters.first().plainText.contains("Hello"))
            assertTrue(rtfParsed.chapters.first().plainText.contains("World"))
        } finally {
            htmlFile.delete()
            mdFile.delete()
            rtfFile.delete()
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
