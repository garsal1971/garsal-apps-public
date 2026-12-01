package com.garsal.appsphere.abituati

import com.garsal.appsphere.core.messaggioBreve
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

data class AbituatiState(
    val abitudini: List<HbAbitudine> = emptyList(),
    val spunte: List<HbSpunta> = emptyList(),
    val archivio: List<HbArchiviato> = emptyList(),
    val categorie: List<HbCategoria> = emptyList(),
    /** 🔔 Le regole di promemoria (una per canale) e gli anticipi proponibili. */
    val regole: List<HbRegola> = emptyList(),
    val preset: List<HbPreset> = emptyList(),
    /** ⚙️ Il registro delle operazioni, gemello della console di debug del web (ultime 100). */
    val registro: List<String> = emptyList(),
    /** Lo streak per abitudine, calcolato da `hb_streak`. */
    val streak: Map<String, Int> = emptyMap(),
    /** Le cerimonie che aspettano: stack vinti e game over. */
    val daFesteggiare: List<HbEsito> = emptyList(),
    val gameOver: List<HbEsito> = emptyList(),
    val caricamento: Boolean = true,
    val errore: String? = null,
    val messaggio: String? = null,
) {
    fun categoria(id: String?): HbCategoria? = id?.let { c -> categorie.firstOrNull { it.id == c } }

    fun streakDi(abitudine: HbAbitudine): Int = streak[abitudine.id] ?: 0

    /** I canali accesi di un'abitudine, come le campanelle della scheda web. */
    fun canali(abitudineId: String): String {
        val c = regole.filter { it.abitudineId == abitudineId }.map { it.canale }
        return listOfNotNull("📱".takeIf { "telegram" in c }, "📲".takeIf { "android" in c }).joinToString("")
    }

    // ── 📊 Statistiche: gemelle di `renderStats()` / `renderMonthlyChart()` ──

    /** Completamenti totali: tutte le righe di `hb_completions`, come `completions.length` nel web. */
    val completamentiTotali: Int get() = spunte.size

    val attive: Int get() = abitudini.count { it.stato == "active" }

    /** Streak media: la somma degli streak divisa per le sole attive, arrotondata. */
    val streakMedia: Int
        get() = if (attive == 0) 0 else Math.round(abitudini.sumOf { streakDi(it) }.toDouble() / attive).toInt()

    /** Gli ultimi sei mesi, dal più vecchio: (anno-mese, righe in quel mese). */
    fun andamentoMensile(oggi: LocalDate = LocalDate.now()): List<Pair<java.time.YearMonth, Int>> =
        (5 downTo 0).map { i ->
            val ym = java.time.YearMonth.from(oggi).minusMonths(i.toLong())
            val prefisso = ym.toString()
            ym to spunte.count { it.quando.startsWith(prefisso) }
        }

    /** I primi dieci per streak. */
    val classifica: List<HbAbitudine> get() = abitudini.sortedByDescending { streakDi(it) }.take(10)

    /** Quante abitudini ATTIVE usano una categoria: decide l'ordine e se si può eliminare. */
    fun abitudiniDi(categoriaId: String): List<HbAbitudine> =
        abitudini.filter { it.categoriaId == categoriaId && it.stato == "active" }

    /** Lo stato di un periodo: `completed`, `failed`, `missed` o null. */
    fun statoDi(abitudineId: String, giorno: LocalDate, orario: String? = null): String? {
        val g = giorno.toString()
        return spunte.firstOrNull {
            it.abitudineId == abitudineId && it.giorno == g &&
                (orario == null || it.orario == orario)
        }?.stato
    }

    /**
     * L'ultima spunta di un'abitudine.
     *
     * ⚠️ Le righe `missed` non contano: non le ha messe nessuno, le scrive la
     * riconciliazione sui giorni dovuti e mai spuntati. Prendendole per spunte,
     * «il giorno dopo l'ultima spunta» diventerebbe il giorno dopo
     * l'interruzione — cioè il punto in cui l'abitudine si era già fermata, non
     * quello in cui la si stava ancora seguendo. Stessa regola di
     * `lastCheckDateStr()` in `habit-tracker.html`.
     */
    fun ultimaSpunta(abitudineId: String): LocalDate? {
        // Il massimo si cerca a mano: `LocalDate` è `Comparable<ChronoLocalDate>`
        // e non `Comparable<LocalDate>`, quindi `maxOrNull()` qui non tornerebbe
        // un `LocalDate`.
        var ultima: LocalDate? = null
        for (spunta in spunte) {
            if (spunta.abitudineId != abitudineId || spunta.stato == "missed") continue
            val giorno = runCatching { LocalDate.parse(spunta.giorno) }.getOrNull() ?: continue
            if (ultima == null || giorno.isAfter(ultima)) ultima = giorno
        }
        return ultima
    }

    /**
     * La data da cui proporre la ripartenza di un'abitudine interrotta: **il
     * giorno dopo l'ultima spunta**, che è dove si era fermata davvero.
     *
     * Due limiti, entrambi necessari: senza nessuna spunta si ripiega su oggi
     * (non c'è un «dopo» di niente), e in nessun caso si va oltre oggi — un
     * `started_at` nel futuro è un'abitudine che non cade mai, quindi ripresa
     * oggi e muta fino a domani. La stessa `defaultResumeDateStr()` del web.
     */
    fun ripartenzaSuggerita(abitudineId: String, oggi: LocalDate = LocalDate.now()): LocalDate {
        val dopo = ultimaSpunta(abitudineId)?.plusDays(1) ?: return oggi
        return if (dopo.isAfter(oggi)) oggi else dopo
    }

    /** Le abitudini che oggi chiedono qualcosa, come la timeline del web. */
    fun diOggi(oggi: LocalDate = LocalDate.now()): List<HbAbitudine> =
        abitudini.filter { it.stato == "active" && it.cadeIl(oggi) }

    // ── «N volte in M giorni»: i conti a finestre ────────────────────────
    //
    // ⚠️ Questi tre non sono una regola che vive qui: sono la lettura di
    // quello che è già in archivio, per disegnare i pallini senza chiedere al
    // server a ogni ridisegno. Chi **decide** resta il database — `hb_streak`,
    // `hb_giorni_fatti` e `hb_reconcile`, che di finestre sanno tutto
    // (`20260916120000_hb_count_window_rpc.sql`) — e sono i gemelli di
    // `cwWindowDoneCount()` / `cwWindowSatisfied()` / `cwOggiCount()` del web.

    /** Quante spunte completate dentro la finestra che comincia a `inizio`. */
    fun fatteNellaFinestra(a: HbAbitudine, inizio: LocalDate): Int {
        val fine = inizio.plusDays((a.m - 1).toLong())
        return spunte.count { sp ->
            if (sp.abitudineId != a.id || sp.stato != "completed") return@count false
            val g = runCatching { LocalDate.parse(sp.giorno) }.getOrNull() ?: return@count false
            !g.isBefore(inizio) && !g.isAfter(fine)
        }
    }

    /** La finestra è piena: almeno N spunte dentro. */
    fun finestraSoddisfatta(a: HbAbitudine, inizio: LocalDate): Boolean =
        fatteNellaFinestra(a, inizio) >= a.n

    /**
     * Quante ne ho già segnate **oggi**: il tetto `P` si conta sul giorno e non
     * sulla finestra, ed è quello che spegne il ＋ fino a domani.
     */
    fun fatteOggi(a: HbAbitudine, oggi: LocalDate = LocalDate.now()): Int = fatteIl(a, oggi)

    /** Quante spunte completate in un giorno qualsiasi (il tetto `P` è per giorno). */
    fun fatteIl(a: HbAbitudine, giorno: LocalDate): Int {
        val g = giorno.toString()
        return spunte.count { it.abitudineId == a.id && it.stato == "completed" && it.giorno == g }
    }

    /**
     * ✏️ Il giorno su cui va un ＋ dato alla finestra `k`: nella finestra in corso
     * è oggi; in una già chiusa l'ultimo suo giorno con posto sotto il tetto
     * `P`; null se non c'è posto o la finestra è futura. Gemella di
     * `cwGiornoPerPiu()` in `habit-tracker.html` (v9.11.0).
     */
    fun giornoPerPiu(a: HbAbitudine, k: Int, oggi: LocalDate = LocalDate.now()): LocalDate? {
        val inizio = a.inizioFinestra(k) ?: return null
        val fine = inizio.plusDays((a.m - 1).toLong())
        if (!oggi.isBefore(inizio) && !oggi.isAfter(fine)) return oggi.takeIf { fatteIl(a, it) < a.p }
        if (!fine.isBefore(oggi)) return null
        var g = fine
        while (!g.isBefore(inizio)) {
            if (fatteIl(a, g) < a.p) return g
            g = g.minusDays(1)
        }
        return null
    }

    /**
     * Il progressivo scritto nella **chiave** di una spunta di quel giorno.
     *
     * ⚠️ Si legge dalla chiave e non si conta: tutte le spunte dello stesso
     * giorno portano lo stesso `completed_at` (mezzogiorno), quindi contarle —
     * o ordinarle per istante — dà un ordine arbitrario. Tolta `#1` e lasciata
     * `#2`, un ＋ che contasse le righe riproverebbe `#2`, che c'è già:
     * `hb_completions_habit_period_unique` lo rifiuta. Una riga nata prima del
     * progressivo ha la chiave nuda del giorno e vale 1.
     */
    fun progressivoDi(sp: HbSpunta, giorno: String): Int {
        val k = sp.chiave.orEmpty()
        if (k == giorno) return 1
        if (!k.startsWith("$giorno#")) return 0
        return k.removePrefix("$giorno#").toIntOrNull() ?: 0
    }

    /** Il progressivo più alto già scritto per quel giorno: il prossimo è +1. */
    fun ultimoProgressivo(a: HbAbitudine, giorno: String): Int =
        spunte.filter { it.abitudineId == a.id && it.stato == "completed" }
            .maxOfOrNull { progressivoDi(it, giorno) } ?: 0
}

