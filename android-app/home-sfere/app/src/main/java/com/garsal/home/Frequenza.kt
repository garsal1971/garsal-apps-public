package com.garsal.home

import java.text.Normalizer
import kotlin.math.pow

/**
 * Quante volte si apre un'app, con la memoria che sbiadisce.
 *
 * Un contatore semplice premierebbe per sempre le app usate tanto un anno fa.
 * Qui ogni apertura vale 1 e si dimezza ogni [DIMEZZA_GIORNI]: l'ordine segue
 * le abitudini di adesso, e bastano due numeri per app invece dello storico.
 */
data class Uso(val punti: Double, val al: Long) {

    fun valoreAl(ora: Long): Double {
        val giorni = (ora - al).coerceAtLeast(0) / 86_400_000.0
        return punti * 0.5.pow(giorni / DIMEZZA_GIORNI)
    }

    fun conApertura(ora: Long) = Uso(valoreAl(ora) + 1.0, ora)

    companion object {
        const val DIMEZZA_GIORNI = 14.0
        val MAI = Uso(0.0, 0L)
    }
}

/**
 * Aperture per pacchetto, dalla sequenza dei pacchetti passati in primo piano.
 *
 * Un'app che cambia schermata al suo interno torna in primo piano più volte di
 * fila: quelle non sono aperture, quindi si conta solo il cambio di pacchetto.
 */
fun contaAperture(inPrimoPiano: Sequence<String>): Map<String, Int> {
    val conta = HashMap<String, Int>()
    var precedente: String? = null
    for (p in inPrimoPiano) {
        if (p != precedente) conta[p] = (conta[p] ?: 0) + 1
        precedente = p
    }
    return conta
}

/** Minuscolo e senza accenti: «perché» si trova anche scrivendo «perche». */
fun normalizza(testo: String): String =
    Normalizer.normalize(testo.trim().lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

/**
 * Le più usate prima, a parità in ordine alfabetico.
 *
 * `aperture` arriva dal sistema solo se si è concesso l'accesso ai dati di
 * utilizzo; `usi` sono le aperture fatte da questa Home, e fanno da
 * spareggio — o da criterio unico, senza quel permesso.
 */
fun ordinaPerUso(
    app: List<AppInstallata>,
    usi: Map<String, Uso>,
    aperture: Map<String, Int>,
    ora: Long,
): List<AppInstallata> = app.sortedWith(
    compareByDescending<AppInstallata> { aperture[it.pacchetto] ?: 0 }
        .thenByDescending { (usi[it.chiave] ?: Uso.MAI).valoreAl(ora) }
        .thenBy { it.nomeRicerca }
)

/** Il filtro non riordina: anche fra i risultati la più usata resta prima. */
fun cerca(app: List<AppInstallata>, testo: String): List<AppInstallata> {
    val q = normalizza(testo)
    return if (q.isEmpty()) app else app.filter { q in it.nomeRicerca }
}
