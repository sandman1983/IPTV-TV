package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Guide automatique : la bonne chaîne du guide pour chaque nom, avec la vraie liste d'ID du guide UK d'epgshare.
class EpgMatchTest {
    private val ids = javaClass.classLoader!!.getResource("uk_guide_ids.txt")!!.readText().split(Regex("\\s+")).filter { it.isNotBlank() }
    private val named = ids.map { GuideCh(it, it.removeSuffix(".uk").replace('.', ' '), "") }
    private fun ch(id: Int, name: String, cat: String, epg: String = "") = Channel(id, name, "", epg, cat)
    // HD ou non : même chaîne, le guide a souvent les deux.
    private fun norm(x: String) = x.replace(".HD.", "").replace("HD", "").replace(".uk", "").replace(".", "").replace("uk", "").lowercase().let { twins[it] ?: it }
    // Le guide a deux ID différents pour ces chaînes : l'un ou l'autre est juste.
    private val twins = mapOf("skysportsfootball" to "skyspfball", "comedycentral" to "comedycent")

    private val wanted = linkedMapOf(
        "Sky Sports Mix (FHD)" to "SkySp.Mix.HD.uk",
        "Sky Sports News (SD)" to "SkySp.News.HD.uk",
        "Sky Sports News HQ (FHD)" to "SkySp.News.HD.uk",
        "Sky Sports Plus (HD)" to "SkySp+HD.uk",
        "Sky Sports Premier League (HD)" to "SkySp.PL.HD.uk",
        "Sky Sports Racing (SD)" to "SkySp.Racing.HD.uk",
        "Sky Sports Tennis (FHD)" to "SkySp.Tennis.HD.uk",
        "Sky Sports UHD1" to "Sky.Sports.Ultra.HD.1.uk",
        "Sky Sports UHD2" to "Sky.Sports.Ultra.HD.2.uk",
        "Sky Sports Main Event UHD" to "SkySpMainEvHD.uk",
        "Sky Sports Action (SD)" to "SkySp.ActionHD.uk",
        "Sky Sports Cricket (SD)" to "SkySpCricket.HD.uk",
        "Sky Sports F1 UHD" to "SkySp.F1.HD.uk",
        "Sky Sports Football (HD)" to "SkySp.Fball.HD.uk",
        "Sky Sports Golf (HD)" to "SkySp.Golf.HD.uk",
        "Sky Witness (HD)" to "Sky.Witness.HD.uk",
        "Sky Cinema Scares (HD)" to "",
        "Sky Cinema Thriller (HD)" to "Sky.Thriller.HD.uk",
        "Sky Cinema Family (HD)" to "Sky.Family.HD.uk",
        "Sky Cinema Greats (FHD)" to "Sky.Greats.HD.uk",
        "Sky Cinema Premier (SD)" to "SkyPremiereHD.uk",
        "Sky Cinema Premiere" to "SkyPremiereHD.uk",
        "Sky Cinema Action (FHD)" to "Sky.Action.HD.uk",
        "Sky Cinema Comedy (HD)" to "Sky.Cinema.Comedy.uk",
        "Sky Comedy (HD)" to "Sky.Comedy.HD.uk",
        "Sky Cinema Drama" to "Sky.Drama.HD.uk",
        "Sky Cinema Sci-Fi & Horror HD" to "Sky.ScFi/HorHD.uk",
        "Sky Sci-Fi HD" to "Sky.Sci-Fi.HD.uk",
        "Sky Cinema Hits" to "Sky.Cinema.Hits.HD.uk",
        "Sky Cinema Mega Hits" to "SkyMegaHitsHD.uk",
        "Sky Cinema 2024 Picks (HD)" to "",
        "Sky Cinema Book to Screen (HD)" to "",
        "Alibi (HD)" to "U.and.alibi.HD.uk",
        "U&Dave HD" to "U.and.Dave.HD.uk",
        "Dave (FHD)" to "U.and.Dave.HD.uk",
        "Gold" to "U.and.GOLD.HD.uk",
        "W HD" to "U.and.W.HD.uk",
        "Eden" to "U.and.Eden.uk",
        "Yesterday" to "U.and.YESTERDAY.uk",
        "Discovery" to "Discovery.HD.uk",
        "Discovery History (HQ)" to "Disc.History.uk",
        "Discovery Quest HD" to "QUEST.HD.uk",
        "Discovery Science" to "Disc.Science.uk",
        "Discovery Science +1" to "Disc.Sci+1.uk",
        "Discovery Turbo" to "Disc.Turbo.uk",
        "Cula4 HD" to "",
        "BBC One Channel Islands" to "BBC.One.CI.HD.uk",
        "BBC One East" to "BBC.One.EastHD.uk",
        "BBC One East Midlands" to "BBC.One.E.Mid.HD.uk",
        "BBC One North East & Cumbria" to "BBC.One.NE.and.C.HD.uk",
        "BBC One North West" to "BBC.One.N.West.HD.uk",
        "BBC One Northern Ireland" to "BBC.One.NI.HD.uk",
        "BBC One Scotland" to "BBC.One.ScotHD.uk",
        "BBC One South" to "BBC.One.Sth.HD.uk",
        "BBC One South East" to "BBC.One.S.East.HD.uk",
        "BBC One South West" to "BBC.One.S.West.HD.uk",
        "BBC One Wales" to "BBC.One.Wal.HD.uk",
        "BBC One West" to "BBC.One.West.HD.uk",
        "BBC One West Midlands" to "BBC.One.WM.HD.uk",
        "BBC One Yorkshire" to "BBC.One.Yorks.HD.uk",
        "BBC One Yorkshire & Lincolnshire" to "BBC.One.Y.and.L.HD.uk",
        "BBC One Yorks & Lincs" to "BBC.One.Y.and.L.HD.uk",
        "BBC One London" to "BBC.One.Lon.HD.uk",
        "BBC1 HD" to "BBC.One.Lon.HD.uk",
        "BBC Two HD" to "BBC.Two.HD.uk",
        "BBC Two England" to "BBC.Two.HD.uk",
        "BBC Two Northern Ireland" to "BBC.Two.NI.HD.uk",
        "BBC Two Wales" to "BBC.Two.Wal.HD.uk",
        "BBC Red Button" to "BBC.RB.1.HD.uk",
        "BBC Scotland" to "BBCScotlandHD.uk",
        "BBC Three" to "BBC.Three.HD.uk",
        "BBC News 24" to "BBC.NEWS.HD.uk",
        "BBC Events 1 (UHD)" to "",
        "5 USA HD" to "5.USA.uk",
        "5 HD" to "Channel.5.HD.uk",
        "Channel 5" to "Channel.5.HD.uk",
        "Channel 4" to "Channel.4.HD.uk",
        "Channel 4 +1" to "Channel.4+1.uk",
        "E4 Extra" to "E4.Extra.uk",
        "Cartoon Network (HD)" to "Cartoon.Net.HD.uk",
        "Cartoon Network +1" to "CN+1.uk",
        "Comedy Central HD" to "ComedyCentHD.uk",
        "Comedy Central Extra" to "ComedyXtra.uk",
        "Crime + Investigation HD" to "Crime+Inv.HD.uk",
        "Crime & Investigation" to "Crime+Inv.HD.uk",
        "National Geographic HD" to "Nat.Geo.HD.uk",
        "Nat Geo Wild HD" to "NatGeoWild.HD.uk",
        "National Geographic Wild" to "NatGeoWild.HD.uk",
        "Animal Planet +1" to "Animal.Plnt+1.uk",
        "Animal Planet HD" to "Animal.Planet.uk",
        "Nick Jr HD" to "Nick.Jr..HD.uk",
        "Nick Jr Too" to "Nick.Jr..Too.uk",
        "TNT Sport 1 (HD)" to "TNT.Sports.1.HD.uk",
        "TNT Sports 10" to "TNT.Sports.10.HD.uk",
        "Talking Pictures TV" to "TalkingPictures.uk",
        "Baby TV" to "BabyTV.uk",
        "ITV" to "",
        "ITV1 HD" to "ITV1.HD.uk",
        "Sky History 2" to "SkyHistory2HD.uk",
        "Sky History" to "Sky.HistoryHD.uk",
        "Blaze (HQ)" to "BLAZE.uk",
        "GREAT! Action" to "GREAT!.action.uk",
        "Sky Mix" to "Sky.Mix.HD.uk",
        "Quest" to "QUEST.HD.uk",
        "TLC" to "TLC.HD.uk",
        "MTV" to "MTV.HD.uk",
    )

