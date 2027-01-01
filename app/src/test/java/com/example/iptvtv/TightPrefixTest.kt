package com.example.iptvtv

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TightPrefixTest {
    private var id = 0
    private fun ch(n: String, cat: String = "NL") = Channel(++id, n, "u$id", "", cat)
    private val nl = listOf("NPO 1", "NPO 2", "NPO 3", "NPO 1 Extra", "RTL 4", "RTL 5", "SBS 6").map { ch("NL 4K-$it") }
    private val other = (1..3000).map { ch("Zender $it") }

    @After fun clean() = NamePfx.update(emptySet())

    @Test fun `prefix glued to the name, even in a big list`() {
        val p = detectPrefixes(nl + other)
        assertEquals(setOf("nl 4k"), p)
        assertEquals("NPO 1", bareName("NL 4K-NPO 1", p))
        assertEquals("RTL 4", bareName("NL 4K-RTL 4", p))
    }
    @Test fun `country code alone`() {
        val p = detectPrefixes((1..8).map { ch("FR|Chaine $it") })
        assertEquals("TF1", bareName("FR|TF1", p))
    }
    @Test fun `real names with a dash stay whole`() {
        val p = detectPrefixes(List(8) { ch("Canal-J") } + List(8) { ch("C-Star") } + List(8) { ch("RTL-TVI") } + List(8) { ch("TV-Oost") } + List(8) { ch("9-1-1") })
        for (n in listOf("Canal-J", "C-Star", "RTL-TVI", "TV-Oost", "9-1-1")) assertEquals(n, bareName(n, p))
    }
    @Test fun `seen as versions of one channel`() {
        NamePfx.update(detectPrefixes(nl + other))
        assertEquals(Versions.key("NPO 1"), Versions.key("NL 4K-NPO 1"))
        assertEquals(Versions.key("NPO 1 HD"), Versions.key("NL 4K-NPO 1"))
        assertNotEquals(Versions.key("NPO 2"), Versions.key("NL 4K-NPO 1"))
        assertNotEquals(Versions.key("NPO 1 Extra"), Versions.key("NL 4K-NPO 1"))
        assertEquals("4K", Versions.quality("NL 4K-NPO 1"))
    }
}
