package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class GuideYearTest {
    @Test fun `year at the start of the description`() {
        assertEquals(1969, guideYear("1969 | TP | ★6.0/10 Un pistolero maduro, que desea vengar a su hijo"))
        assertEquals(1969, guideYear("  Pistolero | 1969 | +12 | ★6.0/10"))
        assertEquals(2019, guideYear("(2019) Drama."))
        assertEquals(1985, guideYear("Director: X. Año: 1985. Un hombre"))
    }

    @Test fun `year inside the story is ignored`() {
        assertNull(guideYear("En 1969, un pistolero vuelve a casa"))
        assertNull(guideYear("1939-1945 | La guerra"))
        assertNull(guideYear("1969. Un hombre llega al pueblo"))
        assertNull(guideYear(""))
    }
}
