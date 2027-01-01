package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class ZapNearTest {
    @Test fun `two channels on each side, the nearest first`() = assertEquals(listOf(6, 4, 7, 3), zapNear(10, 5))
    @Test fun `goes round at both ends, like zapping`() {
        assertEquals(listOf(1, 9, 2, 8), zapNear(10, 0))
        assertEquals(listOf(0, 8, 1, 7), zapNear(10, 9))
    }
    @Test fun `short lists and unknown channel`() {
        assertEquals(emptyList<Int>(), zapNear(1, 0))
        assertEquals(listOf(1), zapNear(2, 0))
        assertEquals(listOf(1, 2), zapNear(3, 0))
        assertEquals(emptyList<Int>(), zapNear(5, -1))
        assertEquals(emptyList<Int>(), zapNear(0, 0))
    }
}
