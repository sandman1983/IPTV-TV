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
    @Test fun `every column shows what is on at the reached time`() {
        assertEquals(2, onAt(l, day + 20 * h + 5 * m))              // début exact : le programme qui commence
        assertEquals(2, onAt(l, day + 21 * h))                      // toujours à l'antenne
        assertEquals(6, onAt(l, day + 43 * h + 30 * m))             // trou dans le guide : le suivant
        assertEquals(-1, onAt(l, day + 60 * h))                     // après la fin du guide
        assertEquals(1, onAt(listOf(p(10 * h, 12 * h), p(11 * h, 13 * h)), day + 11 * h))   // chevauchement
        assertEquals(-1, onAt(emptyList(), day))
    }
    @Test fun `the moment lights up by itself`() {
        val now = day + 15 * h
        assertEquals(M_TONIGHT, momentAt(0L, M_TONIGHT, now, day))
        assertEquals(M_NOW, momentAt(day + 18 * h, M_NOW, now, day))
        assertEquals(M_TONIGHT, momentAt(day + 21 * h, M_NOW, now, day))
        assertEquals(-1, momentAt(day + 33 * h, M_NOW, now, day))
        assertEquals(M_TOMORROW_NIGHT, momentAt(day + 45 * h, M_NOW, now, day))
        assertEquals(M_NOW, momentAt(day + 23 * h, M_NOW, day + 22 * h, day))   // « Ce soir » n'est plus proposé
    }
    @Test fun `short durations`() {
        assertEquals("45 min", vDur(45 * m)); assertEquals("2 h", vDur(2 * h)); assertEquals("1 h 05", vDur(h + 5 * m)); assertEquals("1 h 43", vDur(h + 43 * m))
    }
}
