package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideSwapTest {
    private fun ch(id: Int, epg: String, cat: String = "FR", hidden: Boolean = false) = Channel(id, "c$id", "", epg, cat, hidden)
    private val ids = setOf("TF1.fbs", "T18.fbs", "NOVO19.fbs", "Paris.Première.fbs", "CANAL+.fbs", "CANAL+.Kids.fbs", "Comedy.Central.fbs",
        "beIN.SPORTS.1.fbs", "beIN.SPORTS.MAX.10.fbs", "La.Une.HD.fbs", "Planète+.A&E.fbs")

    @Test fun `same id with another ending`() {
        val l = GuideSwap.find(listOf(ch(1, "TF1.ch"), ch(2, "T18...fr"), ch(3, "NOVO19..fr"), ch(4, "Paris.Première.fr"), ch(5, "CANAL+.fr"),
            ch(6, "La.Une.HD.be"), ch(7, "beIN.SPORTS.MAX.10.fr"), ch(8, "Planète+.A&E.ch"), ch(9, "CANAL+.Kids.ch")), ids).associate { it.first.id to it.second }
        assertEquals(mapOf(1 to "TF1.fbs", 2 to "T18.fbs", 3 to "NOVO19.fbs", 4 to "Paris.Première.fbs", 5 to "CANAL+.fbs", 6 to "La.Une.HD.fbs",
            7 to "beIN.SPORTS.MAX.10.fbs", 8 to "Planète+.A&E.fbs", 9 to "CANAL+.Kids.fbs"), l)
    }
    @Test fun `done, hidden, without guide or unknown channels are left out`() {
        val l = listOf(ch(1, "TF1.fbs"), ch(2, "TF1.ch", hidden = true), ch(3, NO_GUIDE), ch(4, ""), ch(5, "TF2.ch"), ch(6, "beIN.SPORTS.2.fr"))
        assertTrue(GuideSwap.find(l, ids).isEmpty())
        assertTrue(GuideSwap.find(listOf(ch(1, "TF1.ch")), setOf("TF1.fbs", "TF1.be")).isEmpty())      // deux réponses : on ne devine pas
    }
    @Test fun `another country starts unticked`() {
        val l = GuideSwap.find(listOf(ch(1, "TF1.ch"), ch(2, "T18...fr"), ch(3, "Comedy.Central.uk", "UK")), ids)
        assertEquals(3, l.size)
        assertEquals(setOf(1, 2), GuideSwap.ticked(l) { it.cat })
        assertTrue(GuideSwap.ticked(emptyList()) { it.cat }.isEmpty())
    }
    @Test fun `only the id changes and undo puts it back`() {
        val g = Cfg(ov = mapOf(1 to Ov(name = "Ma TF1", epg = "TF1.ch", src = 7), 9 to Ov(name = "x")))
        val l = GuideSwap.find(listOf(ch(1, "TF1.ch"), ch(2, "T18...fr")), ids)
        val n = GuideSwap.apply(g, l)
        assertEquals(Ov(name = "Ma TF1", epg = "TF1.fbs", src = 7), n.ov[1])
        assertEquals("T18.fbs", n.ov[2]?.epg)
        assertEquals(g.ov[9], n.ov[9])
        val old = GuideSwap.before(g, l)
        assertEquals(g.ov[1], GuideSwap.undo(n, old).ov[1])
        assertEquals(Ov(), GuideSwap.undo(n, old).ov[2])
        // Changée encore à la main après : elle garde ce choix.
        val later = n.copy(ov = n.ov + (1 to n.ov[1]!!.copy(epg = "Autre.fr")))
        assertEquals("Autre.fr", GuideSwap.undo(later, old).ov[1]?.epg)
    }
}
