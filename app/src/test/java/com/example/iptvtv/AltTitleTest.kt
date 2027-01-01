package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class AltTitleTest {
    private val t = listOf("The Long Road Home", "La Longue Route", "El largo camino")
    @Test fun `any of the titles is enough`() {
        for (q in listOf("long road", "longue rou", "largo camino", "The Long Road Home")) assertTrue(q, altHit(q, t))
    }
    @Test fun `something else is not shown`() {
        assertFalse(altHit("short street", t)); assertFalse(altHit("", t)); assertFalse(altHit("the", t))
    }
}
