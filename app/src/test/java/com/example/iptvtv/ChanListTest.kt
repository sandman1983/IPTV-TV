package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// « Apply a channel list » : le fichier pose ses réglages sur les chaînes du fournisseur, sans toucher aux liens ni aux autres chaînes.
class ChanListTest {
    private fun ch(id: Int, n: Int, name: String, cat: String, src: String = "x", hidden: Boolean = false) =
        Channel(id, name, "http://old/$n.png", "old.$n", cat, hidden, "http://host/live/me/secret/$n.m3u8", src)

    private val file = """
        |
        |#EXTINF:-1 tvg-id="SIC.meo" tvg-name="PT- SIC HD" tvg-logo="http://new/sic.png" group-title="EU- PT GENERALISTAS",PT- SIC HD
        |"ill change this later "/12.m3u8
        |#EXTINF:-1 tvg-id="-" tvg-name="LIVE1" tvg-logo="" group-title="EU- PT EVENTOS",LIVE1
        |http://host/live/me/secret/11.ts?x=1
        |#EXTINF:-1 tvg-id="A.meo" tvg-name="Gone" tvg-logo="" group-title="G",Gone
        |http://host/live/me/secret/99.m3u8
        |#EXTINF:-1 tvg-id="B.meo" tvg-name="Was here before" tvg-logo="" group-title="G",Was here before
        |http://host/live/me/secret/13.m3u8
    """.trimMargin()

    private val all = listOf(
        ch(1, 10, "UK BBC One", "UK"), ch(2, 11, "LIVE1", "EU- PT MEO"), ch(3, 13, "Another channel", "EU- PT MEO"),
        ch(4, 12, "PT- SIC HD", "EU- PT MEO"), ch(5, 14, "Hidden one", "EU- PT MEO", hidden = true),
        ch(6, 12, "Something else", "Z", src = "y")
    )

    @Test fun findsByNumberAndName() {
        val p = ChanList.plan(ChanList.read(file.lineSequence()), all, setOf("x", "y"))
        assertEquals(listOf(4, 2), p.hits.map { it.first.id })      // le bon fournisseur, dans l'ordre du fichier
        assertEquals(1, p.missing)
        assertEquals(1, p.other)
    }

    @Test fun appliesOnlyWhatTheFileSays() {
        val g = Cfg(ov = mapOf(5 to Ov(hidden = true), 1 to Ov(epg = "BBC1.uk"), 4 to Ov(name = "PT- SIC HD", inv = true)))
        val n = ChanList.apply(g, all, ChanList.plan(ChanList.read(file.lineSequence()), all, setOf("x")))
        assertEquals(Ov(name = "PT- SIC HD", logo = "http://new/sic.png", epg = "SIC.meo", cat = "EU- PT GENERALISTAS"), n.ov[4])
        assertEquals(Ov(epg = NO_GUIDE, cat = "EU- PT EVENTOS"), n.ov[2])
        assertEquals(g.ov[5], n.ov[5])
        assertEquals(g.ov[1], n.ov[1])
        assertTrue(3 !in n.ov && 6 !in n.ov)
        assertEquals(listOf(1, 4, 3, 2, 5, 6), n.order)             // SIC et LIVE1 échangent leurs places, rien d'autre ne bouge
        val shown = applyCfg(all, n, emptyMap()).first { it.id == 4 }
        assertEquals("http://host/live/me/secret/12.m3u8", shown.url)
    }

    @Test fun sameFileTwiceChangesNothing() {
        val rows = ChanList.read(file.lineSequence())
        val one = ChanList.apply(Cfg(), all, ChanList.plan(rows, all, setOf("x")))
        val now = applyCfg(all, one, emptyMap())
        assertEquals(one.ov, ChanList.apply(one, now, ChanList.plan(rows, now, setOf("x"))).ov)
    }
}
