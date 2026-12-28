package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class AutoVerTest {
    // Secondes avant le changement ; net(s) = internet répond-il à cette seconde ? (contrôle toutes les 2 s)
    private fun run(w: DeadWatch, max: Int, refused: Boolean = false, alive: (Int) -> Boolean = { false }, net: (Int) -> Boolean = { true }): Int {
        for (h in 1..max * 2) {
            if (w.tick(500L, alive(h / 2), refused, DeadWatch.FIRST)) return h / 2
            if (w.ask && h % 4 == 0) w.answer(net(h / 2))
        }
        return -1
    }

    @Test fun `dead channel switches after 12 seconds`() = assertEquals(12, run(DeadWatch(), 60))
    @Test fun `refused channel switches sooner`() = assertEquals(4, run(DeadWatch(), 60, refused = true))
    @Test fun `no internet never switches`() = assertEquals(-1, run(DeadWatch(), 600, net = { false }))
    @Test fun `short stalls never switch`() = assertEquals(-1, run(DeadWatch(), 600, alive = { it % 10 == 0 }))

    @Test fun `internet back leaves the channel time to return`() {
        // Coupure de 30 s, chaîne revenue 11 s après internet : pas de changement.
        assertEquals(-1, run(DeadWatch(), 200, alive = { it >= 41 }, net = { it >= 30 }))
    }

    @Test fun `each version is tried once then none is left`() {
        val vers = listOf("HD" to "b", "SD" to "c")
        val tried = hashSetOf("a")
        val seen = ArrayList<String>()
        while (true) { val n = AutoVer.next("a", "a", vers, tried) ?: break; seen.add(n.second); tried.add(n.second) }
        assertEquals(listOf("b", "c"), seen)
        // Version choisie à la main en panne : le flux d'origine passe d'abord.
        assertEquals("o", AutoVer.next("a", "o", vers, setOf("a"))?.second)
        assertNull(AutoVer.next("a", "", emptyList(), setOf("a")))
    }
}

class LiveOffTest {
    // Multiview arrête la chaîne principale (sinon : plus de son Dolby au retour).
    @Test fun `multiview stops the main channel`() {
        assertTrue(liveOff("multi", true))
        assertFalse(liveOff("", true))
        assertFalse(liveOff("guide", true))
    }
}
