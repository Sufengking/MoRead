package com.moread.app.parser

import com.moread.app.core.model.BookFormat

/** 解析器注册工厂，按 BookFormat 分派 */
class BookParserFactory {
    val textParser = TextBookParser()
    val epubParser = EpubBookParser()
    val htmlParser = HtmlBookParser()
    val markdownParser = MarkdownBookParser()
    val rtfParser = RtfBookParser()
    val fb2Parser = Fb2BookParser()
    val docxParser = DocxBookParser()
    val mobiParser = MobiBookParser()
    val pdfParser = PdfBookParser()
    val cbzParser = CbzBookParser()
    val cbrParser = CbrBookParser()
    val djVuParser = DjVuBookParser()

    private val allParsers: List<BookParser> = listOf(
        textParser,
        epubParser,
        htmlParser,
        markdownParser,
        rtfParser,
        fb2Parser,
        docxParser,
        mobiParser,
        pdfParser,
        cbzParser,
        cbrParser,
        djVuParser
    )

    fun parserFor(format: BookFormat): BookParser =
        allParsers.first { format in it.supportedFormats }
}
