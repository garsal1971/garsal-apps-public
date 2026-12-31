package com.garsal.appsphere.home

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.garsal.appsphere.core.AuthRepo
import com.garsal.appsphere.core.ModalitaNascosta
import com.garsal.appsphere.core.messaggioBreve
import com.garsal.appsphere.premi.PremiRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class BollaSalvata(
    val htmlFile: String,
    val nome: String,
    val descrizione: String,
    val punteggio: Int,
    val colore: String,
    val riservata: Boolean,
    val route: String,
    // Le bolle salvate prima della v1.0.92 non ce l'hanno: `false` vuol dire
    // che per quel primo avvio il numero sotto la bolla non si scrive, finché
    // non arrivano i dati freschi. Il contrario sommerebbe dei conteggi.
    val contaPunti: Boolean = false,
)

/** Le preferenze della home che legge anche [SfereProvider]. */
internal object CacheBolle {
    const val PREFS = "appsphere"
    const val CHIAVE = "bolle_cache"
    const val LORDO = "totale_lordo"
    const val SPESI = "punti_spesi"
}

data class HomeState(
    val bolle: List<Bolla> = emptyList(),
    /**
     * 🗄️ Il cassetto (APK 1.0.119, gemello di quello di `index.html` v1.10): gli `htmlFile` delle
     * bolle trascinate sopra il cassetto. Vive nelle preferenze di questo telefono, e i
     * punti di quelle app continuano a contare nel totale.
     */
    val cassetto: Set<String> = emptySet(),
    /** 📋 Il recap del giorno (gemello di quello di index.html): null finché non è letto. */
    val recap: DatiRecap? = null,
    val recapCaricamento: Boolean = false,
    val recapAperto: Boolean = false,
    /** Le chiavi dei box del recap tolti oggi su questo telefono. */
    val recapTolti: Set<String> = emptySet(),
    val caricamento: Boolean = true,
    val errore: String? = null,
    val modalitaNascosta: Boolean = false,
    /** La sequenza da indovinare, letta da `cm_settings`. Vuota = codice spento. */
    val sequenza: List<String> = emptyList(),
    /** Il widget del codice è aperto e le bolle si toccano per il colore. */
    val inCattura: Boolean = false,
    /** I colori toccati finora, uno per casella. */
    val coloriCatturati: List<String> = emptyList(),
    /**
     * Punti guadagnati: la somma dei punteggi di **tutte** le app attive, meno
     * quelle il cui numero è un conteggio e non un punteggio ([Bolla.contaPunti]).
     */
    val totaleLordo: Int = 0,
    /** Punti già spesi in premi (`cm_rewards_log`). */
    val puntiSpesi: Int = 0,
    /**
     * La somma dei numeri delle app riservate, per il riquadro rosso scuro che
     * compare accanto al totale **solo in modalità nascosta**. Non entra in
     * [totaleLordo] e non compra niente.
     *
     * ⚠️ **Non si tiene in cache**, come le bolle riservate e per la stessa
     * ragione: al prossimo avvio la modalità nascosta è spenta, e un numero
     * delle app nascoste rimasto nelle preferenze è un pezzo di quel che la
     * modalità esiste per non far vedere.
     */
    val totaleRiservate: Int = 0,
    /** Quante app riservate ci sono: a zero il riquadro non si disegna. */
    val appRiservate: Int = 0,
) {
    /**
     * Quello che il riquadro in basso mostra, e con cui si comprano i premi:
     * guadagnati meno spesi, anche negativo (il debito si vede). È la stessa cifra di
     * `updateScorePanel()` nel web — se le due divergono, un premio comprabile
     * da una parte non lo è dall'altra.
     */
    val totaleNetto: Int get() = totaleLordo - puntiSpesi

    /** Le bolle da disegnare in home: tutte tranne quelle nel cassetto. */
    val bolleInHome: List<Bolla> get() = bolle.filter { it.htmlFile !in cassetto }

    /** Le bolle nel cassetto, fra quelle che oggi si vedrebbero. */
    val bolleNelCassetto: List<Bolla> get() = bolle.filter { it.htmlFile in cassetto }

    /**
     * Quante caselle disegnare. Le tre del web (`hiddenSeqLength || 3`) sono il
     * ripiego: finché la sequenza non è arrivata il widget si apre lo stesso,
     * ma il confronto lo farà su una sequenza vuota e non aprirà niente.
     */
    val caselle: Int get() = sequenza.size.takeIf { it > 0 } ?: 3
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val prefs = app.getSharedPreferences(CacheBolle.PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Chiude il widget del codice se nessuno lo tocca più: i 15 s del web. */
    private var chiusuraCattura: Job? = null

    /** La lettura del recap in corso, per non farne due insieme. Sta prima di `init`, che la usa. */
    private var recapInCorso: Job? = null

    init {
        _state.value = _state.value.copy(
            cassetto = prefs.getStringSet(CHIAVE_CASSETTO, emptySet()).orEmpty().toSet()
        )
        // Le bolle in cache si disegnano subito, prima ancora di parlare col
        // database: all'avvio si vede la home popolata invece di una rotella.
        // Poi i dati veri le sostituiscono.
        leggiCache()
        _state.value = _state.value.copy(recapTolti = leggiTolti())
        ricarica()
        apriRecap(auto = true)
        caricaSequenza()

        // La modalità nascosta vive fuori dal ViewModel — la leggono anche le
        // altre schermate — ma la home deve ridisegnarsi quando cambia.
        viewModelScope.launch {
            ModalitaNascosta.attiva.collect { attiva ->
                if (attiva != _state.value.modalitaNascosta) {
                    _state.value = _state.value.copy(modalitaNascosta = attiva)
                    ricarica()
                }
            }
        }
    }

    private fun caricaSequenza() {
        viewModelScope.launch {
            val seq = HomeRepository.sequenzaNascosta()
            _state.value = _state.value.copy(sequenza = seq)
        }
    }

    fun ricarica() {
        viewModelScope.launch {
            _state.value = _state.value.copy(caricamento = true, errore = null)
            try {
                AuthRepo.assicuraSessione()
                // ⚠️ Se il server dice comunque che il token è scaduto (orologio del
                // telefono storto, chiavi ruotate) si rinnova a forza e si riprova UNA volta.
                val (dati, spesi) = try {
                    HomeRepository.carica(_state.value.modalitaNascosta) to PremiRepository.puntiSpesi()
                } catch (e: Exception) {
                    if (e.message?.contains("JWT expired", ignoreCase = true) != true) throw e
                    AuthRepo.assicuraSessione(forza = true)
                    HomeRepository.carica(_state.value.modalitaNascosta) to PremiRepository.puntiSpesi()
                }
                _state.value = _state.value.copy(
                    bolle = dati.bolle,
                    caricamento = false,
                    totaleLordo = dati.totaleLordo,
                    puntiSpesi = spesi,
                    totaleRiservate = dati.totaleRiservate,
                    appRiservate = dati.appRiservate,
                )
                salvaCache(dati.bolle, dati.totaleLordo, spesi)
            } catch (e: Exception) {
                Log.w("AppSphereHome", "caricamento home fallito", e)
                _state.value = _state.value.copy(
                    caricamento = false,
                    // Se in cache c'era qualcosa le bolle restano a schermo:
                    // meglio dei punteggi di ieri che una pagina vuota.
                    // ⚠️ messaggioBreve e non e.message: quello di supabase-kt porta in
                    // coda URL e header, token compreso, e finiva a schermo così.
                    errore = e.messaggioBreve("Caricamento non riuscito"),
                )
            }
        }
    }

    // ── 🗄️ Cassetto ──────────────────────────────────────────────────────────

    /** Doppio tocco su una bolla: esce dalla home e va nel cassetto. */
    fun mettiNelCassetto(htmlFile: String) = scriviCassetto(_state.value.cassetto + htmlFile)

    /** Tocco su un'app nel cassetto: torna in home. */
    fun togliDalCassetto(htmlFile: String) = scriviCassetto(_state.value.cassetto - htmlFile)

    private fun scriviCassetto(nuovo: Set<String>) {
        _state.value = _state.value.copy(cassetto = nuovo)
        // ⚠️ Una copia: getStringSet restituisce un insieme che non va modificato.
        prefs.edit().putStringSet(CHIAVE_CASSETTO, HashSet(nuovo)).apply()
    }

    // ── Codice a colori ─────────────────────────────────────────────────────
    //
    // Gli stessi quattro passaggi del launcher: pressione lunga sullo sfondo →
    // si toccano le bolle e ognuna mette il **suo colore** nella casella
    // successiva → la freccia confronta. Il codice non è scritto da nessuna
    // parte nell'app: sta in `cm_settings`, e senza quella riga non si apre.

    /** Pressione lunga sul campo delle bolle: apre il widget del codice. */
    fun apriCattura() {
        _state.value = _state.value.copy(inCattura = true, coloriCatturati = emptyList())
        chiusuraCattura?.cancel()
        chiusuraCattura = viewModelScope.launch {
            delay(ATTESA_CATTURA)
            chiudiCattura()
        }
    }

    fun chiudiCattura() {
        chiusuraCattura?.cancel()
        chiusuraCattura = null
        _state.value = _state.value.copy(inCattura = false, coloriCatturati = emptyList())
    }

    /**
     * Una bolla toccata a widget aperto: il suo colore entra nella casella
     * successiva. Piene tutte le caselle, il tocco dopo **ricomincia da capo**
     * invece di ignorare — sbagliando il primo colore, altrimenti, si sarebbe
     * costretti a chiudere e riaprire.
     */
    fun catturaColore(colore: String) {
        val stato = _state.value
        val presi = if (stato.coloriCatturati.size >= stato.caselle) emptyList()
        else stato.coloriCatturati
        _state.value = stato.copy(coloriCatturati = presi + colore)
        // Ogni tocco rimanda la chiusura: il tempo serve a chi sta digitando,
        // non a chi ha aperto il widget per sbaglio.
        chiusuraCattura?.cancel()
        chiusuraCattura = viewModelScope.launch {
            delay(ATTESA_CATTURA)
            chiudiCattura()
        }
    }

    /**
     * Confronta e, se torna, **inverte** la modalità nascosta — il codice la
     * accende e la rispegne, come `checkSequence()`. Un confronto sbagliato non
     * dice niente: chiude il widget e basta.
     */
    fun verificaCodice() {
        val stato = _state.value
        val colori = stato.coloriCatturati
        chiudiCattura()
        if (stato.sequenza.isEmpty()) {
            Log.w("AppSphereHome", "nessuna sequenza in cm_settings: il codice non può aprire niente")
            return
        }
        val torna = colori.size == stato.sequenza.size &&
            colori.zip(stato.sequenza).all { (a, b) -> a.equals(b, ignoreCase = true) }
        if (torna) ModalitaNascosta.cambia()
    }

    /** L'occhio: spegne la modalità nascosta senza rifare il codice. */
    fun spegniModalitaNascosta() {
        chiudiCattura()
        ModalitaNascosta.spegni()
    }

    // ── 📋 Recap del giorno ─────────────────────────────────────────────────
    //
    // Si apre da solo alla PRIMA apertura della giornata su questo telefono
    // (`recap_giorno`), e quando si vuole dal 📋. L'apertura automatica segna
    // il giorno solo quando il recap compare davvero: senza dati (rete giù) si
    // riprova alla prossima apertura — la stessa regola di apriRecap() nel web.

    fun apriRecap(auto: Boolean) {
        val oggi = java.time.LocalDate.now().toString()
        if (auto && prefs.getString(CHIAVE_RECAP_GIORNO, null) == oggi) return
        if (!auto) _state.value = _state.value.copy(recapAperto = true)
        _state.value = _state.value.copy(recapTolti = leggiTolti())
        val giaLetto = _state.value.recap?.letto == oggi
        if (auto && giaLetto) return
        if (recapInCorso?.isActive == true) return
        recapInCorso = viewModelScope.launch {
            _state.value = _state.value.copy(recapCaricamento = true)
            val dati = try {
                AuthRepo.assicuraSessione()
                RecapRepository.carica()
            } catch (e: Exception) {
                Log.w("AppSphereHome", "recap non letto: ${e.messaggioBreve()}")
                null
            }
            _state.value = _state.value.copy(recap = dati ?: _state.value.recap, recapCaricamento = false)
            if (auto && dati != null) {
                prefs.edit().putString(CHIAVE_RECAP_GIORNO, oggi).apply()
                _state.value = _state.value.copy(recapAperto = true)
            }
        }
    }

    fun chiudiRecap() {
        _state.value = _state.value.copy(recapAperto = false)
    }

    /** I box tolti valgono per OGGI: un elenco di un altro giorno è vuoto. */
    private fun leggiTolti(): Set<String> {
        val oggi = java.time.LocalDate.now().toString()
        if (prefs.getString(CHIAVE_TOLTI_GIORNO, null) != oggi) return emptySet()
        return prefs.getStringSet(CHIAVE_TOLTI, emptySet()).orEmpty().toSet()
    }

    fun togliDalRecap(chiave: String) = scriviTolti(leggiTolti() + chiave)

    fun rimettiNelRecap() = scriviTolti(emptySet())

    private fun scriviTolti(tolti: Set<String>) {
        _state.value = _state.value.copy(recapTolti = tolti)
        prefs.edit()
            .putString(CHIAVE_TOLTI_GIORNO, java.time.LocalDate.now().toString())
            .putStringSet(CHIAVE_TOLTI, HashSet(tolti))
            .apply()
    }

    /**
     * Rilegge i soli punti spesi, al ritorno dal catalogo premi.
     *
     * I punteggi delle app non possono essere cambiati nel frattempo — di là
     * non si tocca nessuna app — e rifarli vorrebbe dire una `score_query` per
     * riga per vedere gli stessi numeri di un momento fa.
     */
    fun ricaricaPuntiSpesi() {
        viewModelScope.launch {
            val spesi = PremiRepository.puntiSpesi()
            _state.value = _state.value.copy(puntiSpesi = spesi)
            salvaCache(_state.value.bolle, _state.value.totaleLordo, spesi)
        }
    }

    private fun leggiCache() {
        val grezzo = prefs.getString(CHIAVE_CACHE, null) ?: return
        try {
            val bolle = json.decodeFromString<List<BollaSalvata>>(grezzo).map {
                Bolla(it.htmlFile, it.nome, it.descrizione, it.punteggio, it.colore, it.riservata, it.route, it.contaPunti)
            }
            // Una bolla in cache che nel frattempo non è più portata va buttata,
            // o si aprirebbe una rotta che non esiste più.
            val valide = bolle.filter { PortedApps.perHtmlFile.containsKey(it.htmlFile) }
            _state.value = _state.value.copy(
                bolle = valide,
                // Il totale si tiene in cache insieme alle bolle: mostrare il
                // solo lordo mentre i punti spesi arrivano darebbe un numero
                // più alto del vero, che poi cala sotto gli occhi.
                totaleLordo = prefs.getInt(CHIAVE_LORDO, 0),
                puntiSpesi = prefs.getInt(CHIAVE_SPESI, 0),
            )
        } catch (e: Exception) {
            Log.w("AppSphereHome", "cache bolle illeggibile, la butto: ${e.message}")
            prefs.edit().remove(CHIAVE_CACHE).apply()
        }
    }

    private fun salvaCache(bolle: List<Bolla>, lordo: Int, spesi: Int) {
        // Le riservate non finiscono in cache: al prossimo avvio la modalità
        // nascosta è spenta, e comparirebbero prima che qualcuno la riaccenda.
        val daSalvare = bolle.filterNot { it.riservata }.map {
            BollaSalvata(it.htmlFile, it.nome, it.descrizione, it.punteggio, it.colore, it.riservata, it.route, it.contaPunti)
        }
        try {
            prefs.edit()
                .putString(CHIAVE_CACHE, json.encodeToString(daSalvare))
                .putInt(CHIAVE_LORDO, lordo)
                .putInt(CHIAVE_SPESI, spesi)
                .apply()
            SfereProvider.avvisa(getApplication())
        } catch (e: Exception) {
            Log.w("AppSphereHome", "cache bolle non salvata: ${e.message}")
        }
    }

    private companion object {
        const val CHIAVE_CACHE = CacheBolle.CHIAVE
        const val CHIAVE_LORDO = CacheBolle.LORDO
        const val CHIAVE_SPESI = CacheBolle.SPESI

        /** I 15 secondi di inattività dopo cui il widget si richiude (web: `captureTimeout`). */
        const val ATTESA_CATTURA = 15_000L
        const val CHIAVE_CASSETTO = "home_cassetto"
        const val CHIAVE_RECAP_GIORNO = "recap_giorno"
        const val CHIAVE_TOLTI = "recap_tolti"
        const val CHIAVE_TOLTI_GIORNO = "recap_tolti_giorno"
    }
}
