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
}
