package com.moread.app

import com.moread.app.core.util.NaturalOrderComparator
import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderComparatorTest {

    @Test
    fun sortsComicPagesNumerically() {
        val pages = listOf("page_10.jpg", "page_2.jpg", "page_1.jpg", "page_20.jpg", "page_03.jpg")
        val sorted = pages.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf("page_1.jpg", "page_2.jpg", "page_03.jpg", "page_10.jpg", "page_20.jpg"),
            sorted
        )
    }
}
