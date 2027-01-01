package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class LinesTest {
    // 0 réglage, 1 réglage, 2 titre de groupe, 3 réglage, 4 réglage
    private val rows = mapOf(0 to true, 1 to true, 2 to false, 3 to true, 4 to true)
    private fun lines(f: Int) = (0..4).filter { rows[it] == true && lineAbove(it, rows, f) }

    @Test fun `a thin line only between two settings of the same group`() = assertEquals(listOf(1, 4), lines(-1))
    @Test fun `never against the frame of the selected one`() {
        assertEquals(listOf(4), lines(0))
        assertEquals(listOf(4), lines(1))
        assertEquals(listOf(1), lines(3))
        assertEquals(listOf(1), lines(4))
    }
    @Test fun `unknown place, no line`() = assertFalse(lineAbove(-1, rows, -1))
}
