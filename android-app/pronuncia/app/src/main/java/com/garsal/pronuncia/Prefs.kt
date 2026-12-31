package com.garsal.pronuncia

import android.content.Context
import android.content.SharedPreferences

/** L'inglese su cui ci si esercita: decide la lingua della valutazione di
 *  Azure e le voci che leggono le frasi. Le frasi restano scritte all'inglese
 *  (colour, centre): la pronuncia cambia, l'ortografia no. */
enum class Accento(val lingua: String, val etichetta: String, val donna: String, val uomo: String) {
    BRITANNICO("en-GB", "🇬🇧 Britannico", "en-GB-SoniaNeural", "en-GB-RyanNeural"),
    AMERICANO("en-US", "🇺🇸 Americano", "en-US-AvaNeural", "en-US-AndrewNeural");

    companion object { fun da(n: String?) = entries.firstOrNull { it.name == n } ?: BRITANNICO }
}

/** La voce si sceglie per genere: il nome vero lo decide l'accento. */
enum class Voce {
    DONNA, UOMO;

    /** L'id che Azure vuole nel campo voce. */
    fun id(a: Accento) = if (this == UOMO) a.uomo else a.donna
    fun etichetta(a: Accento) = id(a).split('-').last().removeSuffix("Neural") +
        if (this == UOMO) " (uomo)" else " (donna)"

    companion object {
        /** ⚠️ Fino alla v1.7.0 si archiviava l'id della voce («en-GB-RyanNeural»):
         *  le preferenze vecchie si rileggono da lì. */
        fun da(s: String?) = entries.firstOrNull { it.name == s } ?: if (s?.contains("Ryan") == true) UOMO else DONNA
    }
}

/** I tre controlli severi del `Giudizio`, con la soglia di partenza per le
 *  frasi e per le parole singole (0 = spento). Su una parola sola il suono
 *  peggiore è il solo che dica qualcosa: la parola peggiore è lei stessa, e il
 *  ritmo di una parola non c'è. */
enum class Controllo(val chiave: String, val etichetta: String, val frase: Int, val parola: Int) {
    PAROLA("parola", "Parola peggiore", 70, 0),
    SUONO("suono", "Suono peggiore", 60, 50),
    RITMO("ritmo", "Ritmo e intonazione", 70, 0),
}

/** Da dove si ascolta nel ciclo a mani libere (`CicloService.instrada`). */
/** v1.36.0: quando a mani libere si riascolta la propria voce. Era un
 *  interruttore (`riascolto_ciclo`): acceso vale SEMPRE, spento MAI. */
enum class RiascoltoCiclo(val etichetta: String) {
    MAI("🔇 Mai"),
    SEMPRE("🔁 Sempre"),
    BOCCIATI("❌ Solo quando non supero"),
    /** v1.40.0: prima la voce inglese e subito dopo la propria. */
    CONFRONTO("🆚 Sempre, dopo la voce inglese");

    companion object { fun da(n: String?) = entries.firstOrNull { it.name == n } }
}

enum class Microfono(val etichetta: String) {
    TELEFONO("📱 Telefono"),
    CUFFIE("🎧 Cuffie Bluetooth"),
    /** Cuffie col filo USB (v1.17.0): niente collegamento SCO, si chiede ad
     *  `AudioRecord` di preferire il loro microfono (`Ascolto`). */
    USB("🔌 Cuffie USB");

    companion object { fun da(n: String?) = entries.firstOrNull { it.name == n } ?: TELEFONO }
}

/** In che lingua l'app commenta i tentativi. Si usa dalla fase 3. */
enum class LinguaFeedback(val etichetta: String) {
    INGLESE("🇬🇧 Inglese"),
    ITALIANO("🇮🇹 Italiano");

    companion object { fun da(n: String?) = entries.firstOrNull { it.name == n } ?: INGLESE }
}

/**
 * Preferenze e sessione, nelle preferenze di **questo** telefono.
 *
 * ⚠️ I token Supabase stanno qui e non in un archivio cifrato: è lo stesso
 * livello di protezione della sessione di supabase-kt nell'APK nativa. Con
 * quel token l'app chiede il token Azure, legge le traduzioni e, a fine
 * sessione, completa un'azione di Obiettivi passando dalle sue RPC.
 */
