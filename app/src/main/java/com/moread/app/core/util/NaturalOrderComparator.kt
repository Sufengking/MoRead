package com.moread.app.core.util

/**
 * 自然序字符串比较器。
 * 用于 CBZ/CBR 漫画图片排序，确保 page_2.jpg 排在 page_10.jpg 之前。
 */
object NaturalOrderComparator : Comparator<String> {
    private val tokenRegex = Regex("""(\d+|\D+)""")

    override fun compare(a: String, b: String): Int {
        val tokensA = tokenRegex.findAll(a.lowercase()).map { it.value }.toList()
        val tokensB = tokenRegex.findAll(b.lowercase()).map { it.value }.toList()
        val count = minOf(tokensA.size, tokensB.size)

        for (i in 0 until count) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            if (ta == tb) continue
            val isNumA = ta[0].isDigit()
            val isNumB = tb[0].isDigit()
            if (isNumA && isNumB) {
                val strippedA = ta.trimStart('0').ifEmpty { "0" }
                val strippedB = tb.trimStart('0').ifEmpty { "0" }
                val lenCmp = strippedA.length.compareTo(strippedB.length)
                if (lenCmp != 0) return lenCmp
                val valCmp = strippedA.compareTo(strippedB)
                if (valCmp != 0) return valCmp
                val rawLenCmp = ta.length.compareTo(tb.length)
                if (rawLenCmp != 0) return rawLenCmp
            } else {
                val cmp = ta.compareTo(tb)
                if (cmp != 0) return cmp
            }
        }
        return tokensA.size.compareTo(tokensB.size)
    }
}
