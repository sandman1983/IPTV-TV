package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListRuleTest {
    // 10 lignes pour 9 visibles : la liste ne bouge qu'une fois, en arrivant sur l'avant-dernière ; en remontant, pareil en haut.
    @Test fun `short list stays still until the edge`() {
        var top = 0
        val down = (0..9).map { top = ListRule.top(it, 10, top); top }
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1), down)
        val up = (9 downTo 0).map { top = ListRule.top(it, 10, top); top }
        assertEquals(listOf(1, 1, 1, 1, 1, 1, 1, 1, 0, 0), up)
    }
    @Test fun `selection and its neighbours stay visible`() {
        for (n in 1..12) {
            var top = 0
            for (i in (0 until n) + (n - 1 downTo 0)) {
                top = ListRule.top(i, n, top)
                assertEquals(top, ListRule.top(i, n, top))
                for (k in i - 1..i + 1) if (k in 0 until n) assertTrue(k in top until top + ListRule.ROWS)
            }
        }
    }
    // Liste longue : la règle d'avant, à l'identique.
    @Test fun `long list keeps the fourth row`() {
        for (n in 13..200) for (i in 0 until n) for (cur in listOf(0, 5, n)) assertEquals((i - 3).coerceIn(0, n - ListRule.ROWS), ListRule.top(i, n, cur))
    }
}