class Prefs(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("pronuncia", Context.MODE_PRIVATE)

    var accessToken: String?
        get() = p.getString("access_token", null)
        set(v) = p.edit().putString("access_token", v).apply()

    var refreshToken: String?
        get() = p.getString("refresh_token", null)
        set(v) = p.edit().putString("refresh_token", v).apply()

    var voce: Voce
        get() = Voce.da(p.getString("voce", null))
        set(v) = p.edit().putString("voce", v.name).apply()

    var accento: Accento
        get() = Accento.da(p.getString("accento", null))
        set(v) = p.edit().putString("accento", v.name).apply()

    /** I tre controlli severi (vedi `Giudizio`), con soglie diverse per le
     *  frasi e per le parole singole: la soglia, o `null` = spento.
     *  ⚠️ Le chiavi delle frasi sono quelle della v1.8.0: chi le aveva già
     *  cambiate le ritrova. Le parole hanno il suffisso `_parole`. */
    fun soglia(c: Controllo, parole: Boolean): Int? =
        p.getInt(chiave(c, parole), if (parole) c.parola else c.frase).takeIf { it > 0 }

    fun impostaSoglia(c: Controllo, parole: Boolean, v: Int?) =
        p.edit().putInt(chiave(c, parole), v ?: 0).apply()

    private fun chiave(c: Controllo, parole: Boolean) = "soglia_${c.chiave}" + if (parole) "_parole" else ""

    var microfono: Microfono
        get() = Microfono.da(p.getString("microfono", null))
        set(v) = p.edit().putString("microfono", v.name).apply()

    var linguaFeedback: LinguaFeedback
        get() = LinguaFeedback.da(p.getString("feedback", null))
        set(v) = p.edit().putString("feedback", v.name).apply()

    /** Il filtro dell'esercizio; `null` = tutti. */
    var livello: String?
        get() = p.getString("livello", null)
        set(v) = p.edit().putString("livello", v).apply()

    var tema: String?
        get() = p.getString("tema", null)
        set(v) = p.edit().putString("tema", v).apply()

    /** Cosa si esercita davanti allo schermo: le frasi intere o le parole sole. */
    var parole: Boolean
        get() = p.getBoolean("parole", false)
        set(v) = p.edit().putBoolean("parole", v).apply()

    /** Le stesse tre scelte per il ciclo a mani libere (v1.13.0): ogni scheda ha
     *  le sue. ⚠️ Finché non le si cambia valgono quelle dell'esercizio, che
     *  fino alla v1.12.0 erano le sole e le usava anche il ciclo. */
    var paroleCiclo: Boolean
        get() = if (p.contains("parole_ciclo")) p.getBoolean("parole_ciclo", false) else parole
        set(v) = p.edit().putBoolean("parole_ciclo", v).apply()

    var livelloCiclo: String?
        get() = if (p.contains("livello_ciclo")) p.getString("livello_ciclo", null)?.ifEmpty { null } else livello
        set(v) = p.edit().putString("livello_ciclo", v ?: "").apply()

    var temaCiclo: String?
        get() = if (p.contains("tema_ciclo")) p.getString("tema_ciclo", null)?.ifEmpty { null } else tema
        // v1.35.0: «Tutti» si scrive come stringa vuota. Con putString(null) la
        // chiave spariva e il ciclo ripiegava sul tema dell'Esercizio — anche
        // uno delle sole parole, cioè nessuna frase da dire.
        set(v) = p.edit().putString("tema_ciclo", v ?: "").apply()

    /** Quanti elementi in una sessione (v1.16.0), uno dei [QUANTE], per
     *  scheda: l'esercizio e il ciclo hanno ciascuno il suo. */
    var quante: Int
        get() = p.getInt("quante", 10).takeIf { it in QUANTE } ?: 10
        set(v) = p.edit().putInt("quante", v).apply()

    var quanteCiclo: Int
        get() = p.getInt("quante_ciclo", 10).takeIf { it in QUANTE } ?: 10
        set(v) = p.edit().putInt("quante_ciclo", v).apply()

    /** L'azione di Obiettivi che una sessione finita completa (`Obiettivo`);
     *  `null` = nessuna. Il titolo accanto, per mostrarla senza rete. */
    var azioneObiettivo: String?
        get() = p.getString("azione_obiettivo", null)
        set(v) = p.edit().putString("azione_obiettivo", v).apply()

    var azioneTitolo: String?
        get() = p.getString("azione_titolo", null)
        set(v) = p.edit().putString("azione_titolo", v).apply()

    /** Mani libere: dopo un tentativo DA RIPETERE l'app fa riascoltare la
     *  registrazione, poi dà il voto (v1.34.0: prima lo faceva sempre, anche
     *  quando era andata bene). Letta a ogni tentativo: cambiarla a ciclo
     *  acceso vale subito. */
    /** ⚠️ Chiave nuova (`riascolto_ciclo_modo`): la vecchia era un booleano, e
     *  finché la nuova non c'è si rilegge quella (acceso = SEMPRE, spento = MAI). */
    var riascoltoCiclo: RiascoltoCiclo
        get() = RiascoltoCiclo.da(p.getString("riascolto_ciclo_modo", null))
            ?: if (p.getBoolean("riascolto_ciclo", true)) RiascoltoCiclo.SEMPRE else RiascoltoCiclo.MAI
        set(v) = p.edit().putString("riascolto_ciclo_modo", v.name).apply()

    /** v1.38.0: la sicurezza minima con cui Vosk deve sentire un comando
     *  (`ComandiVoce`, da 0 a 1). Più bassa = li prende più facilmente, ma
     *  rischia di prendere per comando una parola. */
    var sicurezzaComandi: Double
        get() = p.getFloat("sicurezza_comandi", 0.7f).toDouble()
        set(v) = p.edit().putFloat("sicurezza_comandi", v.toFloat()).apply()

    /** Un id per questa installazione: con l'id locale del tentativo fa il
     *  `client_id` di `pr_tentativi`, che rende un rinvio innocuo. */
    val installazione: String
        get() = p.getString("installazione", null) ?: java.util.UUID.randomUUID().toString().also {
            p.edit().putString("installazione", it).apply()
        }

    /** Lo storico nato su altre installazioni è già stato ripreso. */
    var storicoRipreso: Boolean
        get() = p.getBoolean("storico_ripreso", false)
        set(v) = p.edit().putBoolean("storico_ripreso", v).apply()

    fun esci() = p.edit().remove("access_token").remove("refresh_token").apply()
}
