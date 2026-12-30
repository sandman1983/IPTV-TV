package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class EpStartTest {
    private val eps = listOf(1 to "Le retour", 2 to "Paul", 3 to "Le retour de Marie", 4 to "Partie 1", 5 to "Partie 1", 6 to "The Long Way Home", 7 to "Où est Léa ?")
    private fun f(d: String) = epAtStart(d, "La maison du port", eps)

    @Test fun `title at the very beginning`() {
        assertEquals(1, f("Le retour. Marie rentre au village."))
        assertEquals(1, f("Le retour : Marie rentre au village."))
        assertEquals(1, f("Le retour - Marie rentre au village."))
        assertEquals(1, f("Le retour\nMarie rentre au village."))
        assertEquals(1, f("« Le retour ». Marie rentre."))
        assertEquals(1, f("LE RETOUR"))
        assertEquals(7, f("Où est Léa ? Tout le village la cherche."))
        assertEquals(6, f("Long Way Home. The family travels."))
        assertEquals(6, f("The Long Way Home The family travels."))
    }
    @Test fun `the longest title wins`() { assertEquals(3, f("Le retour de Marie. Tout change.")) }
    @Test fun `after the series name or the episode number`() {
        assertEquals(1, f("La maison du port : Le retour. Marie rentre."))
        assertEquals(1, f("S2 E5 · Le retour. Marie rentre."))
    }
    @Test fun `no guess when it is only the story, or two episodes share the title`() {
        assertNull(f("Le retour de Paul surprend tout le monde."))
        assertNull(f("Paul (Jean Petit) arrive au port."))
        assertNull(f("Paul Martin arrive au port."))
        assertNull(f("Paul, un jeune marin, arrive."))
        assertNull(f("Partie 1. Marie rentre."))
        assertNull(f("Marie rentre. Le retour est difficile."))
        assertNull(f(""))
    }
}
