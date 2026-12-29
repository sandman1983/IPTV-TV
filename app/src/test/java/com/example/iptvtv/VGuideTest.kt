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
    @Test fun `what comes next is listed under the picture`() {
        val s = l.map { it.first }
        assertEquals(listOf(1, 2, 3, 4), nextRows(s, 0, 0L, 4))
        assertEquals(listOf(3, 4, 5, 6), nextRows(s, 2, 0L, 4))                     // ce soir : la suite du film
        assertEquals(listOf(4, 5, 6, 7), nextRows(s, 0, day + 23 * h, 4))           // colonne défilée : l'image reste, la suite avance
        assertEquals(listOf(7), nextRows(s, 6, 0L, 4))
        assertEquals(emptyList<Int>(), nextRows(s, -1, 0L, 4))
    }
    @Test fun `short durations`() {
        assertEquals("45 min", vDur(45 * m)); assertEquals("2 h", vDur(2 * h)); assertEquals("1 h 05", vDur(h + 5 * m)); assertEquals("1 h 43", vDur(h + 43 * m))
    }
}
