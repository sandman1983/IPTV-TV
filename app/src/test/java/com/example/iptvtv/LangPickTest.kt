package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class LangPickTest {
    @Test fun `a first start in an unknown language opens in English`() {
        assertEquals("fr", Lang.known("fr")); assertEquals("es", Lang.known("es")); assertEquals("en", Lang.known("en"))
        assertEquals("en", Lang.known("ar")); assertEquals("en", Lang.known("de")); assertEquals("en", Lang.known(""))
    }
}
