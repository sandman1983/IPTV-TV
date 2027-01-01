package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class CountryOrderTest {
    private val has = setOf("UK", "ES", "FR", "NL", "@Morocco", "OTHER")

    @Test fun `no choice, the order of the app`() {
        assertEquals(listOf("UK", "ES", "FR", "NL", "@Morocco", "OTHER"), countryOrder(has, Cfg()))
    }
    @Test fun `chosen order first, new ones before Other`() {
        val g = Cfg(coOrder = listOf("ES", "@Morocco", "FR"))
        assertEquals(listOf("ES", "@Morocco", "FR", "UK", "NL", "OTHER"), countryOrder(has, g))
        assertEquals(listOf("ES", "UK"), countryOrder(setOf("UK", "ES"), g))
        assertEquals("OTHER", allCountryCodes(g.copy(countries = listOf("@Morocco"))).last())
        assertEquals("ES", allCountryCodes(g).first())
    }
    @Test fun `one step at a time, stops at both ends`() {
        val l = listOf("UK", "ES", "FR", "OTHER")
        var p = coMove(l, emptyList(), "FR", -1)
        assertEquals(listOf("UK", "FR", "ES"), p)
        p = coMove(coSorted(l, p), p, "FR", -1)
        assertEquals(listOf("FR", "UK", "ES", "OTHER"), coSorted(l, p))
        assertEquals(p, coMove(coSorted(l, p), p, "FR", -1))
        assertEquals(p, coMove(coSorted(l, p), p, "ES", 1))        // jamais sous « Other »
    }
    @Test fun `a country without channels today keeps its turn`() {
        assertEquals(listOf("ES", "UK", "PT"), coMove(listOf("UK", "ES", "OTHER"), listOf("UK", "PT", "ES"), "ES", -1))
    }
}
