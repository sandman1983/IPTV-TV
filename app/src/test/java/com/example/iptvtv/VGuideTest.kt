package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class VGuideTest {
    private val h = 3_600_000L
    private val m = 60_000L
    private val day = 1_000L * 24 * h       // un minuit quelconque
    private fun p(a: Long, b: Long) = (day + a)..(day + b)

    // 18:30 journal, 19:55 météo, 20:05 film (1 h 45), 21:50 série, 23:35 nuit, puis le lendemain.
    private val l = listOf(
        p(18 * h + 30 * m, 19 * h + 55 * m), p(19 * h + 55 * m, 20 * h + 5 * m), p(20 * h + 5 * m, 21 * h + 50 * m),
        p(21 * h + 50 * m, 23 * h + 35 * m), p(23 * h + 35 * m, 30 * h), p(30 * h, 43 * h), p(44 * h, 46 * h), p(46 * h, 48 * h)
    )

    @Test fun `each moment opens on the right programme`() {
        val now = day + 19 * h
        assertEquals(0, momentTop(l, M_NOW, now, day))
        assertEquals(2, momentTop(l, M_TONIGHT, now, day))          // le film, pas la météo
        assertEquals(6, momentTop(l, M_TOMORROW_NIGHT, now, day))
    }
    @Test fun `a long programme across the evening is still found and an empty guide is not a crash`() {
        assertEquals(0, momentTop(listOf(p(18 * h, 23 * h)), M_TONIGHT, day + 18 * h, day))
        assertEquals(-1, momentTop(emptyList(), M_TONIGHT, day, day))
        assertEquals(-1, momentTop(emptyList(), M_NOW, day, day))
        assertEquals(-1, momentTop(listOf(p(18 * h, 23 * h)), M_TOMORROW_NIGHT, day + 18 * h, day))
    }
    @Test fun `past moments leave the bar`() {
        assertEquals(listOf(0, 1, 2), moments(day + 10 * h, day))
        assertEquals(listOf(0, 2), moments(day + 22 * h, day))
        assertEquals(listOf(0, 1, 2), moments(day + 1 * h, day))
    }
    @Test fun `the picture follows the selection and the column keeps its height`() {
        assertEquals(1f, openPart(3, 3f), 0f)
        assertEquals(0f, openPart(2, 3f), 0f)
        for (a in listOf(0f, 0.3f, 1.5f, 4.9f, 5f)) assertEquals(1f, (0..5).map { openPart(it, a) }.sum(), 0.0001f)
    }
    @Test fun `left and right land on the closest time`() {
        assertEquals(1, nearRow(listOf(100L, 200L, 300L), 210L, false))
        assertEquals(0, nearRow(listOf(100L, 200L, 300L), 290L, true))
        assertEquals(-1, nearRow(emptyList(), 100L, true))
    }
}
