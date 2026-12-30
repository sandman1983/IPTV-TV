package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTest {
    @Test fun `the frame stays on the fifth line and reaches the edges only at both ends`() {
        assertEquals(0, pageTop(0, 50, 9, 4))
        assertEquals(0, pageTop(4, 50, 9, 4))
        assertEquals(1, pageTop(5, 50, 9, 4))
        assertEquals(41, pageTop(49, 50, 9, 4))     // dernière chaîne : en bas
        assertEquals(41, pageTop(46, 50, 9, 4))
        assertEquals(0, pageTop(3, 4, 9, 4))        // peu de chaînes : rien ne défile
        assertEquals(0, pageTop(0, 0, 9, 4))
    }
    @Test fun `episode line is split and never repeats the description`() {
        assertEquals("" to "Episodio 917", pageEp("Episodio 917", "Magacine de naturaleza."))
        assertEquals("T7 E23" to "La disolución del gorila", pageEp("T7 E23 · La disolución del gorila", "Texto"))
        assertEquals("T7 E23" to "", pageEp("T7 E23", ""))
        assertEquals("" to "", pageEp("", "Texto"))
        assertEquals("" to "", pageEp("Texto", "Texto"))
        assertEquals("" to "", pageEp("x".repeat(80), ""))      // un résumé à la place de l'épisode
    }
    @Test fun `yellow line has the number in front of the name`() {
        assertEquals("T8 E3 · El regreso", epLine("T8 E3 · El regreso", "Texto"))
        assertEquals("T8 E3", epLine("T8 E3", "Texto"))
        assertEquals("El regreso", epLine("El regreso", "Texto"))
        assertEquals("", epLine("", "Texto"))
        assertEquals("", epLine("Texto", "Texto"))
        assertEquals("T8 E3 · El regreso", epLine("T8 E3 · T8 E3 · El regreso", "Texto"))   // écrit deux fois par le guide
        assertEquals("T8 E3", epLine("T8 E3 · T8 E3", "Texto"))
        assertEquals("T8 E3", epLine("T8 E3 · Texto", "Texto"))
    }
    @Test fun `short durations`() {
        assertEquals("5 min", pageDur(5 * 60000L))
        assertEquals("1h", pageDur(60 * 60000L))
        assertEquals("1h 30", pageDur(90 * 60000L))
    }
}
