package com.garsal.solstizio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.garsal.solstizio.Archivio
import com.garsal.solstizio.Astro
import com.garsal.solstizio.CartaBologna
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.Stile
import com.garsal.solstizio.Tema
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GIORNO_CORTO = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)

/**
 * Tutte le carte di tutte le stagioni, dalla più recente. Una carta di Bologna non raccolta entro
 * la mezzanotte è persa: resta il suo posto, spento, e non si apre. Le vecchie solo se scoperte.
 */
@Composable
internal fun Album(
    oggi: LocalDate,
    scoperte: Set<LocalDate>,
    bologna: Map<LocalDate, CartaBologna>,
    onApri: (LocalDate) -> Unit,
    onChiudi: () -> Unit,
) {
    BackHandler(onBack = onChiudi)
    val ctx = LocalContext.current
    val gruppi = remember(oggi, scoperte, bologna) {
        val giorni = scoperte.filter { Archivio.stile(ctx, it) != Stile.BOLOGNA } +
            bologna.keys.filter { !it.isAfter(oggi) && Archivio.stile(ctx, it) == Stile.BOLOGNA }
        giorni.distinct().sortedDescending().map { it to Astro.periodo(it) }
            // Il giorno dell'evento apre la stagione nuova.
            .groupBy { (g, p) ->
                val inizio = if (g == p.ultimo) p.prossimo else p.precedente
                "${inizio.tipo.emoji} ${inizio.tipo.stagione.replaceFirstChar { it.uppercase() }} ${inizio.giorno.year}"
            }
    }
    if (gruppi.isEmpty()) {
        Text("L'album è ancora vuoto: la prima carta si scopre dalla schermata principale.",
            Modifier.padding(24.dp), color = Color.White, style = MaterialTheme.typography.bodyLarge)
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(100.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        gruppi.forEach { (titolo, carte) ->
            item(key = titolo, span = { GridItemSpan(maxLineSpan) }) {
                val perse = carte.count { (g, _) -> Archivio.stile(ctx, g) == Stile.BOLOGNA && bologna.getValue(g).persa(oggi, scoperte) }
                Text("$titolo · ${carte.size - perse}" + if (perse == 1) " · 1 persa" else if (perse > 1) " · $perse perse" else "", Modifier.padding(top = 8.dp), color = Oro3,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = Federo))
            }
            items(carte, key = { it.first.toString() }) { (g, p) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (Archivio.stile(ctx, g) == Stile.BOLOGNA) {
                        val c = bologna.getValue(g)
                        if (c.persa(oggi, scoperte)) CartaPersa(g, p) else Miniatura(g, p, c, g in scoperte) { onApri(g) }
                    }
                    else MiniaturaVecchia(g, p) { onApri(g) }
                    Text(g.format(GIORNO_CORTO), color = Color(0xFFB8C4D6), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Il posto di una carta persa: il dorso grigio e spento, che non si tocca. */
@Composable
private fun CartaPersa(g: LocalDate, p: Periodo) {
    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(FormaCarta).background(Color(0xFF0A1226)), contentAlignment = Alignment.Center) {
        DorsoBologna(g, p, Modifier.fillMaxSize().alpha(0.35f), grigio = true)
        Text("Persa", Modifier.clip(FormaCarta).background(Color(0xCC020617)).padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color(0xFFCFD8E3), maxLines = 1, style = MaterialTheme.typography.titleMedium.copy(fontFamily = Federo))
    }
}

@Composable
private fun MiniaturaVecchia(g: LocalDate, p: Periodo, onTocca: () -> Unit) {
    val ctx = LocalContext.current
    val st = Archivio.stile(ctx, g)
    val m = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(FormaCarta).clickable(onClick = onTocca)
    if (st == Stile.OPERA) {
        val o = remember(g) { Archivio.opera(ctx, g, p) }
        Image(painterResource(o.res), o.titolo, m, contentScale = ContentScale.Crop)
    } else Box(m.background(Brush.linearGradient(listOf(Oro1, Oro2, Oro3, Oro2))), contentAlignment = Alignment.Center) {
        Text(Tema.di(g, g == p.ultimo, st == Stile.CLASSICO).emoji, style = MaterialTheme.typography.displaySmall)
    }
}

/** Una carta dell'album aperta a tutto schermo. */
@Composable
internal fun DialogoBologna(
    giorno: LocalDate,
    carta: CartaBologna,
    scoperta: Boolean,
    onScopri: () -> Unit,
    onChiudi: () -> Unit,
) {
    val periodo = remember(giorno) { Astro.periodo(giorno) }
    var tentativo by remember { mutableIntStateOf(0) }
    var girata by remember { mutableStateOf(scoperta) }
    Dialog(onDismissRequest = onChiudi, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF7020617)).verticalScroll(rememberScrollState()).padding(SpazioDialogo),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CartaGrande(giorno, periodo, carta, scoperta, tentativo, girata, { girata = it }, Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                invito = "👆 Tocca per girarla", invitoGirata = "👆 Tocca per girarla", onScopri = onScopri)
            // Come nell'altra carta: Chiudi, poi Info (che sul dorso tiene il posto), poi il resto.
            OutlinedButton(onClick = onChiudi, Modifier.padding(top = 8.dp)) { Text("Chiudi", color = Oro3) }
            BottoneInfo(visibile = scoperta && girata) { InfoBologna(giorno, periodo, carta) }
            OutlinedButton(onClick = { tentativo++ }) { Text("↻ Ricarica l'immagine", color = Oro3, textAlign = TextAlign.Center) }
        }
    }
}
