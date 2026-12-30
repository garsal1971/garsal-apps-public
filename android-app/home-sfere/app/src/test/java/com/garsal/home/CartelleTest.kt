package com.garsal.home

import org.junit.Assert.assertEquals
import org.junit.Test

class CartelleTest {
    private val base = Preferite(listOf("a", "b", "c")).nuova("b", "F", "Giochi")

    private fun ordine(p: Preferite) = p.ordine.joinToString("")
    private fun dentro(p: Preferite, id: String = "F") = p.cartella(id)?.app?.joinToString("")

    @Test fun `la cartella nasce al posto dell'app`() {
        assertEquals("aFc", ordine(base))
        assertEquals("b", dentro(base))
    }

    @Test fun `un'app sta in un posto solo`() {
        val p = base.metti("a", "F")
        assertEquals("Fc", ordine(p))
        assertEquals("ba", dentro(p))
        assertEquals(p, p.metti("a", "F"))
        assertEquals(p, p.aggiungi("a"))
        assertEquals(p, p.metti("c", "non esiste"))
    }

    @Test fun `dall'elenco delle app si va dritti in cartella`() {
        val p = base.metti("z", "F")
        assertEquals("aFc", ordine(p))
        assertEquals("bz", dentro(p))
        assertEquals("aFcG", ordine(base.nuova("z", "G", "Altro")))
    }

    @Test fun `da una cartella all'altra`() {
        val p = base.metti("a", "F").nuova("a", "G", "Altro")
        assertEquals("FGc", ordine(p))
        assertEquals("a", dentro(p, "G"))
        val q = p.metti("b", "G")
        assertEquals("Gc", ordine(q))
        assertEquals("ab", dentro(q, "G"))
    }

    @Test fun `rimasta vuota sparisce`() {
        assertEquals(Preferite(listOf("a", "c")), base.togli("b"))
        assertEquals(Preferite(listOf("a", "b", "c")), base.estrai("b"))
        assertEquals("aGc", ordine(base.nuova("b", "G", "Altro")))
    }

    @Test fun `estratta va subito dopo la cartella`() =
        assertEquals("Fac", ordine(base.metti("a", "F").estrai("a")))

    @Test fun `sciolta lascia le app al suo posto`() =
        assertEquals(Preferite(listOf("b", "a", "c")), base.metti("a", "F").sciogli("F"))

    @Test fun `lo scambio vale nella griglia e dentro`() {
        val p = base.metti("a", "F")
        assertEquals("cF", ordine(p.scambia("F", "c")))
        assertEquals("ab", dentro(p.scambia("a", "b")))
        assertEquals(p, p.scambia("a", "c"))
    }

    @Test fun `una cartella senza posto non si perde`() =
        assertEquals("F", ordine(Preferite(emptyList(), base.cartelle).sistemate()))
}