class AbituatiViewModel : ViewModel() {

    private val _state = MutableStateFlow(AbituatiState())
    val state: StateFlow<AbituatiState> = _state.asStateFlow()

    /**
     * ⚠️ Una scrittura per volta, per abitudine. Un tocco può arrivare doppio,
     * e il secondo ＋ partirebbe prima che il primo abbia ricaricato: due giri
     * che leggono lo stesso stato scrivono due volte la stessa chiave.
     */
    private val inVolo = mutableSetOf<String>()

    init { carica() }

    /**
     * Il giro di apertura, nello stesso ordine del web: **prima** la
     * riconciliazione — giorni mancati, jolly, stack completati e scaduti —
     * e poi si legge, perché quello che si legge sia già a posto.
     *
     * La riconciliazione è una RPC sola (`hb_reconcile`), la stessa che chiama
     * `habit-tracker.html`: qui non si decide niente, si mostra quello che ha
     * deciso lei.
     */
    fun carica(oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            _state.value = _state.value.copy(caricamento = true, errore = null)
            try {
                val (vinti, persi) = runCatching { AbituatiRepository.riconcilia(oggi) }
                    .onFailure { Log.w(TAG, "riconciliazione non riuscita", it) }
                    .getOrDefault(emptyList<HbEsito>() to emptyList())

                val abitudini = AbituatiRepository.abitudini()
                val spunte = AbituatiRepository.spunte()
                val archivio = AbituatiRepository.archivio()
                val categorie = AbituatiRepository.categorie()
                val regole = AbituatiRepository.regole()
                val preset = if (_state.value.preset.isEmpty()) AbituatiRepository.preset() else _state.value.preset
                val streak = streakDi(abitudini, oggi)

                _state.value = _state.value.copy(
                    abitudini = abitudini,
                    spunte = spunte,
                    archivio = archivio,
                    categorie = categorie,
                    regole = regole,
                    preset = preset,
                    streak = streak,
                    daFesteggiare = _state.value.daFesteggiare + vinti,
                    gameOver = _state.value.gameOver + persi,
                    caricamento = false,
                )
                log("Caricate ${abitudini.size} abitudini, ${spunte.size} spunte" +
                    (if (vinti.isNotEmpty() || persi.isNotEmpty()) " · ${vinti.size} vinti, ${persi.size} game over" else ""))
            } catch (e: Exception) {
                Log.w(TAG, "caricamento fallito", e)
                log("❌ Caricamento: ${e.messaggioBreve()}")
                _state.value = _state.value.copy(
                    caricamento = false,
                    errore = e.messaggioBreve("Caricamento non riuscito"),
                )
            }
        }
    }

    private suspend fun streakDi(abitudini: List<HbAbitudine>, oggi: LocalDate): Map<String, Int> =
        coroutineScope {
            abitudini.map { a ->
                async { a.id to AbituatiRepository.streak(a.id, oggi) }
            }.awaitAll().toMap()
        }

    /**
     * Segna un periodo. La scrittura, i jolly e il conto dello streak li fa la
     * RPC; qui si guarda solo se ha alzato una delle due bandiere — obiettivo
     * raggiunto o jolly finiti — e in quel caso si richiama il giro di
     * riconciliazione, che è l'unico posto dove uno stack si chiude.
     */
    fun segna(
        abitudine: HbAbitudine,
        giorno: LocalDate,
        stato: String,
        orario: String? = null,
        oggi: LocalDate = LocalDate.now(),
    ) {
        viewModelScope.launch {
            try {
                val esito = AbituatiRepository.segna(abitudine.id, giorno, stato, orario, oggi)
                val ok = testo(esito, "ok")?.toBooleanStrictOrNull() ?: false
                if (!ok) {
                    _state.value = _state.value.copy(
                        errore = testo(esito, "error") ?: "Spunta non riuscita",
                    )
                    return@launch
                }
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "spunta non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Spunta non riuscita"))
            }
        }
    }

    /**
     * Il **＋** di un'abitudine a finestre: una spunta in più oggi.
     *
     * ⚠️ **Non passa da `hb_set_completion`**, ed è la stessa ragione per cui
     * nel web `cwAggiungi` non passa da `setDayState`: quella cerca la riga per
     * `period_key = <giorno>` e con più spunte nello stesso giorno
     * aggiornerebbe la prima invece di aggiungerne una. La chiave porta quindi
     * il progressivo del giorno (`2026-09-16#2`), così due spunte sono due
     * righe.
     */
    fun aggiungi(abitudine: HbAbitudine, oggi: LocalDate = LocalDate.now(), finestra: Int? = null) {
        val stato = _state.value
        val k = finestra ?: abitudine.finestraDi(oggi)
        if (k < 0) {
            _state.value = stato.copy(messaggio = "Questa abitudine non è ancora cominciata")
            return
        }
        val inizio = abitudine.inizioFinestra(k) ?: return
        // Lo stesso tetto dei pallini disegnati: max(N, M).
        if (stato.fatteNellaFinestra(abitudine, inizio) >= abitudine.caselle) {
            _state.value = stato.copy(messaggio = "La finestra è già piena")
            return
        }
        // ✏️ Anche una finestra già chiusa: la spunta va sull'ultimo suo giorno
        // che ha ancora posto sotto il tetto giornaliero.
        val giorno = stato.giornoPerPiu(abitudine, k, oggi)
        if (giorno == null) {
            _state.value = stato.copy(
                messaggio = if (k == abitudine.finestraDi(oggi))
                    "Oggi hai già segnato ${abitudine.p}" + (if (abitudine.p == 1) " volta" else " volte")
                else "Tutti i giorni di questa finestra sono già al massimo",
            )
            return
        }
        if (!inVolo.add(abitudine.id)) return
        val prossimo = stato.ultimoProgressivo(abitudine, giorno.toString()) + 1
        viewModelScope.launch {
            try {
                AbituatiRepository.aggiungiSpunta(abitudine.id, giorno, prossimo)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "spunta non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Spunta non riuscita"))
            } finally {
                inVolo.remove(abitudine.id)
            }
        }
    }

    /**
     * Il **−**: toglie l'ULTIMA spunta della finestra `finestra` (di partenza
     * quella in corso). ✏️ Anche di una già chiusa: i suoi pallini rossi li
     * riallinea `hb_reconcile` (`20261201100000_hb_cw_finestre_passate.sql`).
     */
    fun togli(abitudine: HbAbitudine, oggi: LocalDate = LocalDate.now(), finestra: Int? = null) {
        val stato = _state.value
        val k = finestra ?: abitudine.finestraDi(oggi)
        if (k < 0) return
        val inizio = abitudine.inizioFinestra(k) ?: return
        val fine = inizio.plusDays((abitudine.m - 1).toLong())
        // ⚠️ «L'ultima» è quella col (giorno, progressivo) più alto, non col
        // `quando` più grande: dentro un giorno quell'istante è lo stesso per
        // tutte, quindi ordinarle per lui è un sorteggio — e togliere `#1`
        // lasciando `#2` rompe il ＋ successivo.
        val ultima = stato.spunte
            .filter { sp ->
                if (sp.abitudineId != abitudine.id || sp.stato != "completed") return@filter false
                val g = runCatching { LocalDate.parse(sp.giorno) }.getOrNull() ?: return@filter false
                !g.isBefore(inizio) && !g.isAfter(fine)
            }
            .maxWithOrNull(
                compareBy<HbSpunta>({ it.giorno }, { stato.progressivoDi(it, it.giorno) }),
            ) ?: return
        if (!inVolo.add(abitudine.id)) return
        viewModelScope.launch {
            try {
                AbituatiRepository.togliSpunta(ultima.id)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "rimozione non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Rimozione non riuscita"))
            } finally {
                inVolo.remove(abitudine.id)
            }
        }
    }

    /** «Ricomincia» e «Interrompi» del game over. */
    fun chiudiStack(esito: HbEsito, nuovoInizio: LocalDate?, oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            try {
                // Uno stack scaduto per calendario `hb_reconcile` l'ha già
                // archiviato ed eliminato: qui resta solo l'eventuale nuovo
                // ciclo, e chiamare la chiusura darebbe «abitudine non trovata».
                if (!esito.giaArchiviato) {
                    AbituatiRepository.chiudiStack(esito.abitudineId, nuovoInizio, oggi)
                }
                scartaGameOver(esito)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "chiusura stack non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Chiusura non riuscita"))
            }
        }
    }

    // ── 💉 Resurrezione ──────────────────────────────────────────────────
    // Le anteprime tornano la risposta della RPC (o null se non arriva): il
    // dialogo ne legge minimo e costo. Le scritture passano dalle RPC e poi
    // si rilegge tutto, come dopo ogni altra cerimonia.

    suspend fun anteprimaGameOver(esito: HbEsito, jolly: Int): kotlinx.serialization.json.JsonObject? =
        runCatching { AbituatiRepository.resurrezioneCosto(esito.abitudineId, jolly) }
            .onFailure { Log.w(TAG, "anteprima resurrezione non riuscita", it) }
            .getOrNull()

    fun resuscitaGameOver(esito: HbEsito, jolly: Int, oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            try {
                val r = AbituatiRepository.resuscita(esito.abitudineId, jolly)
                if (testo(r, "ok") != "true") error(testo(r, "error") ?: "resurrezione non riuscita")
                scartaGameOver(esito)
                log("💉 Resuscitata «${esito.nome}»: +$jolly jolly, −${numero(r, "punti") ?: 0} punti")
                _state.value = _state.value.copy(messaggio = "💉 Resuscitata! +$jolly jolly, −${numero(r, "punti") ?: 0} punti")
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "resurrezione non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Resurrezione non riuscita"))
            }
        }
    }

    suspend fun anteprimaArchivio(
        riga: HbArchiviato, jolly: Int, scheda: kotlinx.serialization.json.JsonObject?,
    ): kotlinx.serialization.json.JsonObject? =
        runCatching { AbituatiRepository.resuscitaArchivio(riga.id, jolly, scheda, conferma = false) }
            .onFailure { Log.w(TAG, "anteprima resurrezione archivio non riuscita", it) }
            .getOrNull()

    fun resuscitaArchivio(
        riga: HbArchiviato, jolly: Int, scheda: kotlinx.serialization.json.JsonObject?,
        oggi: LocalDate = LocalDate.now(),
    ) {
        viewModelScope.launch {
            try {
                val r = AbituatiRepository.resuscitaArchivio(riga.id, jolly, scheda, conferma = true, oggi = oggi)
                if (testo(r, "ok") != "true") error(testo(r, "error") ?: "resurrezione non riuscita")
                log("💉 Resuscitata «${riga.nome}» dall'archivio: ${numero(r, "jolly") ?: 0} jolly, −${numero(r, "punti") ?: 0} punti")
                _state.value = _state.value.copy(
                    messaggio = "💉 Resuscitata! ${numero(r, "jolly") ?: 0} jolly, −${numero(r, "punti") ?: 0} punti",
                )
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "resurrezione dall'archivio non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Resurrezione non riuscita"))
            }
        }
    }

    /** «Ricomincia» dopo uno stack vinto: l'abitudine c'è ancora, si clona. */
    fun riparti(esito: HbEsito, inizio: LocalDate, oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            try {
                AbituatiRepository.nuovoCiclo(esito.abitudineId, inizio)
                scartaFesta(esito)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "nuovo ciclo non riuscito", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Nuovo ciclo non riuscito"))
            }
        }
    }

    fun scartaFesta(esito: HbEsito) {
        _state.value = _state.value.copy(
            daFesteggiare = _state.value.daFesteggiare.filterNot { it.abitudineId == esito.abitudineId },
        )
    }

    fun scartaGameOver(esito: HbEsito) {
        _state.value = _state.value.copy(
            gameOver = _state.value.gameOver.filterNot { it.abitudineId == esito.abitudineId },
        )
    }

    /**
     * INTERROMPI e RIPRENDI, le due direzioni di `status` fra `active` e
     * `stopped`. Non passano da una RPC — come nel web sono un `update`
     * diretto: le RPC governano dove va la prossima occorrenza, non se
     * l'abitudine è in corso.
     */
    fun interrompi(abitudine: HbAbitudine, oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            try {
                AbituatiRepository.interrompi(abitudine.id)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "interruzione non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Interruzione non riuscita"))
            }
        }
    }

    fun riprendi(abitudine: HbAbitudine, inizio: LocalDate, oggi: LocalDate = LocalDate.now()) {
        viewModelScope.launch {
            try {
                AbituatiRepository.riprendi(abitudine.id, inizio)
                carica(oggi)
            } catch (e: Exception) {
                Log.w(TAG, "ripresa non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Ripresa non riuscita"))
            }
        }
    }

    /**
     * Quanto costerebbe riprendere da una certa data. Il conto lo fa il
     * database, qui si passa solo la domanda: `null` vuol dire che non si è
     * potuto chiedere, e non «zero giorni».
     */
    suspend fun giorniDaRecuperare(
        abitudine: HbAbitudine,
        da: LocalDate,
        oggi: LocalDate = LocalDate.now(),
    ): Int? = AbituatiRepository.giorniDaRecuperare(abitudine.id, da, oggi)

    fun salva(id: String?, bozza: BozzaAbitudine, onFatto: () -> Unit) {
        viewModelScope.launch {
            try {
                val salvata = AbituatiRepository.salva(id, bozza)
                // I promemoria dopo l'abitudine: per una nuova l'id nasce lì.
                // Se la regola non passa, l'abitudine resta salvata e lo si dice.
                runCatching { AbituatiRepository.sincronizzaPromemoria(salvata, bozza) }
                    .onFailure {
                        Log.w(TAG, "promemoria non salvato", it)
                        _state.value = _state.value.copy(errore = "Errore salvataggio promemoria: ${it.messaggioBreve()}")
                    }
                log("Salvata «${bozza.nome.trim()}»")
                onFatto()
                carica()
            } catch (e: Exception) {
                Log.w(TAG, "salvataggio non riuscito", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Salvataggio non riuscito"))
            }
        }
    }

    fun elimina(id: String, onFatto: () -> Unit) {
        viewModelScope.launch {
            try {
                AbituatiRepository.elimina(id)
                onFatto()
                carica()
            } catch (e: Exception) {
                Log.w(TAG, "eliminazione non riuscita", e)
                _state.value = _state.value.copy(errore = e.messaggioBreve("Eliminazione non riuscita"))
            }
        }
    }




    // ── ⚙️ Registro ──────────────────────────────────────────────────────

    private fun log(riga: String) {
        val ora = java.time.LocalTime.now().withNano(0)
        _state.value = _state.value.copy(registro = (_state.value.registro + "[$ora] $riga").takeLast(100))
    }

    fun svuotaRegistro() {
        _state.value = _state.value.copy(registro = emptyList())
        log("Console cleared")
    }

    fun scartaMessaggi() {
        _state.value = _state.value.copy(errore = null, messaggio = null)
    }

    private companion object {
        const val TAG = "AppSphereAbituati"
    }
}
