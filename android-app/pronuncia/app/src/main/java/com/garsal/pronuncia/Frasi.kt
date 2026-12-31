package com.garsal.pronuncia

import android.content.Context
import org.json.JSONObject

/** Una frase — o una parola sola — da ripetere. `id` è stabile: dalla fase 5
 *  lo storico la cita per id. Le parole hanno l'id che comincia con `w-`.
 *
 *  [pronuncia] (v1.23.0) è la pronuncia britannica scritta all'italiana
 *  («house» → «àus»), campo `pron` di `words.json`: c'è sulle sole parole.
 *  ⚠️ È un aiuto approssimativo, non una trascrizione: l'accento grave segna
 *  la sillaba accentata. `null` = non c'è, e a schermo non si mostra niente. */
data class Frase(
    val id: String, val livello: String, val tema: String, val testo: String,
    val parola: Boolean = false, val pronuncia: String? = null,
)

/**
 * Le frasi stanno in `assets/phrases.json`, le parole sole in
 * `assets/words.json`, nell'APK: funzionano senza rete e non costano niente.
 * ⚠️ Gli `id` non si cambiano e non si riusano — lo storico li cita, e un id
 * riassegnato attribuirebbe a una frase nuova gli errori di un'altra.
 */
object Frasi {
    val LIVELLI = listOf("A1", "A2", "B1", "B2")
    val TEMI = linkedMapOf(
        "viaggio" to "✈️ Viaggio", "politica" to "🏛️ Politica", "storia" to "📜 Storia",
        "natura" to "🌿 Piante e animali", "citta" to "🏙️ Città e luoghi", "comuni" to "🔗 Parole di uso comune",
        "cibo" to "🍽️ Cibo", "casa" to "🏠 Casa e famiglia", "lavoro" to "💼 Lavoro", "salute" to "🩺 Salute",
        Corso.TEMA to "📘 Corso",
        // v1.40.0: non è un tema del catalogo ma un modo di comporre la
        // sessione (`Ripasso.componiSuoni`): solo elementi coi suoni deboli.
        SUONI to "🎯 I miei suoni deboli",
    )

    const val SUONI = "suoni"

    /** Il nome di un tema dello storico, compresi quelli che non si scelgono
     *  dalla tendina. */
    fun nomeTema(t: String): String = when (t) {
        Coppie.TEMA -> "👂 Coppie simili"
        Domande.TEMA -> "🗣️ Parlato libero"
        else -> TEMI[t] ?: t
    }

    /** ⚠️ Le frasi hanno sette temi — i tre di partenza e, dalla v1.33.0, i
     *  quattro quotidiani (cibo, casa, lavoro, salute) — le parole (v1.20.0)
     *  tutti e dieci: un tema senza frasi lascerebbe l'esercizio senza niente da dire. */
    val TEMI_FRASI = setOf("viaggio", "politica", "storia", "cibo", "casa", "lavoro", "salute", Corso.TEMA, SUONI)

    /** Un tema rimasto nelle preferenze ma tolto dal catalogo (v1.21.0:
     *  «famosi») vale «tutti»: filtrarci sopra non darebbe niente da dire. */
    fun temaValido(tema: String?): String? = tema?.takeIf { it in TEMI }

    /** v1.35.0: un tema che il catalogo scelto non ha (un tema delle sole
     *  parole con le frasi) vale «tutti», invece di non dare niente da dire. */
    fun temaValido(tema: String?, soloParole: Boolean): String? = temaValido(tema)?.takeIf { it in temi(soloParole) }

    fun temi(soloParole: Boolean): List<String> =
        if (soloParole) TEMI.keys.toList() else TEMI.keys.filter { it in TEMI_FRASI }

    @Volatile private var frasi: List<Frase>? = null
    @Volatile private var parole: List<Frase>? = null

    fun tutte(ctx: Context): List<Frase> = frasi ?: synchronized(this) {
        frasi ?: leggi(ctx, "phrases.json", "phrases", false).also { frasi = it }
    }

    fun parole(ctx: Context): List<Frase> = parole ?: synchronized(this) {
        parole ?: leggi(ctx, "words.json", "words", true).also { parole = it }
    }

    /** Le frasi o le parole, secondo quel che si è scelto di esercitare, più le
     *  voci del corso dello stesso tipo (v1.37.0, `pr_parole_corso`). */
    fun catalogo(ctx: Context, soloParole: Boolean): List<Frase> =
        (if (soloParole) parole(ctx) else tutte(ctx)) + Corso.voci(ctx).filter { it.parola == soloParole }

    private fun leggi(ctx: Context, file: String, chiave: String, parola: Boolean): List<Frase> {
        val testo = ctx.assets.open(file).bufferedReader().use { it.readText() }
        val arr = JSONObject(testo).getJSONArray(chiave)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Frase(
                o.getString("id"), o.getString("level"), o.getString("theme"), o.getString("text"), parola,
                o.optString("pron").takeIf { it.isNotBlank() },
            )
        }
    }

    /** Una frase (o parola) a caso fra quelle del filtro, diversa da [esclusa]
     *  quando si può. `null` nel filtro = tutti. */
    fun aCaso(ctx: Context, livello: String?, tema: String?, esclusa: String? = null, soloParole: Boolean = false): Frase? {
        val tema = temaValido(tema)
        val scelte = Corso.filtra(catalogo(ctx, soloParole), livello, tema)
        return scelte.filter { it.id != esclusa }.randomOrNull() ?: scelte.randomOrNull()
    }
}
