package com.garsal.solstizio

import java.time.LocalDate
import kotlin.random.Random

/**
 * Le carte-opera (dalla v1.0.5): ogni carta è un'opera d'arte di pubblico dominio,
 * già impaginata come carta (`res/drawable-nodpi/opera_*.jpg`, preparate con
 * `scripts/carte_solstizio.py`). Sopra l'app scrive solo il giorno e le temperature.
 *
 * ⚠️ Un'opera già assegnata a una carta scoperta è SALVATA per id
 * ([Archivio.salvaOpera]): gli [Opera.id] non si cambiano e le immagini non si
 * tolgono, o le carte già pescate perderebbero il loro quadro.
 */
data class Opera(val id: String, val res: Int, val titolo: String, val autore: String, val anno: String)

/** Una collezione per stagione: l'autore della stagione e le sue opere. */
data class Collezione(val nome: String, val opere: List<Opera>)

object Opere {

    private fun mucha(id: String, res: Int, titolo: String, anno: String) =
        Opera("mucha_$id", res, titolo, "Alfons Mucha", anno)

    val MUCHA = Collezione(
        "Alfons Mucha",
        listOf(
            mucha("meriggio", R.drawable.opera_mucha_meriggio, "Lo splendore del giorno", "1899"),
            mucha("sera", R.drawable.opera_mucha_sera, "La meditazione della sera", "1899"),
            mucha("notte", R.drawable.opera_mucha_notte, "Il riposo della notte", "1899"),
            mucha("iris", R.drawable.opera_mucha_iris, "L'iris", "1898"),
            mucha("inverno", R.drawable.opera_mucha_inverno, "L'inverno (Le stagioni)", "1896"),
            mucha("primavera", R.drawable.opera_mucha_primavera, "La primavera (Le stagioni)", "1896"),
            mucha("estate", R.drawable.opera_mucha_estate, "L'estate (Le stagioni)", "1896"),
            mucha("autunno", R.drawable.opera_mucha_autunno, "L'autunno (Le stagioni)", "1896"),
            mucha("zodiaco", R.drawable.opera_mucha_zodiaco, "Zodiaco", "1896"),
            mucha("job", R.drawable.opera_mucha_job, "Job", "1896"),
            mucha("cerny", R.drawable.opera_mucha_cerny, "Zdeňka Černý", "1913"),
            mucha("camelie", R.drawable.opera_mucha_camelie, "La signora delle camelie", "1896"),
            mucha("papaveri", R.drawable.opera_mucha_papaveri, "Papaveri (Documents décoratifs)", "1902"),
            mucha("piselli", R.drawable.opera_mucha_piselli, "Piselli odorosi (Documents décoratifs)", "1902"),
            mucha("tavola38", R.drawable.opera_mucha_tavola38, "Tavola 38 (Documents décoratifs)", "1902"),
        ),
    )

    private val tutte = MUCHA.opere.associateBy { it.id }

    fun perId(id: String): Opera? = tutte[id]

    /**
     * La collezione di una stagione. Oggi c'è solo Mucha (la stagione che finisce
     * al solstizio d'inverno 2026); le prossime stagioni avranno il loro autore.
     */
    fun collezione(periodo: Periodo): Collezione = MUCHA

    private val PANNELLI = setOf("primavera", "estate", "autunno", "inverno")

    /**
     * L'opera di un giorno. ⚠️ Le opere di stagione (i pannelli «Le stagioni») si
     * usano solo nella loro stagione: dall'equinozio d'autunno al solstizio
     * d'inverno esce l'autunno, MAI l'estate o la primavera; il giorno del
     * solstizio/equinozio esce il pannello della stagione che comincia.
     * Le altre opere sono mescolate con un seme fisso e date in fila, così nella
     * stessa stagione non se ne ripete nessuna finché non sono finite.
     */
    private fun pannello(o: Opera) = o.id.substringAfter('_').takeIf { it in PANNELLI }

    /** La stagione in corso nel periodo, e quella che comincia il giorno dell'evento. */
    private fun stagioni(periodo: Periodo) = when (periodo.prossimo.tipo) {
        TipoEvento.SOLSTIZIO_INVERNO -> "autunno" to "inverno"
        TipoEvento.EQUINOZIO_PRIMAVERA -> "inverno" to "primavera"
        TipoEvento.SOLSTIZIO_ESTATE -> "primavera" to "estate"
        TipoEvento.EQUINOZIO_AUTUNNO -> "estate" to "autunno"
    }

    /** Un pannello di stagione sta bene solo nella sua stagione (o nel giorno in cui comincia). */
    fun ammessa(o: Opera, giorno: LocalDate, periodo: Periodo): Boolean {
        val p = pannello(o) ?: return true
        val (corrente, arriva) = stagioni(periodo)
        return p == corrente || (p == arriva && giorno == periodo.ultimo)
    }

    fun di(giorno: LocalDate, periodo: Periodo): Opera {
        val c = collezione(periodo).opere
        val (corrente, arriva) = stagioni(periodo)
        val festa = c.firstOrNull { pannello(it) == arriva }
        if (giorno == periodo.ultimo && festa != null) return festa
        val ordine = c.filter { pannello(it).let { p -> p == null || p == corrente } }
            .shuffled(Random(periodo.ultimo.toEpochDay()))
        val pos = periodo.giorni.indexOf(giorno).coerceAtLeast(0)
        return ordine[pos % ordine.size]
    }
}
