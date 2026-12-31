package com.garsal.home

import android.app.Application
import android.content.pm.LauncherApps
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

const val POSTI_BARRA = 3

data class HomeState(
    val sfere: List<Sfera> = emptyList(),
    val posizioni: Map<String, Pair<Float, Float>> = emptyMap(),
    /** Già in ordine d'uso. */
    val app: List<AppInstallata> = emptyList(),
    val preferite: Preferite = Preferite(),
    val caricamento: Boolean = true,
    val accessoUtilizzo: Boolean = false,
    val chiaviBarra: List<String> = List(POSTI_BARRA) { "" },
    /** I `file` delle sfere nel cassetto, nell'ordine in cui ci sono finite. */
    val cassetto: List<String> = emptyList(),
    /** Punti guadagnati meno spesi, come nel riquadro di AppSphere. `null` = non si sa. */
    val totale: Int? = null,
) {
    /**
     * Le preferite nell'ordine scelto, cartelle comprese (quelle con almeno
     * un'app da mostrare). Una disinstallata non si vede ma resta
     * in elenco: reinstallandola torna al suo posto, e un aggiornamento in
     * corso — quando per un attimo l'app non c'è — non la perde.
     */
    val vociPreferite: List<VocePreferita>
        get() = app.associateBy { it.chiave }.let { m ->
            preferite.ordine.mapNotNull { k ->
                val c = preferite.cartella(k)
                if (c == null) m[k]?.let { VocePreferita.Singola(it) }
                else c.app.mapNotNull { m[it] }.takeIf { it.isNotEmpty() }
                    ?.let { VocePreferita.Gruppo(c, it) }
            }
        }

    val sfereInHome: List<Sfera> get() = sfere.filter { it.file !in cassetto }
    val sfereNelCassetto: List<Sfera>
        get() = sfere.associateBy { it.file }.let { m -> cassetto.mapNotNull { m[it] } }

    /** Un posto per elemento; `null` = libero, o app al momento non installata. */
    val barra: List<AppInstallata?>
        get() = app.associateBy { it.chiave }.let { m -> chiaviBarra.map { m[it] } }
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val memoria = Memoria(app)
    private val telefono = AppDelTelefono(app)
    private val archivio = ArchivioApp(app)
    private val appSphere = SfereDiAppSphere(app)

    private var installate: List<AppInstallata> = emptyList()
    private var usi = memoria.usi
    private var aperture = memoria.aperture
    private var letturaApp: Job? = null
    private var osservata = false

    private val _stato = MutableStateFlow(
        HomeState(
            totale = memoria.totale,
            sfere = memoria.sfere,
            posizioni = memoria.posizioni,
            preferite = memoria.preferite,
            chiaviBarra = memoria.barra,
            cassetto = memoria.cassetto,
        )
    )
    val stato = _stato.asStateFlow()

    private val cambiApp = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) = rileggiApp()
        override fun onPackageAdded(p: String?, u: UserHandle?) = rileggiApp()
        override fun onPackageChanged(p: String?, u: UserHandle?) = rileggiApp()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = rileggiApp()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = rileggiApp()
    }

    /** AppSphere rifà i conti anche dopo che si è tornati qui: allora si rilegge. */
    private val cambiaAppSphere = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = rileggiAppSphere()
    }

    init {
        telefono.launcherApps.registerCallback(cambiApp)
        letturaApp = viewModelScope.launch {
            installate = archivio.leggi()
            if (installate.isNotEmpty()) {
                mostra()
                // L'elenco vero può aspettare che la Home sia a schermo.
                delay(2_000)
            }
            aggiornaDalTelefono()
        }
    }

    override fun onCleared() {
        telefono.launcherApps.unregisterCallback(cambiApp)
        getApplication<Application>().contentResolver.unregisterContentObserver(cambiaAppSphere)
    }

    private fun rileggiApp() {
        letturaApp?.cancel()
        letturaApp = viewModelScope.launch { aggiornaDalTelefono() }
    }

    private suspend fun aggiornaDalTelefono() {
        val lato = (52 * getApplication<Application>().resources.displayMetrics.density).roundToInt()
        val prima = installate
        val nuove = withContext(Dispatchers.IO) { conIconeDi(prima, telefono.elenco(lato)) }
        if (nuove.isEmpty() || nuove == prima) return
        installate = nuove
        if (prima.isEmpty()) riordina() else mostra()
        withContext(Dispatchers.IO) { archivio.scrivi(nuove) }
    }

    private fun mostra() {
        val ordinate = ordinaPerUso(installate, usi, aperture, System.currentTimeMillis())
        _stato.update { it.copy(app = ordinate, caricamento = installate.isEmpty()) }
    }

    /**
     * L'ordine si rifà al ritorno sulla Home e non a ogni tocco: le icone non
     * devono scambiarsi di posto sotto il dito.
     */
    private suspend fun riordina() {
        val (accesso, conteggio) = withContext(Dispatchers.IO) {
            telefono.accessoUtilizzo() to telefono.aperture()
        }
        if (conteggio != aperture) {
            aperture = conteggio
            memoria.aperture = conteggio
        }
        _stato.update { it.copy(accessoUtilizzo = accesso) }
        if (installate.isNotEmpty()) mostra()
    }

    private fun rileggiAppSphere() {
        viewModelScope.launch {
            val (sfere, totale) = withContext(Dispatchers.IO) {
                appSphere.leggi()?.also { memoria.sfere = it } to
                    appSphere.leggiTotale()?.also { memoria.totale = it }
            }
            _stato.update { it.copy(sfere = sfere ?: it.sfere, totale = totale ?: it.totale) }
        }
    }

    fun alRitorno() {
        if (!osservata) osservata = appSphere.osserva(cambiaAppSphere)
        rileggiAppSphere()
        viewModelScope.launch { riordina() }
    }

    fun apri(app: AppInstallata): Boolean {
        if (!telefono.apri(app)) return false
        usi = usi + (app.chiave to (usi[app.chiave] ?: Uso.MAI).conApertura(System.currentTimeMillis()))
        memoria.usi = usi
        return true
    }

    fun apriSfera(sfera: Sfera): Boolean = appSphere.apri(sfera.route)
    fun apriPremi(): Boolean = appSphere.apri(SfereDiAppSphere.PREMI)
    fun apriAppSphere(): Boolean = appSphere.apri(null)
    fun apriScheda(app: AppInstallata) = telefono.apriScheda(app)

    fun cambiaPreferite(come: (Preferite) -> Preferite) {
        val nuove = come(_stato.value.preferite)
        memoria.preferite = nuove
        _stato.update { it.copy(preferite = nuove) }
    }

    fun scegliPerBarra(posto: Int, app: AppInstallata?) {
        val nuove = conSceltaInBarra(_stato.value.chiaviBarra, posto, app?.chiave.orEmpty())
        memoria.barra = nuove
        _stato.update { it.copy(chiaviBarra = nuove) }
    }

    fun mettiNelCassetto(sfera: Sfera, dentro: Boolean) {
        val nuovo = _stato.value.cassetto - sfera.file + if (dentro) listOf(sfera.file) else emptyList()
        memoria.cassetto = nuovo
        _stato.update { it.copy(cassetto = nuovo) }
    }

    fun salvaPosizioni(p: Map<String, Pair<Float, Float>>) {
        memoria.posizioni = p
        _stato.update { it.copy(posizioni = p) }
    }
}

/** Un'app sta in un posto solo: scelta di nuovo altrove, si sposta. */
internal fun conSceltaInBarra(barra: List<String>, posto: Int, chiave: String): List<String> =
    barra.mapIndexed { i, c -> if (i == posto) chiave else if (c == chiave) "" else c }