    private fun check(guide: List<GuideCh>, label: String) {
        val chans = wanted.keys.mapIndexed { i, n -> ch(i + 1, "$label$n", "EU- IE NOW TV") }
        val ov = autoMatch(chans, Cfg(), guide).first.ov
        val bad = wanted.entries.mapIndexedNotNull { i, x ->
            val got = ov[i + 1]?.epg.orEmpty()
            if (norm(got) == norm(x.value)) null else "${x.key} -> ${got.ifEmpty { "(none)" }}, wanted ${x.value.ifEmpty { "(none)" }}"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun ukGuide() = check(named, "(IE) (NOWTV) ")
    @Test fun ukGuideWithoutNames() = check(ids.map { GuideCh(it, "", "") }, "(IE) (NOWTV) ")
    @Test fun ukGuideWithoutLabels() = check(named, "")

    @Test fun rightCountryAndRealProgrammes() {
        val guide = listOf(GuideCh("Discovery Turbo HD", "Discovery Turbo HD", "")) + named
        val has = ids.toSet() + "Discovery Turbo HD" - "SkySp.Racing.HD.uk"
        val ov = autoMatch(listOf(
            ch(1, "(IE) (V) Discovery Turbo", "EU- IE"),
            ch(2, "(UK) Sky Sports Racing", "EU- UK"),
            ch(3, "Sky Sports Racing", "EU- UK", "SkySp.Racing.HD.uk"),
            ch(4, "Sky Sports Tennis", "EU- UK", "SkySp.Tennis.HD.uk")), Cfg(), guide, has).first.ov
        assertEquals("Disc.Turbo.uk", ov[1]?.epg)
        assertEquals("SkySp.Racing.uk", ov[2]?.epg)
        assertEquals("SkySp.Racing.uk", ov[3]?.epg)
        assertEquals(null, ov[4])
    }

    @Test fun handPickedIdIsNeverReplaced() {
        val g = Cfg(ov = mapOf(1 to Ov(epg = "BBC.Two.HD.uk"), 2 to Ov(epg = NO_GUIDE)))
        val r = autoMatch(listOf(ch(1, "Sky Sports F1", "EU- UK"), ch(2, "Sky Sports Golf", "EU- UK")), g, named)
        assertEquals("BBC.Two.HD.uk", r.first.ov[1]?.epg)
        assertEquals(NO_GUIDE, r.first.ov[2]?.epg)
        assertEquals(0, r.second)
    }
}
