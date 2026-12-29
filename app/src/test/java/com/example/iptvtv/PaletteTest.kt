package com.example.iptvtv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    @After fun back() { Palette.picks = emptyMap(); Th.mode = 2 }
    private fun ratio(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f) }

    // Tous les mélanges possibles d'un thème.
    private fun mixes(m: Int): List<Map<String, Int>> = Palette.slots(m).fold(listOf(emptyMap())) { l, s -> l.flatMap { x -> s.drops.indices.map { i -> x + ("$m.${s.key}" to i) } } }

    @Test fun `no mix of colours can make the app hard to read`() {
        for (m in listOf(2, 14, 15)) for (x in mixes(m)) {
            Th.mode = m; Palette.picks = x
            for (b in listOf(Th.bgBottom, Th.cell, Th.cellLive, Th.panel, Th.popup)) {
                val bg = b.compositeOver(Color.Black)
                assertTrue("text $x", ratio(Th.text, bg) > 7f)
                assertTrue("sub $x", ratio(Th.sub, bg) > 4f)
                assertTrue("sel $x ${ratio(Th.sel, bg)}", ratio(Th.sel, bg) > 4.5f)
                assertTrue("bar $x", ratio(Th.bar, bg) > 4f)
                assertTrue("time $x", ratio(Th.time, bg) > 4f)
            }
            assertTrue("focus $x", ratio(Th.focusText, Th.focusBg) > 7f)
            assertTrue("focusSub $x", ratio(Th.focusSub, Th.focusBg) > 4.5f)
            if (m == 15) assertTrue("cloth $x", ratio(pillInk(), Palette.cloth.c) > 4.5f)
            if (m == 2) assertTrue("pill $x", ratio(pillInk(), pillFill()) > 4.5f)
        }
    }
    @Test fun `the first colour is the original one`() {
        for (m in listOf(2, 14, 15)) {
            Th.mode = m
            val o = listOf(Th.sel, Th.bar, Th.time, Th.bgBottom, Th.cell, Th.night(200))
            for (s in Palette.slots(m)) Palette.put(m, s, 0)
            assertEquals(o, listOf(Th.sel, Th.bar, Th.time, Th.bgBottom, Th.cell, Th.night(200)))
        }
        Th.mode = 2; assertEquals(Palette.ACCENT.drops[0].c, Th.sel)
        Th.mode = 14; assertEquals(Palette.GLOW.drops[0].c, Th.sel)
        Th.mode = 15; assertEquals(Palette.CHALK.drops[0].c, Th.sel); assertEquals(Palette.BARS.drops[0].c, Th.bar)
    }
    @Test fun `each theme keeps its own colours`() {
        Palette.put(2, Palette.ACCENT, 1); Palette.put(15, Palette.CLOTH, 1)
        Th.mode = 14; assertEquals(Palette.GLOW.drops[0].c, Th.sel)
        Th.mode = 2; assertEquals(Palette.ACCENT.drops[1].c, Th.sel)
        Palette.reset(2); assertEquals(Palette.ACCENT.drops[0].c, Th.sel)
        assertNotEquals(Palette.CLOTH.drops[0].c, Palette.cloth.c)
        assertTrue(Palette.slots(7).isEmpty())
    }
}
