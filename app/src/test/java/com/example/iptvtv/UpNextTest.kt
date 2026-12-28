package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class UpNextTest {
    @Test fun `the chosen programme keeps its place while time passes`() {
        assertEquals(1, upIndex(listOf(10L, 20L, 30L), 20L))
        assertEquals(0, upIndex(listOf(20L, 30L), 20L))      // celui d'avant a commencé
        assertEquals(0, upIndex(listOf(30L), 20L))           // le programme choisi vient de commencer : le suivant
        assertEquals(1, upIndex(listOf(10L, 15L), 20L))      // guide raccourci : le dernier
        assertEquals(-1, upIndex(emptyList(), 20L))
    }
}
