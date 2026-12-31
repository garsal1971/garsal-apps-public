package com.garsal.pronuncia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le novità della v1.40.0: punti, ripasso severo, suoni deboli, parlato. */
class MiglioramentiTest {
    private val giorno = 24 * 60 * 60 * 1000L
    private val ora = 100 * giorno
    private val fermo: (List<Frase>) -> List<Frase> = { it }
    private fun frase(id: String, testo: String = id) = Frase(id, "A1", "viaggio", testo)
    private fun pp(a: Double, f: String? = null, e: String = "None") = Ripasso.ParolaPassata(a, e, f)

    @Test fun `il primo tentativo pesa il doppio del migliore`() {
        val m = mutableMapOf<String, Prova>()
        m.prova("a", 60.0); m.prova("a", 50.0); m.prova("a", 90.0)
        assertEquals(Prova(60.0, 90.0), m["a"])
        assertEquals(70.0, m.getValue("a").punti, 0.001)
        assertEquals(90.0, Prova(90.0, 90.0).punti, 0.001)
    }

    @Test fun `un suono sotto soglia non e una riuscita anche col voto alto`() {
        val parole = listOf(pp(90.0, "θ=45 ɪ=95"))
        assertFalse(Ripasso.superata(88.0, parole, 80.0, 70, 60))
        assertTrue(Ripasso.superata(88.0, parole, 80.0, 70, null))
        assertFalse(Ripasso.superata(70.0, listOf(pp(99.0)), 80.0, null, null))
    }

    @Test fun `parole saltate e in piu come nel giudizio`() {
        assertFalse(Ripasso.superata(90.0, listOf(pp(0.0, e = "Omission")), 80.0, 70, 60))
        assertTrue(Ripasso.superata(90.0, listOf(pp(0.0, e = "Omission")), 80.0, null, 60))
        assertTrue(Ripasso.superata(90.0, listOf(pp(95.0), pp(5.0, "t=1", "Insertion")), 80.0, 70, 60))
    }

    @Test fun `senza fonemi salvati decide il resto`() {
        assertTrue(Ripasso.superata(90.0, listOf(pp(90.0)), 80.0, 70, 60))
    }

    @Test fun `una frase bocciata per un suono torna subito`() {
        val s = Ripasso.stato(listOf(Passato("a", 88.0, ora, superata = false)), 80.0)
        assertEquals(0, s.diFila)
        assertTrue(Ripasso.scaduta(s, ora))
    }

    private fun mirata(n: Int, suoni: List<String>, storia: List<Passato> = emptyList()) = Ripasso.componiSuoni(
        listOf(frase("n1", "apple"), frase("n2", "think"), frase("n3", "house"), frase("n4", "north")),
        { Coppie.per(it, false).take(2) }, storia, n, ora, 80.0, suoni,
        { f, d -> ProfiloSuoni.contiene(f.testo, d, emptySet()) }, fermo,
    )

    @Test fun `la sessione mirata alterna suoni, coppie e catalogo`() {
        assertEquals(listOf("m-th-01", "m-h-01", "n2", "n3", "m-th-02"), mirata(5, listOf("θ", "h")).map { it.frase.id })
        assertEquals(listOf("θ", "h", "θ", "h", "θ"), mirata(5, listOf("θ", "h")).map { it.suono })
    }

    @Test fun `la sessione mirata non ripete e si ferma quando finisce`() {
        val s = mirata(50, listOf("θ", "h"))
        assertEquals(s.size, s.map { it.frase.id }.toSet().size)
        assertFalse("n1" in s.map { it.frase.id })
        assertTrue(mirata(5, emptyList()).isEmpty())
    }

    @Test fun `nella mirata una riuscita di ieri sera va in fondo`() {
        val s = mirata(4, listOf("θ"), listOf(Passato("m-th-01", 95.0, ora - giorno / 4)))
        assertEquals("m-th-02", s.first().frase.id)
        assertEquals("m-th-01", s.last().frase.id)
    }

    @Test fun `ogni suono tipico ha un consiglio e delle coppie`() {
        ProfiloSuoni.TIPICI.forEach { assertNotNull(Consigli.per(it)); assertTrue(Coppie.per(it, true).isNotEmpty()) }
        assertEquals(Consigli.per("ɹ"), Consigli.per("r"))
        assertEquals(Consigli.per("i"), Consigli.per("iː"))
        assertNull(Consigli.per("m"))
    }

    @Test fun `id unici e tradotti per coppie e domande`() {
        assertEquals(40, Domande.tutte.map { it.id }.toSet().size)
        val coppie = listOf("ɪ", "θ", "ð", "h", "æ", "ʌ", "ʊ", "ɔ", "ɜ", "ɑ", "v", "ŋ", "z", "ʃ", "r", "eɪ").flatMap { Coppie.per(it, false) }
        assertEquals(coppie.size, coppie.map { it.id }.toSet().size)
        assertEquals(coppie.size, Coppie.traduzioni.size)
        coppie.forEach { assertNotNull(it.id, Coppie.traduzioni[it.id]) }
    }

    private fun parte(testo: String, voto: Double, da: Double, a: Double, ritmo: Double? = null) = Parte(
        Esito(testo, voto, voto, voto, 0.0, testo.split(" ").map { Parola(it, voto, "None", listOf("θ" to voto)) }, ritmo), da, a)

    @Test fun `i pezzi di una risposta si pesano sulle parole e in ordine`() {
        val r = Parlato.unisci(listOf(parte("I really like to walk", 60.0, 3.0, 6.0, 50.0), parte("Yes", 90.0, 0.0, 1.0)))!!
        assertEquals("Yes I really like to walk", r.esito.riconosciuto)
        assertEquals(65.0, r.esito.pronuncia, 0.001)
        assertEquals(50.0, r.esito.ritmo!!, 0.001)
        assertEquals(60, r.alMinuto)
        assertEquals(listOf("θ"), Parlato.suoni(r.esito).map { it.fonema })
    }

    @Test fun `una risposta vuota o troppo corta`() {
        assertNull(Parlato.unisci(emptyList()))
        val r = Parlato.unisci(listOf(parte("Yes", 90.0, 0.0, 1.0)))!!
        assertTrue(r.corta); assertNull(r.alMinuto)
    }
}
