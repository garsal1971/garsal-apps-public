package com.garsal.solstizio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garsal.solstizio.Archivio
import com.garsal.solstizio.Astro
import com.garsal.solstizio.CarteBologna
import com.garsal.solstizio.DialogoAggiornamento
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.Rilascio
import com.garsal.solstizio.Stile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val IT = Locale.ITALIAN
private val DATA_EVENTO = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'alle' HH:mm", IT)

private val Notte = Color(0xFF0B1D3A)
private val NotteChiara = Color(0xFF16305C)
private val Testo2 = Color(0xFFB8C4D6)

@Composable
fun Home(oggi: LocalDate) {
    val ctx = LocalContext.current
    val periodo = remember(oggi) { Astro.periodo(oggi) }
    var scoperte by remember { mutableStateOf(Archivio.scoperte(ctx)) }
    // ⚠️ Si leggono (e la prima volta si fissano) PRIMA di qualunque scoperta:
    // da che giorno le carte sono tarocchi, e da che giorno sono opere d'arte.
    val opereDal = remember { Archivio.opereDal(ctx) }
    var aperta by remember { mutableStateOf<LocalDate?>(null) }
    var menu by remember { mutableStateOf(false) }
    var versione by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var album by remember { mutableStateOf(false) }
    // Le carte di Bologna: subito la copia sul telefono, poi l'elenco del server.
    var bologna by remember { mutableStateOf(CarteBologna.inCopia(ctx)) }
    var erroreCarte by remember { mutableStateOf<String?>(null) }
    var giro by remember { mutableIntStateOf(0) }
    LaunchedEffect(oggi, giro) {
        CarteBologna.aggiorna(ctx).onSuccess { bologna = it; erroreCarte = null }
            .onFailure { erroreCarte = motivoRete(it) }
    }
    // L'app si apre sempre sul dorso, anche se la carta è già stata vista: uscendo si ricopre.
    var girata by remember(oggi) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { girata = false }
    val diBologna = Archivio.stile(ctx, oggi) == Stile.BOLOGNA
    // Una versione più nuova di quella installata, se il controllo all'avvio la trova.
    var nuova by remember { mutableStateOf<Rilascio.Scheda?>(null) }
    LaunchedEffect(Unit) {
        val s = Rilascio.scheda().getOrNull() ?: return@LaunchedEffect
        if (s.versionCode > Rilascio.installata(ctx).second) nuova = s
    }

    val giorni = periodo.giorni
    val mancano = ChronoUnit.DAYS.between(oggi, periodo.ultimo)
    val passati = giorni.count { !it.isAfter(oggi) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF020617), Notte, NotteChiara)))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // ── barra in alto ───────────────────────────────────────────────
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (album) "Le mie carte" else "☀️ Solstizio", Modifier.weight(1f), color = Oro3,
                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (album) "✕" else "🎴", Modifier.clip(CircleShape).clickable { album = !album }.padding(10.dp),
                color = Color.White, style = MaterialTheme.typography.titleLarge,
            )
            Box {
                Text(
                    "⚙️", Modifier.clip(CircleShape).clickable { menu = true }.padding(10.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("ℹ️ Come funziona") }, { menu = false; info = true })
                    DropdownMenuItem({ Text("📱 Versione app") }, { menu = false; versione = true })
                }
            }
        }

        if (album) Album(oggi, scoperte, bologna, onApri = { aperta = it }, onChiudi = { album = false })
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            // ── l'avviso di aggiornamento ───────────────────────────────
            nuova?.let { n ->
                item {
                    Text(
                        "⬇ C'è la v${n.version} — tocca per aggiornare",
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Oro2)
                            .clickable { versione = true }
                            .padding(14.dp),
                        color = Color(0xFF2B1F04), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
            // ── la carta di Bologna, grande ─────────────────────────────
            if (diBologna) item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val carta = bologna[oggi]
                    CartaGrande(oggi, periodo, carta, oggi in scoperte, giro, girata, { girata = it },
                        Modifier.widthIn(max = 420.dp).fillMaxWidth(), invito = "👆 Tocca per vederla",
                        titolo = { SottoLaCarta(periodo, mancano, coperta = !girata) }) {
                        Archivio.scopri(ctx, oggi)
                        scoperte = Archivio.scoperte(ctx)
                    }
                    if (carta != null && girata) BottoneInfo(Modifier.padding(top = 8.dp)) { InfoBologna(oggi, periodo, carta) }
                    erroreCarte?.let { Text("Elenco delle carte non aggiornato: $it", color = Color(0xFFFFCC80), textAlign = TextAlign.Center) }
                    if (carta == null || erroreCarte != null) TextButton({ giro++ }) { Text("↻ Riprova", color = Oro3) }
                    Avanzamento(periodo, passati.toFloat() / giorni.size)
                }
            }
            // ── una carta di prima del 2027: il suo dorso, e al tocco si apre ──
            else item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(2f / 3f).clip(FormaCarta).clickable { aperta = oggi }) {
                        RetroDorato(Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(10.dp))
                    SottoLaCarta(periodo, mancano, coperta = true)
                    Text("👆 Tocca per vederla", color = Oro3, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    Avanzamento(periodo, passati.toFloat() / giorni.size)
                }
            }
        }
    }

    aperta?.let { g ->
        val scopri = {
            Archivio.scopri(ctx, g)
            // ⚠️ L'opera si SALVA appena la carta è scoperta: da qui in poi è sua.
            if (Archivio.stile(ctx, g) == Stile.OPERA) Archivio.opera(ctx, g, Astro.periodo(g))
            scoperte = Archivio.scoperte(ctx)
        }
        val carta = bologna[g]
        if (Archivio.stile(ctx, g) == Stile.BOLOGNA && carta != null) {
            DialogoBologna(g, carta, g in scoperte, onScopri = scopri, onChiudi = { aperta = null })
        } else DialogoCarta(g, oggi, Astro.periodo(g), scoperta = g in scoperte, onScopri = scopri, onChiudi = { aperta = null })
    }
    if (versione) DialogoAggiornamento { versione = false }
    if (info) AlertDialog(
        onDismissRequest = { info = false },
        title = { Text("☀️ Come funziona") },
        text = {
            Text(
                "Quanti giorni mancano alla prossima stagione, e una carta al giorno. Ogni notte ne nasce una " +
                    "nuova: un luogo di Bologna in stile Art Nouveau, col tempo che fa, la luna e la festa del giorno. " +
                    "Toccala per scoprirla.\n\n" +
                    "Con 🎴 si apre l'album di tutte le stagioni: le carte dei giorni in cui non hai aperto l'app " +
                    "ti aspettano lì, da girare.\n\nImmagini generate dall'IA (FLUX.2). Meteo: Open-Meteo.",
            )
        },
        confirmButton = { TextButton({ info = false }) { Text("Ho capito") } },
    )
}

/** Le righe sotto la carta: «La carta di oggi» finché è coperta, e i giorni che mancano. */
@Composable
private fun SottoLaCarta(periodo: Periodo, mancano: Long, coperta: Boolean) {
    val t = periodo.prossimo.tipo
    if (coperta) Text("La carta di oggi", color = Color.White, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Federo))
    Text(
        when (mancano) { 0L -> "${t.emoji} ${t.nome}: è oggi!"; 1L -> "1 giorno ${t.verso} ${t.emoji}"; else -> "$mancano giorni ${t.verso} ${t.emoji}" },
        color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge.copy(fontFamily = Federo),
    )
}

/** Quanto è passato della stagione, e quando comincia la prossima. */
@Composable
private fun Avanzamento(periodo: Periodo, parte: Float) {
    LinearProgressIndicator(
        progress = { parte }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
        color = Oro2, trackColor = Color(0x33FFFFFF),
    )
    Text(periodo.prossimo.istante.format(DATA_EVENTO).replaceFirstChar { it.uppercase() }, Modifier.padding(top = 6.dp),
        color = Testo2, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
}
