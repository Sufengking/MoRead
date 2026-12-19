package com.moread.app

import com.moread.app.parser.DjVuBookParser
import com.moread.app.parser.MobiBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MobiPalmDocDecompressorTest {

    @Test
    fun decompressesLiteralBackrefAndSpaceEncodedBytes() {
        // "Hello " + 回溯拷贝 "Hello" (dist=6, len=5 -> pair = (6 shl 3) or 2 = 50) + 空格+'a' (0x80 xor 0x61 = 0xE1)
        val encoded = byteArrayOf(
            'H'.code.toByte(), 'e'.code.toByte(), 'l'.code.toByte(), 'l'.code.toByte(), 'o'.code.toByte(), ' '.code.toByte(),
            0x80.toByte(), 50.toByte(),
            0xE1.toByte()
        )
        val out = MobiBookParser.decompressPalmDocLz77(encoded).toString(Charsets.ISO_8859_1)
        assertEquals("Hello Hello a", out)
    }

    @Test
    fun inspectsValidDjVuContainerWithTextLayer() {
        val text = "Hello DjVu".toByteArray(Charsets.UTF_8)
        val txtaPayload = ByteArrayOutputStream().apply {
            write(0)
            write(0)
            write(text.size)
            write(text)
        }.toByteArray()

        val bytes = ByteArrayOutputStream().apply {
            write("AT&TFORM".toByteArray(Charsets.ISO_8859_1))
            val totalSize = 4 + 8 + txtaPayload.size
            write((totalSize shr 24) and 0xFF)
            write((totalSize shr 16) and 0xFF)
            write((totalSize shr 8) and 0xFF)
            write(totalSize and 0xFF)
            write("DJVU".toByteArray(Charsets.ISO_8859_1))
            write("TXTa".toByteArray(Charsets.ISO_8859_1))
            write((txtaPayload.size shr 24) and 0xFF)
            write((txtaPayload.size shr 16) and 0xFF)
            write((txtaPayload.size shr 8) and 0xFF)
            write(txtaPayload.size and 0xFF)
            write(txtaPayload)
        }.toByteArray()

        val info = DjVuBookParser.inspectDjVuContainer(bytes)
        assertNotNull(info)
        assertEquals("DJVU", info!!.formType)
        assertEquals(1, info.pageCount)
        assertTrue(info.textChunks.first().contains("Hello DjVu"))
    }
}
