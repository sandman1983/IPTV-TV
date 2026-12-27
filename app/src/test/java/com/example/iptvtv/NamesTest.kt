package com.example.iptvtv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

// Noms des chaînes : étiquettes retirées, versions d'une même chaîne réunies, chaînes différentes séparées.
class NamesTest {
    @Before fun on() = NamePfx.update(setOf("uk", "fr"))
    @After fun off() = NamePfx.update(emptySet())

    @Test fun labelsAreHidden() {
        for ((a, b) in listOf(
            "(UK) (MAX) TNT Sport 1 (FHD)" to "TNT Sport 1 (FHD)", "(IE) (V) BBC1 HD" to "BBC1 HD", "[FR] TF1" to "TF1", "|UK| BBC One" to "BBC One",
            "UK - BBC Four" to "BBC Four", "(UK)" to "(UK)", "TF1" to "TF1", "GREAT! (Movies)" to "GREAT! (Movies)"
        )) assertEquals(b, bareName(a, setOf("uk")).trim())
    }

    @Test fun sameChannel() {
        for (g in listOf(
            listOf("Sky Sports F1 HD", "(IE) (NOWTV) Sky Sports F1 (FHD)", "(UK) (Sky G) Sky Sports F1 UHD", "UK - SKY SPORTS F1"),
            listOf("TNT Sports 1 HD", "TNT Sport 1 (HD)", "(UK) (MAX) TNT Sport 1 (FHD)"),
            listOf("Alibi", "(IE) (NOWTV) Alibi (SD)", "U&Alibi HD"),
            listOf("BBC One HD", "(IE) (V) BBC1 HD", "BBC 1"),
            listOf("Sky Sports News HQ", "(UK) (NowTV) Sky Sports News (HD)"),
            listOf("Sky Cinema Premiere HD", "(IE) (NOWTV) Sky Cinema Premier (FHD)"),
            listOf("5USA", "(UK) (Sky G) 5 USA HD"),
            listOf("Arts & Vie HD", "Arts et Vie", "ARTS&VIE FHD"),
            listOf("TF1", "TF 1 HD", "TF-1", "FR - TF1 4K"),
            listOf("Canal+", "Canal Plus HD", "CANAL +"),
            listOf("Télé Mélody", "Tele Melody"),
            listOf("beIN Sports 1", "beINSports 1", "beIN SPORTS 1 FHD"),
            listOf("Nat Geo Wild", "National Geographic Wild HD")
        )) assertEquals(g.toString(), 1, g.map { Versions.key(it) }.toSet().size)
    }

    @Test fun differentChannels() {
        for ((a, b) in listOf(
            "TF1" to "TF1 Séries Films", "Canal+" to "Canal", "Canal+ Sport" to "Canal+ Sport 360", "beIN Sports 1" to "beIN Sports 11", "France 2" to "France 24",
            "BBC One" to "BBC One Wales", "RTL" to "RTL 2", "Sky Sports" to "Sky Sports+", "E4" to "E4 +1", "Sky Comedy" to "Sky Cinema Comedy",
            "Sky Sports UHD1" to "Sky Sports UHD2", "Sky Sports News" to "Sky News", "Discovery" to "Discovery Science", "ITV" to "ITV2",
            "TNT Sports 1" to "TNT Sports 10", "U&Drama" to "Sky Drama"
        )) assertNotEquals("$a / $b", Versions.key(a), Versions.key(b))
    }

    @Test fun versionsIgnoreTheGuideIdButNotTheCountry() {
        fun c(id: Int, n: String, cat: String, epg: String) = Channel(id, n, "", epg, cat, url = "u$id")
        val a = c(1, "Sky Sports F1 HD", "UK Sports", "SportsF1.uk")
        val all = listOf(a, c(2, "(IE) (NOWTV) Sky Sports F1 (HD)", "EU- UK", "SkySp.F1.HD.uk"), c(3, "Sky Sports F1", "DE Sport DEUTSCH", ""), c(4, "Sky Sports Golf", "EU- UK", ""))
        assertEquals(listOf(2), Versions.of(a, all, Cfg()).map { it.id })
    }
}
