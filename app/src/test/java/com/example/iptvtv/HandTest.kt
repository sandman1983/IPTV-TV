package com.example.iptvtv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandTest {
    @After fun back() { Th.mode = 2 }

    @Test fun `a hand drawn shape stays inside its place and close to its edges`() {
        for (seed in 0..60) for ((w, h) in listOf(352f to 88f, 3000f to 88f, 48f to 88f, 1840f to 236f, 660f to 1000f, 24f to 24f)) {
            val p = handPoints(w, h, 18f, false, seed, 2f)
            assertTrue(p.size > 12)
            assertTrue(p.all { it.first in 0f..w && it.second in 0f..h })
            // Jamais plus de 5 dp perdus sur un bord : les titres gardent leur place.
            assertTrue(p.minOf { it.first } < 10f && p.maxOf { it.first } > w - 10f && p.minOf { it.second } < 10f && p.maxOf { it.second } > h - 10f)
        }
    }
    @Test fun `no two hands are the same but one hand never changes`() {
        assertEquals(handPoints(300f, 88f, 18f, false, 4, 2f), handPoints(300f, 88f, 18f, false, 4, 2f))
        assertNotEquals(handPoints(300f, 88f, 18f, false, 4, 2f), handPoints(300f, 88f, 18f, false, 5, 2f))
        // Une forme qui s'agrandit d'un pixel (animation) ne saute pas.
        val a = handPoints(300f, 88f, 18f, false, 4, 2f); val b = handPoints(301f, 88f, 18f, false, 4, 2f)
        if (a.size == b.size) assertTrue(a.zip(b).all { (x, y) -> Math.abs(x.first - y.first) < 3f && Math.abs(x.second - y.second) < 1.5f })
    }
    @Test fun `round buttons are round enough but never perfect`() {
        for (seed in 0..40) {
            val p = handPoints(68f, 68f, 34f, true, seed, 2f)
            val d = p.map { Math.hypot(it.first - 34.0, it.second - 34.0) }
            assertTrue(d.min() > 26.0 && d.max() < 40.0 && d.max() - d.min() > 1.0)
        }
    }
    @Test fun `only Caravaggio is drawn by hand`() {
        for (m in listOf(2, 7, 14)) {
            Th.mode = m
            for (s in listOf(RoundedCornerShape(androidx.compose.ui.unit.Dp(9f), 3), RoundedCornerShape(50), CircleShape, Round, roundOf(2), buttonSh(androidx.compose.ui.unit.Dp(9f)))) assertTrue(s !is HandShape)
        }
        Th.mode = 15
        assertTrue(RoundedCornerShape(androidx.compose.ui.unit.Dp(9f), 3) is HandShape && Round is HandShape)
    }
    @Test fun `scores and minutes can be written in chalk`() {
        for (s in listOf("0", "10", "67'", "45'+2'", "90+4'")) assertTrue(s, chalkable(s))
        for (s in listOf("", "Half-time", "HT")) assertTrue(s, !chalkable(s))
        assertEquals(('0'..'9').toSet(), DIGITS.keys.filter { it.isDigit() }.toSet())
    }
}
