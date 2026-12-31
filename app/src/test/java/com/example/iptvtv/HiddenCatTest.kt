package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class HiddenCatTest {
    private fun ch(id: Int, cat: String, src: String = "a") = Channel(id, "c$id", "", "", cat, src = src)
    private val old = listOf(ch(1, "News"), ch(2, "News"), ch(3, "Kids"), ch(4, "Kids"))
    private fun hid(vararg ids: Int) = ids.associate { it to Ov(hidden = true) }

    @Test fun `a channel added to a hidden category stays hidden`() {
        assertEquals(listOf(9), hiddenNew(old, old + ch(9, "News"), Cfg(ov = hid(1, 2))))
        assertEquals(listOf(9), hiddenNew(old, old + ch(9, "News"), Cfg(ov = hid(1), deleted = listOf(2))))
    }
    @Test fun `visible or unknown categories are not touched`() {
        assertEquals(emptyList<Int>(), hiddenNew(old, old + ch(9, "Kids"), Cfg(ov = hid(1, 2))))
        assertEquals(emptyList<Int>(), hiddenNew(old, old + ch(9, "News"), Cfg(ov = hid(1))))        // une chaîne gardée visible
        assertEquals(emptyList<Int>(), hiddenNew(old, old + ch(9, "Movies"), Cfg(ov = hid(1, 2))))   // nouvelle catégorie
        assertEquals(emptyList<Int>(), hiddenNew(old, old + ch(9, "News", "b"), Cfg(ov = hid(1, 2)))) // nouvelle source
        assertEquals(emptyList<Int>(), hiddenNew(emptyList(), old, Cfg(ov = hid(1, 2))))
    }
    @Test fun `renamed then hidden, and moved by the provider`() {
        val g = Cfg(ov = listOf(1, 2).associateWith { Ov(hidden = true, cat = "Infos") })
        assertEquals(listOf(9), hiddenNew(old, old + ch(9, "News"), g))
        assertEquals(listOf(3), hiddenNew(old, listOf(old[0], old[1], ch(3, "News"), old[3]), Cfg(ov = hid(1, 2))))
    }
    @Test fun `a channel shown again by hand is left alone`() {
        assertEquals(emptyList<Int>(), hiddenNew(old, old + ch(9, "News"), Cfg(ov = hid(1, 2) + (9 to Ov()))))
        assertEquals(emptyList<Int>(), hiddenNew(old, old, Cfg(ov = hid(1) + (2 to Ov()))))
    }
}
