package com.garsal.solstizio

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.random.Random

/** Gli stili delle carte, in ordine di nascita. Una carta non cambia mai stile. */
enum class Stile { CLASSICO, TAROCCHI, OPERA, BOLOGNA }

/**
 * Le facce della carta. Il tema di un giorno è fisso: lo decide la data.
 * ⚠️ I nuovi temi vanno sempre IN FONDO: l'ordinale entra nel seme dei disegni
 * classici, e spostare i primi tre cambierebbe le carte già pescate.
 */
enum class Tema(val nome: String, val emoji: String) {
    SOLE("Il Sole", "☀️"),
    STELLE("Le Stelle", "✨"),
    MARE("Il Mare", "🌊"),
    LUNA("La Luna", "🌙"),
    MONTAGNA("La Montagna", "⛰️"),
    BOSCO("Il Bosco", "🌲"),
    AURORA("L'Aurora", "🌌");

    companion object {
        /** I temi dello stile classico (fino alla v1.0.3): solo i primi tre. */
        private const val CLASSICI = 3

        /**
         * Il giorno di un solstizio o di un equinozio è sempre del Sole: è la sua festa.
         * ⚠️ Una carta [classica] sorteggia fra i soli tre temi di allora, con lo
         * stesso seme: è così che le carte già pescate restano quelle che erano.
         */
        fun di(giorno: LocalDate, evento: Boolean, classica: Boolean): Tema =
            if (evento) SOLE
            else entries[Random(giorno.toEpochDay()).nextInt(if (classica) CLASSICI else entries.size)]
    }
}

/**
 * Tutto quel che l'app ricorda sta qui, sul telefono (con una copia sul server, [Raccolta]):
 * quali carte sono state scoperte e, per ciascuna, le temperature di quel
 * giorno. ⚠️ Le temperature si **congelano** alla scoperta: le previsioni di
 * Open-Meteo coprono pochi giorni indietro, e senza la fotografia una carta
 * del mese scorso non saprebbe più che tempo faceva.
 */
object Archivio {

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("solstizio", Context.MODE_PRIVATE)

    fun scoperte(ctx: Context): Set<LocalDate> =
        prefs(ctx).getStringSet("scoperte", emptySet())!!.mapNotNull {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }.toSet()

    fun scopri(ctx: Context, giorno: LocalDate) {
        val p = prefs(ctx)
        val s = p.getStringSet("scoperte", emptySet())!!.toMutableSet()
        s += giorno.toString()
        p.edit().putStringSet("scoperte", s).apply()
    }

