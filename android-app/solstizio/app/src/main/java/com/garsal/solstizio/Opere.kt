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

    /**
     * L'opera di un giorno: le opere della stagione mescolate con un seme fisso e
     * date in fila, così nella stessa stagione non se ne ripete nessuna finché
     * non sono finite. Il giorno del solstizio/equinozio ha l'opera più in tema.
     */
    fun di(giorno: LocalDate, periodo: Periodo): Opera {
        val c = collezione(periodo).opere
        val tema = when (periodo.prossimo.tipo) {
            TipoEvento.SOLSTIZIO_INVERNO -> "inverno"
            TipoEvento.EQUINOZIO_PRIMAVERA -> "primavera"
            TipoEvento.SOLSTIZIO_ESTATE -> "estate"
            TipoEvento.EQUINOZIO_AUTUNNO -> "autunno"
        }
        val festa = c.firstOrNull { it.id.endsWith("_$tema") }
        if (giorno == periodo.ultimo && festa != null) return festa
        val ordine = (c - setOfNotNull(festa)).shuffled(Random(periodo.ultimo.toEpochDay()))
        val pos = periodo.giorni.indexOf(giorno).coerceAtLeast(0)
        return ordine[pos % ordine.size]
    }
}
