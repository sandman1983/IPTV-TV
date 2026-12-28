package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class EndDotTest {
    private val n = "\u00a0"
    @Test fun `the dot goes at the end of the line and stays between names`() {
        val a = "Aa${n}7'$n· Bb${n}49'$n· "
        assertEquals("Aa${n}7'$n· Bb${n}49'\nCc${n}89'", dropEndDot(a + "Cc${n}89'", a.length))
    }
    @Test fun `a line cut elsewhere does not change`() {
        val t = "Aa${n}7'$n· Bb${n}49' +2"
        assertEquals(t, dropEndDot(t, t.length - 2))
        assertEquals("Aa", dropEndDot("Aa", 2))
    }
}
