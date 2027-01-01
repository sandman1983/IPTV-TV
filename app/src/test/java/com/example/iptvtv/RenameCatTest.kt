package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class RenameCatTest {
    // Applique un renommage comme l'écran : noms présents et pays notés.
    private fun go(st: Pair<List<String>, Cfg>, from: String, to: String): Pair<List<String>, Cfg> {
        val (n, co) = renamedCat(st.second, from, to, st.first)
        val cc = HashMap(st.second.catCountry); cc.remove(from); if (co != null) cc[n] = co
        return st.first.map { if (it == from) n else it }.distinct() to st.second.copy(catCountry = cc)
    }

    @Test fun `same name in two countries stays two categories`() {
        var s = listOf("NL | Sport", "BE | Sport", "UK | Sport") to Cfg()
        s = go(s, "NL | Sport", "Sport"); s = go(s, "BE | Sport", "Sport"); s = go(s, "UK | Sport", "Sport")
        assertEquals(3, s.first.size)
        assertEquals(listOf("Sport", "Sport", "Sport"), s.first.map { it.replace("\u200B", "") })
        assertEquals(listOf("NL", "BE", "UK"), s.first.map { countryOf(it, s.second) })
    }
    @Test fun `same name in the same country is merged, as before`() {
        var s = listOf("NL | Sport", "NL | Sport 4K") to Cfg()
        s = go(s, "NL | Sport", "Sport"); s = go(s, "NL | Sport 4K", "Sport")
        assertEquals(listOf("Sport"), s.first)
        assertEquals("NL", countryOf("Sport", s.second))
    }
    @Test fun `a country chosen by hand or written in the new name wins`() {
        assertEquals("Cine" to "PT", renamedCat(Cfg(catCountry = mapOf("NL | Film" to "PT")), "NL | Film", "Cine", listOf("NL | Film")))
        assertEquals("FR Cinema" to null, renamedCat(Cfg(), "NL | Film", "FR Cinema", listOf("NL | Film")))
        assertEquals("FR Cinema" to null, renamedCat(Cfg(), "Film", "FR Cinema", listOf("Film")))
        assertEquals("Divers" to null, renamedCat(Cfg(), "Film", "Divers", listOf("Film")))
    }
}
