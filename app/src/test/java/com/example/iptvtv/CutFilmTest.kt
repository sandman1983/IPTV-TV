package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class CutFilmTest {
    private fun p(t: String, a: Int, b: Int, cat: String = "Film · Western") = Prog(t, "", cat, "", a * 60000L, b * 60000L, "A story.")
    private val news = p("Short News", 65, 70, "Showbiz")
    private val one = p("The Long Road", 0, 65)
    private val two = p("The Long Road", 70, 190)

    @Test fun `a film cut by a short news programme counts whole in both parts`() {
        val l = listOf(one, news, two)
        for (x in listOf(one, two)) {
            val h = LiveVod.hint(x, l)!!
            assertEquals(190, h.whole)
            assertFalse(h.epi); assertTrue(h.movieOk); assertTrue(h.fits(168))
        }
    }
    @Test fun `the second part alone is long but still too short`() {
        val h = LiveVod.hint(two, listOf(news, two))!!
        assertEquals(120, h.whole); assertFalse(h.fits(168))
    }
    @Test fun `a film in one piece is unchanged`() {
        val f = p("The Long Road", 0, 110)
        val h = LiveVod.hint(f, listOf(f, p("Other", 110, 170)))!!
        assertEquals(110, h.whole); assertTrue(h.fits(95)); assertFalse(h.fits(160))
    }
    @Test fun `episodes are never joined`() {
        val a = p("Village", 0, 50, "Series"); val b = p("Village", 55, 105, "Series")
        val h = LiveVod.hint(a, listOf(a, b))!!
        assertTrue(h.epi); assertEquals(50, h.whole)
        val c = p("Village", 0, 50); val d = p("Village", 50, 100)
        assertTrue(LiveVod.hint(c, listOf(c, d))!!.epi)
    }
    @Test fun `a repeat hours later is not a second part`() {
        assertEquals(65, LiveVod.hint(one, listOf(one, p("The Long Road", 200, 320)))!!.whole)
    }
}
