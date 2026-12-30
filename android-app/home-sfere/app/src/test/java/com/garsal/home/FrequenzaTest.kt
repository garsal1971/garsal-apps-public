package com.garsal.home

import org.junit.Assert.assertEquals
import org.junit.Test

class FrequenzaTest {
    private val giorno = 86_400_000L

    private fun app(nome: String) =
        AppInstallata("$nome#0", "p.$nome", nome, normalizza(nome), null, null, null, false)

    private val tutte = listOf("Zoom", "Banca", "Città", "Alba").map(::app)

    @Test fun `senza nessun uso e alfabetico`() = assertEquals(
        listOf("Alba", "Banca", "Città", "Zoom"),
        ordinaPerUso(tutte, emptyMap(), emptyMap(), 0).map { it.nome },
    )

    @Test fun `le piu aperte vengono prima`() {
        val usi = mapOf("Zoom#0" to Uso.MAI.conApertura(0).conApertura(1), "Banca#0" to Uso.MAI.conApertura(2))
        assertEquals(
            listOf("Zoom", "Banca", "Alba", "Città"),
            ordinaPerUso(tutte, usi, emptyMap(), 3).map { it.nome },
        )
    }

    @Test fun `i dati del sistema vincono sul conteggio locale`() {
        val usi = mapOf("Zoom#0" to Uso(50.0, 0))
        assertEquals("Alba", ordinaPerUso(tutte, usi, mapOf("p.Alba" to 3), 0).first().nome)
    }

    @Test fun `un uso vecchio sbiadisce`() {
        assertEquals(5.0, Uso(10.0, 0).valoreAl(14 * giorno), 1e-9)
        val usi = mapOf("Zoom#0" to Uso(10.0, 0), "Alba#0" to Uso(3.0, 60 * giorno))
        assertEquals("Alba", ordinaPerUso(tutte, usi, emptyMap(), 60 * giorno).first().nome)
    }

    @Test fun `le schermate interne non sono aperture`() = assertEquals(
        mapOf("a" to 2, "home" to 1),
        contaAperture(sequenceOf("a", "a", "a", "home", "a")),
    )

    @Test fun `la ricerca ignora accenti e maiuscole e tiene l'ordine`() {
        assertEquals(listOf("Città"), cerca(tutte, " CITTA ").map { it.nome })
        assertEquals(listOf("Banca", "Città", "Alba"), cerca(tutte, "a").map { it.nome })
        assertEquals(4, cerca(tutte, "  ").size)
    }

    @Test
    fun `nella barra un'app sta in un posto solo`() {
        assertEquals(listOf("", "b", "a"), conSceltaInBarra(listOf("a", "b", ""), 2, "a"))
        assertEquals(listOf("", "b", ""), conSceltaInBarra(listOf("a", "b", ""), 0, ""))
        assertEquals(listOf("a", "b", ""), conSceltaInBarra(listOf("a", "b", ""), 0, "a"))
    }
}
