package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnTest {
    @Test fun `at rest exactly one side shows, flat, for every card of the row`() {
        for (k in listOf(-0.4f, 0f, 1f, 2.5f, 5f, 5.6f, 8f)) {
            assertEquals(0f, turnAngle(turnPart(0f, k), false), 0.001f)
            assertEquals(90f, turnAngle(turnPart(0f, k), true), 0.001f)
            assertEquals(90f, turnAngle(turnPart(1f, k), false), 0.001f)
            assertEquals(0f, turnAngle(turnPart(1f, k), true), 0.01f)
        }
    }

    @Test fun `the two sides never show together and never appear mirrored`() {
        for (i in 0..1000) {
            val a = turnAngle(i / 1000f, false); val b = turnAngle(i / 1000f, true)
            assertTrue(a in -90f..90f && b in -90f..90f)
            assertFalse(Math.abs(a) < 90f && Math.abs(b) < 90f)
        }
    }

    @Test fun `the cards start one after the other, from left to right`() {
        for (k in 0..4) assertTrue(turnPart(0.4f, k.toFloat()) > turnPart(0.4f, k + 1f))
    }
}
