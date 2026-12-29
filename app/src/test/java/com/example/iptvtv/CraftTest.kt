package com.example.iptvtv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CraftTest {
    @After fun back() { Th.mode = 2 }

    @Test fun `the hand line stays on the edge and never moves by itself`() {
        for ((w, h) in listOf(352f to 200f, 800f to 110f, 60f to 60f, 1200f to 40f)) {
            val p = handRect(w, h, 4f, 18f, 1.5f, 22f)
            assertTrue(p.size > 12)
            assertTrue(p.all { it.first in 1f..(w - 1f) && it.second in 1f..(h - 1f) })
            assertEquals(p, handRect(w, h, 4f, 18f, 1.5f, 22f))
            // Le tour est complet : les quatre côtés sont touchés.
            assertTrue(p.any { it.first < 8f } && p.any { it.first > w - 8f } && p.any { it.second < 8f } && p.any { it.second > h - 8f })
        }
        assertEquals(0, handRect(3f, 3f, 4f, 2f, 1f, 5f).size)
    }

    private fun ratio(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f) }

    @Test fun `texts and bars are easy to read in Caravaggio`() {
        for (m in listOf(15)) {
            Th.mode = m
            for (bg in listOf(Th.bgBottom, Th.cell, Th.cellLive, Th.panel.copy(alpha = 1f))) {
                assertTrue("text $m", ratio(Th.text, bg) > 7f)
                assertTrue("sub $m", ratio(Th.sub, bg) > 4.5f)
                assertTrue("time $m", ratio(Th.time, bg) > 4f)
                assertTrue("sel $m", ratio(Th.sel, bg) > 7f)
            }
            assertTrue(ratio(Th.focusText, Th.focusBg) > 7f)
            // Bouton choisi : texte crème sur la partie la plus claire du drap rouge.
            assertTrue(ratio(pillInk(), Color(0xFFB5301F)) > 4.5f)
        }
    }

    @Test fun `the other themes keep their colours`() {
        for (m in listOf(2, 7, 14)) {
            Th.mode = m
            assertEquals(Color(0xEB000000), Th.night(0xEB))
            assertEquals(Th.sel, Th.bar)
            assertEquals(Th.sel, Th.selPic)
            assertTrue(!Th.atelier)
        }
    }
}
