package com.example.iptvtv

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.TimeZone
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.xmlpull.v1.XmlPullParser

// Fichiers de guide : fautes réparées, fichiers coupés gardés, toutes les heures comprises, et rangement sur le disque.
class GuideFileTest {
    @get:Rule val dir = TemporaryFolder()
    private val hour = 3600000L
    private val now = System.currentTimeMillis() / hour * hour
    private val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun at(h: Int) = fmt.format(Date(now + h * hour))
    private val head = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv><channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>"
    private fun pr(h: Int, body: String = "<title>Show $h</title><desc>Text $h</desc>", times: String = "start=\"${at(h)} +0000\" stop=\"${at(h + 1)} +0000\"", ch: String = "tf1.fr") =
        "<programme $times channel=\"$ch\">$body</programme>"
    private val five = (1..5).joinToString("") { pr(it) }

    @Before fun parser() {
        newXml = { org.kxml2.io.KXmlParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true) } }
    }

    private fun load(x: String, gz: Boolean = false, only: EpgFilter? = null, rest: GuideStore.Writer? = null): Epg {
        val f = dir.newFile()
        (if (gz) GZIPOutputStream(f.outputStream()) else f.outputStream()).use { it.write(x.toByteArray()) }
        return runBlocking { loadEpg(f.toURI().toURL().toString(), only, rest) }
    }
    private fun progs(x: String, gz: Boolean = false) = load(x, gz).progs["tf1.fr"].orEmpty()

    @Test fun normalFiles() {
        assertEquals(5, progs("$head$five</tv>").size)
        assertEquals(5, progs("$head$five</tv>", gz = true).size)
        assertEquals(5, progs("\uFEFF$head$five</tv>").size)
        assertEquals(5, progs("\n$head$five</tv>").size)
    }

    @Test fun smallMistakesAreRepaired() {
        fun title(t: String) = progs(head + five + pr(6, "<title>$t</title>") + "</tv>").also { assertEquals(t, 6, it.size) }.last().title
        assertEquals("Arts & Vie", title("Arts & Vie"))
        assertEquals("Arts & Vie", title("Arts &amp; Vie"))
        assertEquals("Arts & Vie", title("<![CDATA[Arts & Vie]]>"))
        assertEquals("Été", title("&Eacute;t&eacute;"))
        assertEquals("a < b", title("a < b"))
        assertEquals("AB", title("A\u0003B"))
        assertTrue(progs(head + pr(1, "<title>A</title><desc>one<br>two <b>bold</b>&nbsp;end</desc>") + "</tv>").single().desc.contains("bold"))
    }

    @Test fun cutDownloadKeepsWhatWasRead() {
        val e = load("$head$five<programme start=\"2026")
        assertTrue(e.cut)
        assertEquals(5, e.progs["tf1.fr"]?.size)
    }

    @Test fun webPageIsRefused() {
        try { val e = load("<!DOCTYPE html><html><body>Moved</body></html>"); assertTrue(e.progs.isEmpty()) } catch (ex: org.junit.AssumptionViolatedException) { fail() } catch (ex: Exception) { }
    }

    @Test fun everyTimeFormat() {
        fun first(a: (Int) -> String) = progs(head + (1..5).joinToString("") { pr(it, times = a(it)) } + "</tv>").also { assertEquals(a(1), 5, it.size) }.first()
        for (f in listOf<(Int) -> String>(
            { "start=\"${at(it)}\" stop=\"${at(it + 1)}\"" }, { "start=\"${at(it)}+0000\" stop=\"${at(it + 1)}+0000\"" },
            { "start=\"${at(it)} +00:00\" stop=\"${at(it + 1)} +00:00\"" }, { "start=\"${at(it).take(12)} +0000\" stop=\"${at(it + 1).take(12)} +0000\"" },
            { "start=\"${at(it)} +0000\"" }
        )) { val p = first(f); assertEquals(now + hour, p.start); assertEquals(now + 2 * hour, p.stop) }
        assertEquals(xmltvTime("20261227133000 +0000"), xmltvTime("20261227143000 +0100"))
        assertEquals(xmltvTime("20261227133000 +0000"), xmltvTime("2026-12-27T14:30:00+01:00"))
        assertEquals(0L, xmltvTime("garbage"))
        val old = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US); val r = Random(5)
        repeat(20000) {
            val x = (r.nextDouble() * 4102444800000L).toLong() / 1000 * 1000
            old.timeZone = TimeZone.getTimeZone(listOf("UTC", "Europe/Paris", "America/St_Johns", "Asia/Kolkata")[it % 4])
            assertEquals(x, xmltvTime(old.format(Date(x))))
        }
    }

    @Test fun pictureAndTextsAreTheRightOnes() {
        val p = progs(head + pr(1, "<title lang=\"fr\">Journal</title><title lang=\"de\">Nachrichten</title><desc lang=\"fr\">Texte</desc><desc lang=\"de\">Text</desc><desc></desc>" +
            "<icon src=\"photo.jpg\"/><rating system=\"CSA\"><value>-10</value><icon src=\"moins10.png\"/></rating>") + "</tv>").single()
        assertEquals("photo.jpg", p.icon); assertEquals("Journal", p.title); assertEquals("Texte", p.desc)
    }

    @Test fun repairDoesNotDependOnReadSizes() {
        val doc = (head + (1..200).joinToString("") { pr(it, "<title>A & B $it</title><desc><![CDATA[x & y]]> &eacute; <br/> z</desc>") } + "</tv>").toByteArray()
        val ref = XmlFix(doc.inputStream()).readBytes()
        repeat(100) { k ->
            val r = Random(k.toLong())
            val f = XmlFix(object : FilterInputStream(doc.inputStream()) { override fun read(b: ByteArray, o: Int, l: Int) = super.read(b, o, 1 + r.nextInt(minOf(l, 40))) })
            val w = ByteArrayOutputStream(); val b = ByteArray(64)
            while (true) { val c = f.read(b, 0, 1 + r.nextInt(64)); if (c < 0) break; w.write(b, 0, c) }
            assertArrayEquals(ref, w.toByteArray())
        }
        val clean = (head + five + "</tv>").toByteArray()
        assertArrayEquals(clean, XmlFix(clean.inputStream()).readBytes())
    }

    // Les autres chaînes : sur le disque, et identiques à ce qu'un téléchargement donnerait.
    @Test fun otherChannelsAreStoredOnDisk() {
        val x = "<?xml version=\"1.0\"?><tv>" + (0 until 30).joinToString("") { "<channel id=\"ch$it\"><display-name>Chan $it</display-name></channel>" } +
            (1..40).joinToString("") { h -> (0 until 30).joinToString("") { pr(h, "<title>Été $h</title><desc>Text $it</desc><icon src=\"p$it.jpg\"/>", ch = "ch$it") } } + "</tv>"
        val d = File(dir.root, "guides"); val none = emptySet<String>()
        val w = GuideStore.writerIn(d, "u")!!
        val mine = load(x, only = EpgFilter(setOf("ch1"), none), rest = w)
        w.done(mine.cut)
        assertEquals(setOf("ch1"), mine.progs.keys)
        val ids = setOf("ch2", "ch29")
        val direct = load(x, only = EpgFilter(ids, none)).progs
        val got = GuideStore.readIn(d, "u", ids)!!
        assertTrue(got.done); assertEquals(direct, got.progs)
        assertTrue(GuideStore.readIn(d, "u", setOf("ch1"))!!.progs.isEmpty())
        // Guide coupé : le fichier complet reste. Fichier abîmé : refusé.
        GuideStore.writerIn(d, "u")!!.apply { add("zz", now, now + 1, "a", "", "", "", ""); done(true) }
        assertEquals(direct, GuideStore.readIn(d, "u", ids)!!.progs)
        assertEquals(1, d.list()!!.size)
        d.listFiles()!![0].let { f -> f.writeBytes(f.readBytes().dropLast(300).toByteArray()) }
        assertNull(GuideStore.readIn(d, "u", ids))
        assertNull(GuideStore.readIn(d, "other", ids))
    }
}
