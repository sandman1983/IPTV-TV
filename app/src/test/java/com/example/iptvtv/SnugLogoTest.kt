package com.example.iptvtv

import org.junit.Assert.assertEquals
import org.junit.Test

class SnugLogoTest {
    @Test fun `the place follows the logo`() {
        assertEquals(30f, snugWidth(56f, 30f, 1f), 0.01f)       // logo carré
        assertEquals(56f, snugWidth(56f, 30f, 4f), 0.01f)       // logo long : jamais plus que la place prévue
        assertEquals(56f, snugWidth(56f, 30f, null), 0.01f)     // pas encore chargé
    }
}
