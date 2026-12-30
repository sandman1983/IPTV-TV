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
        assertEquals(2, momentTop(l, M_TONIGHT, now, day))          // le film, pas la météo
        assertEquals(6, momentTop(l, M_TOMORROW_NIGHT, now, day))
    }
    @Test fun `a long programme across the evening is still found and an empty guide is not a crash`() {
        assertEquals(0, momentTop(listOf(p(18 * h, 23 * h)), M_TONIGHT, day + 18 * h, day))
        assertEquals(-1, momentTop(emptyList(), M_TONIGHT, day, day))
        assertEquals(-1, momentTop(listOf(p(18 * h, 23 * h)), M_TOMORROW_NIGHT, day + 18 * h, day))
    }
    @Test fun `three rows, what is on, what follows, and the evening`() {
        val now = day + 19 * h
        assertEquals(listOf(0, 1, 2), (0..2).map { rowTop(l, it, now, day) })
        // 17 h : rien encore à l'antenne dans ce guide, la suite est le journal
        assertEquals(-1, rowTop(l, R_NOW, day + 17 * h, day))
        assertEquals(0, rowTop(l, R_NEXT, day + 17 * h, day))
        assertEquals(listOf(-1, -1, -1), (0..2).map { rowTop(emptyList(), it, now, day) })
    }
    @Test fun `once the evening is on, the third row is tomorrow's`() {
        assertEquals(M_TONIGHT, primeMoment(day + 20 * h + 59 * m, day))
        assertEquals(M_TOMORROW_NIGHT, primeMoment(day + 21 * h, day))
        assertEquals(M_TOMORROW_NIGHT, primeMoment(day + 23 * h + 59 * m, day))
        assertEquals(M_TONIGHT, primeMoment(day + 1 * h, day))           // après minuit : la soirée du jour qui vient
        // 21 h : le film est en cours, la série suit, puis demain soir
        val live = l.filter { it.last > day + 21 * h }
        assertEquals(listOf(0, 1), (0..1).map { rowTop(live, it, day + 21 * h, day) })
        assertEquals(l[6], live[rowTop(live, R_PRIME, day + 21 * h, day)])
    }
    @Test fun `short durations`() {
        assertEquals("45 min", vDur(45 * m)); assertEquals("2 h", vDur(2 * h)); assertEquals("1 h 05", vDur(h + 5 * m)); assertEquals("1 h 43", vDur(h + 43 * m))
    }
}