    /**
     * Da che giorno vale lo stile tarocchi (v1.0.4). ⚠️ Si fissa UNA volta, al
     * primo avvio della versione nuova, al giorno dopo l'ultima carta già
     * scoperta (o a oggi, se non ce n'è): tutte le carte pescate prima restano
     * classiche — tema, disegno e retro — e quelle dopo nascono nello stile nuovo.
     */
    fun stileNuovoDal(ctx: Context): LocalDate {
        val p = prefs(ctx)
        p.getString("stile_nuovo_dal", null)?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull()?.let { return it } }
        val dal = scoperte(ctx).maxOrNull()?.plusDays(1) ?: LocalDate.now(Luogo.ZONA)
        p.edit().putString("stile_nuovo_dal", dal.toString()).apply()
        return dal
    }

    fun classica(ctx: Context, giorno: LocalDate): Boolean = giorno.isBefore(stileNuovoDal(ctx))

    /**
     * Da che giorno le carte sono OPERE d'arte (v1.0.5). Si fissa una volta, come
     * [stileNuovoDal] e dopo di lui: le carte pescate prima restano com'erano.
     */
    fun opereDal(ctx: Context): LocalDate {
        stileNuovoDal(ctx) // prima si fissa lo stile di prima, poi questo
        val p = prefs(ctx)
        p.getString("opere_dal", null)?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull()?.let { return it } }
        val dal = scoperte(ctx).maxOrNull()?.plusDays(1) ?: LocalDate.now(Luogo.ZONA)
        p.edit().putString("opere_dal", dal.toString()).apply()
        return dal
    }

    fun stile(ctx: Context, giorno: LocalDate): Stile = when {
        // ⚠️ Una carta-opera pescata nel 2027 prima di aggiornare l'app resta quella.
        !giorno.isBefore(CarteBologna.DAL) && operaDi(ctx, giorno) == null -> Stile.BOLOGNA
        giorno.isBefore(stileNuovoDal(ctx)) -> Stile.CLASSICO
        giorno.isBefore(opereDal(ctx)) -> Stile.TAROCCHI
        else -> Stile.OPERA
    }

    /** L'opera di una carta scoperta: SALVATA, così resta quella per sempre. */
    fun operaDi(ctx: Context, giorno: LocalDate): String? = prefs(ctx).getString("opera_$giorno", null)

    fun salvaOpera(ctx: Context, giorno: LocalDate, id: String) {
        prefs(ctx).edit().putString("opera_$giorno", id).apply()
    }

    /**
     * L'opera di un giorno: quella salvata, o la si sceglie e (se scoperta) la si salva.
     * ⚠️ Unica eccezione al «salvata resta»: un'opera della stagione sbagliata
     * (la 1.0.5–1.0.7 poteva dare l'estate in autunno) si risceglie e si risalva.
     */
    fun opera(ctx: Context, giorno: LocalDate, periodo: Periodo): Opera {
        operaDi(ctx, giorno)?.let { id ->
            Opere.perId(id)?.takeIf { Opere.ammessa(it, giorno, periodo) }?.let { return it }
        }
        val o = Opere.di(giorno, periodo)
        if (giorno in scoperte(ctx)) salvaOpera(ctx, giorno, o.id)
        return o
    }

    fun temperatureDi(ctx: Context, giorno: LocalDate): Temperature? =
        prefs(ctx).getString("carta_$giorno", null)?.let { runCatching { Temperature.da(JSONObject(it)) }.getOrNull() }

    fun congela(ctx: Context, giorno: LocalDate, t: Temperature) {
        prefs(ctx).edit().putString("carta_$giorno", t.json().toString()).apply()
    }

    /**
     * Aggiunge le carte lette dal server ([Raccolta]); dice se ce n'era qualcuna che qui mancava.
     * ⚠️ Aggiunge e basta: quel che c'è già su questo telefono — opera, temperature — resta com'è.
     */
    fun unisci(ctx: Context, carte: JSONArray): Boolean {
        val p = prefs(ctx)
        val qui = scoperte(ctx)
        val e = p.edit()
        val giorni = HashMap<LocalDate, Stile>()
        for (i in 0 until carte.length()) {
            val o = carte.getJSONObject(i)
            val g = LocalDate.parse(o.getString("giorno"))
            giorni[g] = Stile.valueOf(o.getString("stile"))
            if (!o.isNull("opera") && operaDi(ctx, g) == null) e.putString("opera_$g", o.getString("opera"))
            if (!o.isNull("temperature") && temperatureDi(ctx, g) == null) e.putString("carta_$g", o.getJSONObject("temperature").toString())
        }
        val nuovi = giorni.keys - qui
        // Su un telefono nuovo le due date degli stili sono «oggi»: si rimettono dov'erano, o le
        // carte del 2026 tornerebbero con un altro disegno.
        if (nuovi.isNotEmpty() && qui.none { it.isBefore(CarteBologna.DAL) }) {
            val vecchi = giorni.filterKeys { it.isBefore(CarteBologna.DAL) }
            if (vecchi.isNotEmpty()) {
                fun dopo(s: Stile) = vecchi.filterValues { it == s }.keys.maxOrNull()?.plusDays(1)
                val tarocchi = dopo(Stile.CLASSICO) ?: vecchi.keys.min()
                e.putString("stile_nuovo_dal", tarocchi.toString())
                e.putString("opere_dal", (dopo(Stile.TAROCCHI) ?: tarocchi).toString())
            }
        }
        e.putStringSet("scoperte", (qui + giorni.keys).map { it.toString() }.toSet()).apply()
        return nuovi.isNotEmpty()
    }
}
