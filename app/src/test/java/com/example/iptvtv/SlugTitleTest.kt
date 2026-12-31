package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

// Un titre « nom-de-chaîne » laisse sa place au sous-titre ; un vrai titre en chiffres (« 9-1-1 ») reste.
class SlugTitleTest {
    @Test fun digitsStay() {
        val p = mkProg("9-1-1", "T6 E12 · Recuperación", "A pesar de que el caso está cerrado.", "Acción", "", 1L, 2L)
        assertEquals("9-1-1", p.title)
        assertEquals("T6 E12 · Recuperación", p.sub)
    }

    @Test fun channelCodesGo() {
        for (code in listOf("rmc-story", "paris-premiere", "canal-9"))
            assertEquals("Le vrai titre", mkProg(code, "Le vrai titre", "Texte.", "", "", 1L, 2L).title)
    }
}
