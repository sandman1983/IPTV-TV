package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoversTest {
    @Test fun `past the last channel the covers go on the same way`() {
        assertEquals(50, coverTo(49, 0, 50, true))
        assertEquals(-1, coverTo(0, 49, 50, true))
        assertEquals(0, coverItem(50, 50, true))
        assertEquals(49, coverItem(-1, 50, true))
        var at = 0
        for (k in 1..200) { at = coverTo(at, k % 13, 13, true); assertEquals(k, at); assertEquals(k % 13, coverItem(at, 13, true)) }
    }

    @Test fun `a short list never shows a channel twice`() {
        assertFalse(coverLoops(12, 6))
        assertTrue(coverLoops(13, 6))
        assertEquals(4, coverTo(0, 4, 5, false))
        assertEquals(-1, coverItem(5, 5, false))
        assertEquals(-1, coverItem(-1, 5, false))
        assertEquals(-1, coverItem(0, 0, false))
    }

    @Test fun `at rest only one side of each cover shows, and never both during the flip`() {
        for (away in 0..6) {
            assertEquals(0f, coverFlip(0f, away, false), 0.001f)
            assertEquals(90f, coverFlip(0f, away, true), 0.001f)
            assertEquals(90f, coverFlip(1f, away, false), 0.001f)
            assertEquals(0f, coverFlip(1f, away, true), 0.001f)
            for (i in 0..100) {
                val front = Math.abs(coverFlip(i / 100f, away, false)) < 90f
                val back = Math.abs(coverFlip(i / 100f, away, true)) < 90f
                assertFalse("away $away at $i", front && back)
            }
        }
    }
}
