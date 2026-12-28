package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RollTest {
    // Touche maintenue, une carte toutes les 60 ms : la rangée garde une vitesse régulière et ne prend pas de retard sans fin.
    @Test fun `held key rolls at a steady speed`() {
        var pos = 0f; var target = 0f; var t = 0f; var next = 0f
        val steps = ArrayList<Float>()
        while (t < 3000f) {
            if (t >= next) { target += 336f; next += 60f }
            val st = rollStep(target - pos, rollPart(16.7f))
            pos += st; t += 16.7f
            if (t > 1000f) steps.add(st)
        }
        assertTrue(target - pos < 336f * 3)
        assertTrue(steps.max() / steps.min() < 2f)
        repeat(200) { pos += rollStep(target - pos, rollPart(16.7f)) }
        assertEquals(target, pos, 0.01f)
    }
    @Test fun `never goes past the card`() {
        assertEquals(0.4f, rollStep(0.4f, 0.2f), 0f)
        assertEquals(-1f, rollStep(-3f, 0.1f), 0f)
        assertEquals(0f, rollStep(0f, 0.2f), 0f)
    }
}
