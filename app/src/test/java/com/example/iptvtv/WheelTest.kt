package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelTest {
    @Test fun `past the last channel the wheel goes on turning the same way`() {
        assertEquals(50, wheelTo(49, 0, 50, true))      // dernière -> première : un cran de plus, pas 49 en arrière
        assertEquals(-1, wheelTo(0, 49, 50, true))      // première -> dernière : un cran en arrière
        assertEquals(51, wheelTo(50, 1, 50, true))
        assertEquals(0, wheelItem(50, 50, true))
        assertEquals(49, wheelItem(-1, 50, true))
    }

    @Test fun `every step lands on the chosen channel`() {
        var at = 0
        var sel = 0
        for (k in 0 until 200) { sel = (sel + 1) % 13; at = wheelTo(at, sel, 13, true); assertEquals(sel, wheelItem(at, 13, true)); assertEquals(k + 1, at) }
    }

    @Test fun `a short list never shows a channel twice`() {
        assertFalse(wheelLoops(5, 6))
        assertFalse(wheelLoops(12, 6))
        assertTrue(wheelLoops(13, 6))
        assertEquals(4, wheelTo(0, 4, 5, false))
        assertEquals(-1, wheelItem(5, 5, false))
        assertEquals(-1, wheelItem(-1, 5, false))
        assertEquals(-1, wheelItem(0, 0, false))
        assertEquals(0, wheelTo(3, 0, 0, false))
    }
}
