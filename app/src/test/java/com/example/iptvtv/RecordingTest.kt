package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Enregistrements : ils suivent le guide, et les minutes perdues sont comptées.
class RecordingTest {
    private val m = 60000L
    private fun r(s: Int, e: Int, t: String = "Show", state: String = "scheduled") = Rec("-7_${s * m}_rec", -7, "TF1", "u", t, s * m, e * m, "rec", state)
    private fun p(s: Int, e: Int, t: String = "Show") = Prog(t, "", "", "", s * m, e * m)
    // Début d'avant -> nouveau début (null : doublon retiré).
    private fun moves(rs: List<Rec>, ps: List<Prog>) = Follow.changes(rs, 0, 0) { ps }.map { (k, v) -> (k.split("_")[1].toLong() / m).toInt() to v?.let { (it.start / m).toInt() } }.toMap()

    @Test fun followsTheGuide() {
        assertEquals(mapOf(100 to 105), moves(listOf(r(100, 145)), listOf(p(105, 150), p(150, 200, "Other"))))
        assertEquals(mapOf(100 to 105, 145 to 150), moves(listOf(r(100, 145), r(145, 190)), listOf(p(105, 150), p(150, 195))))
        assertEquals(mapOf(100 to 100), moves(listOf(r(100, 145)), listOf(p(100, 160))))
        assertEquals(mapOf<Int, Int?>(100 to null), moves(listOf(r(100, 145), r(105, 150)), listOf(p(105, 150))))
    }

    @Test fun staysWhenItShould() {
        val none = emptyMap<Int, Int?>()
        assertEquals(none, moves(listOf(r(100, 145)), listOf(p(100, 145))))
        assertEquals(none, moves(listOf(r(100, 145)), listOf(p(105, 150, "News"))))
        assertEquals(none, moves(listOf(r(100, 145)), listOf(p(300, 345))))
        assertEquals(none, moves(listOf(r(100, 145, state = "recording")), listOf(p(105, 150))))
        assertEquals(none, moves(listOf(r(100, 145), r(145, 190)), listOf(p(145, 190))))
    }

    @Test fun cancelledEpisodeStaysCancelled() {
        val day = listOf(p(105, 150), p(150, 195)); val skip = setOf("-7_${100 * m}_rec"); val t = mkey("Show")
        assertTrue(Follow.skipped(skip, -7, day[0], day, t))
        assertFalse(Follow.skipped(skip, -7, day[1], day, t))
        assertFalse(Follow.skipped(setOf("-8_${105 * m}_rec"), -7, day[0], day, t))
    }

    @Test fun lostMinutes() {
        var t = 0L
        fun lost(end: Int, vararg on: IntRange): Long {
            val c = Counter { t }
            for (x in on) for (s in x step 8) { t = 1000000L + s * 1000L; c.n += 10 }
            return c.gone(1000000L + end * 1000L) / 1000
        }
        assertEquals(0L, lost(7200, 0..7200))
        assertEquals(6600L, lost(7200, 0..600))
        assertEquals(300L, lost(7200, 0..600, 900..7200))
        assertEquals(0L, lost(7200, 0..600, 612..7200))
        assertEquals(0L, lost(7200))
    }
}
