package com.garsal.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

object Colori {
    val blu = Color(0xFF0081C8)
    val scuro = Color(0xFF1F2937)
    val spento = Color(0xFF6B7280)
    /** Non del tutto pieno: lo sfondo del telefono si intuisce dietro. */
    val pannello = Color(0xF2FFFFFF)
}

/** Le tre pagine, da sinistra a destra. */
object Pagina {
    const val TUTTE = 0
    const val SFERE = 1
    const val PREFERITE = 2
}

class Azioni(
    val apri: (AppInstallata) -> Boolean,
    val apriSfera: (Sfera) -> Boolean,
    val apriAppSphere: () -> Boolean,
    val apriScheda: (AppInstallata) -> Unit,
    val cambiaPreferite: ((Preferite) -> Preferite) -> Unit,
    val salvaPosizioni: (Map<String, Pair<Float, Float>>) -> Unit,
    val scegliPerBarra: (Int, AppInstallata?) -> Unit,
    val mettiNelCassetto: (Sfera, Boolean) -> Unit,
    val apriPremi: () -> Boolean,
)

@Composable
fun HomeScreen(stato: HomeState, tornaAlCentro: Int, azioni: Azioni) {
    val pagine = rememberPagerState(initialPage = Pagina.SFERE) { 3 }
    val scope = rememberCoroutineScope()
    val fuoco = LocalFocusManager.current
    val context = LocalContext.current
    var ricerca by remember { mutableStateOf("") }
    var altezzaSotto by remember { mutableIntStateOf(0) }
    /** Il posto della barra che si sta riempiendo. */
    var postoDaRiempire by remember { mutableStateOf<Int?>(null) }
    /** L'app per cui si sta scegliendo la cartella. */
    var daMettere by remember { mutableStateOf<AppInstallata?>(null) }

    fun avvisa(testo: String) = Toast.makeText(context, testo, Toast.LENGTH_SHORT).show()

    val apriApp: (AppInstallata) -> Unit = {
        if (!azioni.apri(it)) avvisa("${it.nome} non si apre")
    }

    LaunchedEffect(tornaAlCentro) {
        postoDaRiempire = null
        daMettere = null
        if (tornaAlCentro > 0) pagine.animateScrollToPage(Pagina.SFERE)
    }
    // Lasciata la pagina di ricerca si chiude la tastiera e si azzera il
    // filtro: ritrovarlo il giorno dopo sembrerebbe un elenco mutilato.
    LaunchedEffect(pagine.settledPage) {
        if (pagine.settledPage != Pagina.TUTTE) {
            fuoco.clearFocus()
            ricerca = ""
        }
    }
    // «Indietro» non chiude mai una Home: riporta al centro, e lì non fa niente.
    BackHandler {
        if (ricerca.isNotEmpty()) ricerca = ""
        else scope.launch { pagine.animateScrollToPage(Pagina.SFERE) }
    }

    Box(Modifier.fillMaxSize()) {
        // Ora e batteria sono bianche: su uno sfondo chiaro sparirebbero.
        Box(
            Modifier.fillMaxWidth().height(96.dp)
                .background(Brush.verticalGradient(listOf(Color(0x73000000), Color.Transparent)))
        )
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagine,
                // Quel che sta sotto le pagine è già coperto dalla tastiera: senza
                // dirlo, l'elenco si alzerebbe due volte per la stessa altezza.
                modifier = Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(
                    PaddingValues(bottom = with(LocalDensity.current) { altezzaSotto.toDp() })
                ),
                // Tutt'e tre pronte: scorrendo non si vede comporre l'elenco.
                beyondViewportPageCount = 2,
            ) { pagina ->
                when (pagina) {
                    Pagina.TUTTE -> PaginaTutte(
                        stato = stato,
                        ricerca = ricerca,
                        onRicerca = { ricerca = it },
                        onApri = apriApp,
                        onMetti = { fuoco.clearFocus(); daMettere = it },
                        azioni = azioni,
                    )
                    Pagina.SFERE -> PaginaSfere(
                        stato = stato,
                        onApri = { if (!azioni.apriSfera(it)) avvisa("AppSphere nativa non si apre") },
                        onApriAppSphere = {
                            if (!azioni.apriAppSphere()) avvisa("AppSphere nativa non è installata")
                        },
                        onSalvaPosizioni = azioni.salvaPosizioni,
                        onCassetto = azioni.mettiNelCassetto,
                        onTotale = { if (!azioni.apriPremi()) avvisa("AppSphere nativa non si apre") },
                    )
                    else -> PaginaPreferite(
                        stato, tornaAlCentro, onApri = apriApp, onMetti = { daMettere = it }, azioni = azioni,
                    )
                }
            }
            Column(
                Modifier.onSizeChanged { altezzaSotto = it.height }
                    .fillMaxWidth().navigationBarsPadding(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    repeat(3) { i ->
                        Box(
                            Modifier.size(8.dp).clip(CircleShape).background(
                                if (i == pagine.currentPage) Color.White else Color(0x80FFFFFF)
                            )
                        )
                    }
                }
                // Fuori dal pager: cambiando pagina resta ferma.
                BarraApp(
                    stato,
                    onApri = apriApp,
                    onScegli = { fuoco.clearFocus(); postoDaRiempire = it },
                    onTogli = { azioni.scegliPerBarra(it, null) },
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                )
            }
        }
        daMettere?.let { app -> SceltaCartella(app, stato.preferite, azioni) { daMettere = null } }
        postoDaRiempire?.let { posto ->
            SceltaApp(
                app = stato.app,
                onScelta = { azioni.scegliPerBarra(posto, it); postoDaRiempire = null },
                onChiudi = { postoDaRiempire = null },
            )
        }
    }
}
