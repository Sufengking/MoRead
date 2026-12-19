package com.moread.app.core.util

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 离线文本编码探测器。
 * 优先级：BOM -> XML/HTML 声明 -> 严格 UTF-8 校验 -> GB18030 / Big5 启发式判断 -> ISO-8859-1。
 */
object CharsetDetector {

    private val metaCharsetRegex = Regex(
        """charset\s*=\s*["']?([A-Za-z0-9._-]+)["']?""",
        RegexOption.IGNORE_CASE
    )
    private val xmlEncodingRegex = Regex(
        """encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""",
        RegexOption.IGNORE_CASE
    )

    fun detect(bytes: ByteArray): Charset {
        if (bytes.isEmpty()) return Charsets.UTF_8

        // 1. BOM 检测
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) return Charsets.UTF_8

        if (bytes.size >= 4 &&
            bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            bytes[2] == 0xFE.toByte() && bytes[3] == 0xFF.toByte()
        ) return Charset.forName("UTF-32BE")

        if (bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()
        ) return Charset.forName("UTF-32LE")

        if (bytes.size >= 2 &&
            bytes[0] == 0xFE.toByte() &&
            bytes[1] == 0xFF.toByte()
        ) return Charsets.UTF_16BE

        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte()
        ) return Charsets.UTF_16LE

        // 2. HTML / XML 头部声明
        val headSampleLen = minOf(bytes.size, 2048)
        val asciiHead = String(bytes, 0, headSampleLen, Charsets.ISO_8859_1)
        val declared = xmlEncodingRegex.find(asciiHead)?.groupValues?.getOrNull(1)
            ?: metaCharsetRegex.find(asciiHead)?.groupValues?.getOrNull(1)
        if (!declared.isNullOrBlank()) {
            val normalized = normalizeCharsetName(declared)
            runCatching { Charset.forName(normalized) }.getOrNull()?.let { return it }
        }

        // 3. 严格 UTF-8 验证（采样最多 64KB，兼顾速度与准确率）
        val sampleLen = minOf(bytes.size, 65536)
        if (isValidUtf8(bytes, sampleLen)) {
            return Charsets.UTF_8
        }

        // 4. 中文传统编码：优先 GB18030（超集，兼容 GBK 与 GB2312），与 Big5 做简单频次对比
        val hasNullPairs = looksLikeUtf16WithoutBom(bytes, sampleLen)
        if (hasNullPairs == 1) return Charsets.UTF_16BE
        if (hasNullPairs == -1) return Charsets.UTF_16LE

        val gbScore = scoreChineseCharset(bytes, sampleLen, "GB18030")
        val big5Score = scoreChineseCharset(bytes, sampleLen, "Big5")
        return when {
            gbScore >= big5Score && gbScore > 0 -> runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
            big5Score > gbScore && big5Score > 0 -> runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.UTF_8)
            else -> runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.ISO_8859_1)
        }
    }

    fun decode(bytes: ByteArray): String {
        val charset = detect(bytes)
        val raw = String(bytes, charset)
        return raw.removePrefix("\uFEFF")
    }

    private fun normalizeCharsetName(name: String): String = when (name.lowercase()) {
        "gb2312", "gbk", "cp936", "ms936" -> "GB18030"
        "utf8" -> "UTF-8"
        "utf16" -> "UTF-16"
        "latin1" -> "ISO-8859-1"
        else -> name
    }

    private fun isValidUtf8(bytes: ByteArray, length: Int): Boolean {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            // 若在边界截断了多字节字符，往回退最多 3 字节避免误判
            var end = length
            while (end > 0 && end < bytes.size && (bytes[end].toInt() and 0xC0) == 0x80) {
                end--
            }
            decoder.decode(ByteBuffer.wrap(bytes, 0, end))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    private fun looksLikeUtf16WithoutBom(bytes: ByteArray, length: Int): Int {
        if (length < 8) return 0
        var evenZeros = 0
        var oddZeros = 0
        val pairs = length / 2
        for (i in 0 until pairs) {
            if (bytes[i * 2] == 0.toByte()) evenZeros++
            if (bytes[i * 2 + 1] == 0.toByte()) oddZeros++
        }
        return when {
            evenZeros > pairs * 0.3 && oddZeros < pairs * 0.05 -> 1 // UTF-16BE
            oddZeros > pairs * 0.3 && evenZeros < pairs * 0.05 -> -1 // UTF-16LE
            else -> 0
        }
    }

    private fun scoreChineseCharset(bytes: ByteArray, length: Int, charsetName: String): Int {
        val charset = runCatching { Charset.forName(charsetName) }.getOrNull() ?: return -1
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val text = runCatching {
            decoder.decode(ByteBuffer.wrap(bytes, 0, length)).toString()
        }.getOrNull() ?: return -1

        var score = 0
        val commonSimplified = "的一是在不了有和人这中大为上个国我以要他时来用们生到作地于出就分对成会可主发年动同工也能下过子说产种面而方后多定行学法所民得经十三之进着等部度家电力里如水化高自二理起小物现实加量都两体制机当使点从业本去把性好应开它合还因由其些然前外天政四日那社义事平形相全表间样与关各重新线内数正心反你明看原又么利比或但质气第向道命此变条只没结解问意建月公无系军很情者最立代想已通并提直题党程展五果料象员革位入常文总次品式活设及管特件长求老头基资边流路级少图山统接知较将组见计别她手角期根论运农指几九区强放决西被干做必战先回则任取据处队南给色光门即保治北造百规热领七海口东导器压志世金增争济阶油思术极交受联什认六共权收证改清己美再采转更单风切打白教速花带安场身车例真务具万每目至达走积示议声报斗完类八离华名确才科张信马节话米整空元况今集温传土许步群广石记需段研界拉林律叫且究观越织装影算低持音众书布复容儿须际商非验连断深难近矿千周委素技备半办青省列习响约支般史感劳便团往酸历市克何除消构府称太准精值号率族维划选标写存候毛亲快效斯院查江型眼王按格养易置派层片始却专状育厂京识适属圆包火住调满县局照参红细引听该铁价严"
        for (ch in text) {
            when {
                ch == '\uFFFD' -> score -= 5
                ch in commonSimplified -> score += 2
                ch in '\u4E00'..'\u9FFF' -> score += 1
                ch in "，。！？；：、“”‘’（）《》【】" -> score += 2
            }
        }
        return score
    }
}
