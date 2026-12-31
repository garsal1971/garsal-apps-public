package com.garsal.pronuncia

/** Un pezzo di risposta come lo chiude Azure, con inizio e fine in secondi. */
data class Parte(val esito: Esito, val inizio: Double, val fine: Double)

/** Una risposta intera del parlato libero. [secondi]: dalla prima all'ultima
 *  parola, pause comprese. */
data class Risposta(val esito: Esito, val secondi: Double) {
    val parole: Int get() = esito.parole.size
    /** Parole al minuto; `null` = troppo poco per dirlo. */
    val alMinuto: Int? get() = if (secondi >= 3 && parole >= MINIMO) Math.round(parole / secondi * 60).toInt() else null
    val corta: Boolean get() = parole < MINIMO

    companion object { const val MINIMO = 5 }
}

/**
 * Il parlato libero (v1.40.0): si risponde a una domanda con parole proprie.
 *
 * Azure valuta una voce lunga a pezzi (uno per frase); qui si rimettono
 * insieme. Ogni punteggio è la media pesata sulle parole del pezzo: un «Yes.»
 * iniziale non deve contare quanto una frase di venti parole. ⚠️ Il ritmo si
 * media sui soli pezzi che ce l'hanno. ⚠️ La completezza non esiste senza un
 * testo da leggere: vale 100 e a schermo non si mostra.
 */
object Parlato {
    fun unisci(parti: List<Parte>): Risposta? {
        val buone = parti.filter { it.esito.parole.isNotEmpty() }.sortedBy { it.inizio }
        if (buone.isEmpty()) return null
        fun media(l: List<Parte>, di: (Esito) -> Double) =
            l.sumOf { di(it.esito) * it.esito.parole.size } / l.sumOf { it.esito.parole.size }
        val conRitmo = buone.filter { it.esito.ritmo != null }
        return Risposta(
            Esito(
                riconosciuto = buone.joinToString(" ") { it.esito.riconosciuto.trim() },
                pronuncia = media(buone) { it.pronuncia },
                accuratezza = media(buone) { it.accuratezza },
                fluidita = media(buone) { it.fluidita },
                completezza = 100.0,
                parole = buone.flatMap { it.esito.parole },
                ritmo = if (conRitmo.isEmpty()) null else media(conRitmo) { it.ritmo!! },
            ),
            secondi = buone.maxOf { it.fine } - buone.first().inizio,
        )
    }

    /** I suoni venuti peggio in questa risposta, al più [quanti]. */
    fun suoni(e: Esito, quanti: Int = 3): List<StatSuono> = ProfiloSuoni
        .calcola(e.parole.mapNotNull { p -> ProfiloSuoni.codifica(p.fonemi)?.let { Storico.normalizza(p.testo) to it } })
        .filter { it.media < ProfiloSuoni.SOGLIA_DEBOLE }.take(quanti)
}
