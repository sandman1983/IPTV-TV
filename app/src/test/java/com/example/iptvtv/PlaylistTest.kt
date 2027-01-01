package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    private val g = Cfg(catCountry = mapOf("Cine" to "ES", "Cultura" to "ES", "Cinema" to "FR", "Divers" to "OTHER"))
    private fun ch(id: Int, cat: String, hidden: Boolean = false) = Channel(id, "c$id", "", "id$id", cat, url = "http://x/$id", hidden = hidden)
    private val all = listOf(ch(1, "Cine"), ch(2, "Cinema"), ch(3, "Cultura"), ch(4, "Cine", true), ch(5, "Divers"))

    @Test fun `one country, visible channels only, same order`() {
        assertEquals(listOf(1, 3), Playlist.pick(all, g, "ES").map { it.id })
        assertEquals(listOf(2), Playlist.pick(all, g, "FR").map { it.id })
        assertEquals(listOf(1, 2, 3, 5), Playlist.pick(all, g, "").map { it.id })
    }
    @Test fun `the counts add up to the whole list`() {
        val n = Playlist.counts(all, g)
        assertEquals(mapOf("ES" to 2, "FR" to 1, "OTHER" to 1), n.toMap())
        assertEquals("OTHER", n.last().first)
    }
    @Test fun `file name and content`() {
        assertEquals("playlist.m3u", Playlist.file(""))
        assertEquals("playlist Spain.m3u", Playlist.file("Spain"))
        assertEquals("playlist España.m3u", Playlist.file("España"))
        assertEquals("playlist A B.m3u", Playlist.file("A/B"))
        assertEquals("#EXTM3U\n#EXTINF:-1 tvg-id=\"id2\" tvg-name=\"c2\" tvg-logo=\"\" group-title=\"Cinema\",c2\nhttp://x/2\n", Playlist.text(Playlist.pick(all, g, "FR")))
    }
}
