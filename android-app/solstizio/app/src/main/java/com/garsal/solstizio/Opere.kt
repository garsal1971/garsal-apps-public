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
/** [stagione]: "primavera" | "estate" | "autunno" | "inverno", o null se l'opera sta bene sempre. */
data class Opera(
    val id: String,
    val res: Int,
    val titolo: String,
    val autore: String,
    val anno: String,
    val stagione: String?,
)

/** Una collezione per stagione: l'autore della stagione e le sue opere. */
data class Collezione(val nome: String, val opere: List<Opera>)

object Opere {

    private const val PRI = "primavera"
    private const val EST = "estate"
    private const val AUT = "autunno"
    private const val INV = "inverno"

    private fun mucha(id: String, res: Int, titolo: String, anno: String, stagione: String?) =
        Opera("mucha_$id", res, titolo, "Alfons Mucha", anno, stagione)

    val MUCHA = Collezione(
        "Alfons Mucha",
        listOf(
            mucha("meriggio", R.drawable.opera_mucha_meriggio, "Lo splendore del giorno", "1899", EST),
            mucha("sera", R.drawable.opera_mucha_sera, "La meditazione della sera", "1899", AUT),
            mucha("notte", R.drawable.opera_mucha_notte, "Il riposo della notte", "1899", INV),
            mucha("iris", R.drawable.opera_mucha_iris, "L'iris", "1898", PRI),
            mucha("inverno", R.drawable.opera_mucha_inverno, "L'inverno (Le stagioni)", "1896", INV),
            mucha("primavera", R.drawable.opera_mucha_primavera, "La primavera (Le stagioni)", "1896", PRI),
            mucha("estate", R.drawable.opera_mucha_estate, "L'estate (Le stagioni)", "1896", EST),
            mucha("autunno", R.drawable.opera_mucha_autunno, "L'autunno (Le stagioni)", "1896", AUT),
            mucha("zodiaco", R.drawable.opera_mucha_zodiaco, "Zodiaco", "1896", null),
            mucha("job", R.drawable.opera_mucha_job, "Job", "1896", null),
            mucha("cerny", R.drawable.opera_mucha_cerny, "Zdeňka Černý", "1913", null),
            mucha("camelie", R.drawable.opera_mucha_camelie, "La signora delle camelie", "1896", INV),
            mucha("papaveri", R.drawable.opera_mucha_papaveri, "Papaveri (Documents décoratifs)", "1902", EST),
            mucha("piselli", R.drawable.opera_mucha_piselli, "Piselli odorosi (Documents décoratifs)", "1902", PRI),
            mucha("autunno1897", R.drawable.opera_mucha_autunno1897, "L'autunno (Le stagioni)", "1897", AUT),
            mucha("inverno1897", R.drawable.opera_mucha_inverno1897, "L'inverno (Le stagioni)", "1897", INV),
            mucha("luna", R.drawable.opera_mucha_luna, "Chiaro di luna (La Luna e le Stelle)", "1902", INV),
            mucha("stella_polare", R.drawable.opera_mucha_stella_polare, "La stella polare (La Luna e le Stelle)", "1902", INV),
            mucha("stella_mattino", R.drawable.opera_mucha_stella_mattino, "La stella del mattino (La Luna e le Stelle)", "1902", INV),
            mucha("erica", R.drawable.opera_mucha_erica, "L'erica delle scogliere", "1902", AUT),
            mucha("rubino", R.drawable.opera_mucha_rubino, "Il rubino (Le pietre preziose)", "1900", INV),
            mucha("topazio", R.drawable.opera_mucha_topazio, "Il topazio (Le pietre preziose)", "1900", AUT),
            mucha("ametista", R.drawable.opera_mucha_ametista, "L'ametista (Le pietre preziose)", "1900", PRI),
            mucha("tavola38", R.drawable.opera_mucha_tavola38, "Tavola 38 (Documents décoratifs)", "1902", EST),
        ),
    )

    private val tutte = MUCHA.opere.associateBy { it.id }

    fun perId(id: String): Opera? = tutte[id]

    /**
     * La collezione di una stagione. Oggi c'è solo Mucha (la stagione che finisce
     * al solstizio d'inverno 2026); le prossime stagioni avranno il loro autore.
     */
    fun collezione(periodo: Periodo): Collezione = MUCHA

    /** La stagione in corso nel periodo, e quella che comincia il giorno dell'evento. */
    private fun stagioni(periodo: Periodo) = when (periodo.prossimo.tipo) {
        TipoEvento.SOLSTIZIO_INVERNO -> AUT to INV
        TipoEvento.EQUINOZIO_PRIMAVERA -> INV to PRI
        TipoEvento.SOLSTIZIO_ESTATE -> PRI to EST
        TipoEvento.EQUINOZIO_AUTUNNO -> EST to AUT
    }

    /**
     * Un'opera sta bene in un periodo se è della stagione in corso o di quella che
     * arriva (verso il solstizio d'inverno: autunno o inverno, MAI estate o
     * primavera). Le opere senza stagione vanno bene sempre, ma si danno solo se
     * mancano quelle di stagione.
     */
    fun ammessa(o: Opera, giorno: LocalDate, periodo: Periodo): Boolean {
        val s = o.stagione ?: return true
        val (corrente, arriva) = stagioni(periodo)
        return s == corrente || s == arriva
    }

    /**
     * L'opera di un giorno: il giorno dell'evento il pannello delle «Stagioni»
     * (1896) della stagione che comincia; gli altri giorni le opere di stagione,
     * mescolate con un seme fisso e date in fila (giorni vicini, opere diverse).
     */
    fun di(giorno: LocalDate, periodo: Periodo): Opera {
        val c = collezione(periodo).opere
        val (corrente, arriva) = stagioni(periodo)
        val festa = c.firstOrNull { it.id.endsWith("_$arriva") }
        if (giorno == periodo.ultimo && festa != null) return festa
        val diStagione = c.filter { it != festa && (it.stagione == corrente || it.stagione == arriva) }
        val ordine = diStagione.ifEmpty { c.filter { it.stagione == null } }.ifEmpty { c }
            .shuffled(Random(periodo.ultimo.toEpochDay()))
        val pos = periodo.giorni.indexOf(giorno).coerceAtLeast(0)
        return ordine[pos % ordine.size]
    }
}
