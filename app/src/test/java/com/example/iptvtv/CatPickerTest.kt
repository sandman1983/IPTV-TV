package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class CatPickerTest {
    private fun ch(id: Int, cat: String, src: String = "a", hid: Boolean = false) = Channel(id, "c$id", "", "", cat, hidden = hid, src = src)
    private val old = listOf(ch(1, "News"), ch(2, "Kids"))
    private val on = Cfg(hideNew = listOf("a"))

    @Test fun `first load only notes the names`() {
        val r = newCats(emptyList(), old, on)
        assertTrue(r.hide.isEmpty()); assertTrue(r.fresh.isEmpty())
        assertEquals(listOf("News", "Kids"), r.known["a"])
    }
    @Test fun `a new category is hidden only when asked`() {
        val new = old + ch(9, "Movies") + ch(10, "Movies")
        assertTrue(newCats(old, new, Cfg()).hide.isEmpty())
        val r = newCats(old, new, on)
        assertEquals(listOf(9, 10), r.hide); assertEquals(listOf("a|Movies"), r.fresh)
        // Montrée ensuite : une chaîne de plus n'y est pas masquée.
        val g = on.copy(knownCats = r.known)
        assertTrue(newCats(new, new + ch(11, "Movies"), g).hide.isEmpty())
    }
    @Test fun `back after an absence, renamed, or another source`() {
        val g = on.copy(knownCats = mapOf("a" to listOf("News", "Kids", "Sport")))
        assertTrue(newCats(old, old + ch(5, "Sport"), g).hide.isEmpty())
        assertTrue(newCats(old, listOf(ch(1, "UK News"), ch(3, "UK News"), ch(2, "Kids")), g).hide.isEmpty())
        assertTrue(newCats(old, old + ch(20, "Cine", "b"), g).hide.isEmpty())
    }
    @Test fun `the choice touches only what changed`() {
        val l = listOf(ch(1, "News"), ch(2, "News", hid = true), ch(3, "Kids"), ch(4, "Old", hid = true))
        val g = Cfg(ov = mapOf(2 to Ov(hidden = true), 3 to Ov(name = "Mine"), 4 to Ov(hidden = true)), newCats = listOf("a|Old", "b|X"))
        val r = pickCats(g, l, "a", setOf("Kids"), true)
        assertEquals(true, r.ov[2]?.hidden); assertNull(r.ov[1])
        assertEquals(Ov(name = "Mine", hidden = true), r.ov[3])
        assertEquals(false, r.ov[4]?.hidden)
        assertEquals(listOf("a"), r.hideNew); assertEquals(listOf("b|X"), r.newCats)
        assertSame(g.ov, pickCats(g, l, "a", setOf("Old"), false).ov)
    }
}
