package com.example.iptvtv

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftFadeTest {
    @Test fun `the fade goes from black to the picture without a step`() {
        for (lift in listOf(1f, 0.8f, 0.55f)) {
            assertEquals(0f, softPart(0f, lift), 0.001f); assertEquals(1f, softPart(1f, lift), 0.001f)
            for (i in 1..100) { val d = softPart(i / 100f, lift) - softPart((i - 1) / 100f, lift); assertTrue(d >= -0.0001f && d < 0.03f) }
        }
    }
    @Test fun `stops are in order in both directions`() {
        for (s in listOf(softStops(Color.Black, 0f, 0.62f), softStops(Color.Black, 0.96f, 0.48f))) {
            assertTrue(s.toList().zipWithNext().all { (a, b) -> a.first <= b.first })
            assertEquals(0f, s.first().first, 0f); assertEquals(1f, s.last().first, 0f)
        }
        assertEquals(1f, softStops(Color.Black, 0.96f, 0.48f).last().second.alpha, 0.01f)      // bas de l'image : noir
        assertEquals(0f, softStops(Color.Black, 0.96f, 0.48f).first().second.alpha, 0.01f)
        assertEquals(1f, softStops(Color.Black, 0f, 0.62f).first().second.alpha, 0.01f)
    }
}
