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
 * Tutte le carte di tutte le stagioni, dalla più recente. Le carte di Bologna ci sono anche se
 * quel giorno l'app non è stata aperta (col dorso, da scoprire); le vecchie solo se scoperte.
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
                Text("$titolo · ${carte.size}", Modifier.padding(top = 8.dp), color = Oro3,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = Federo))
            }
            items(carte, key = { it.first.toString() }) { (g, p) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (Archivio.stile(ctx, g) == Stile.BOLOGNA) Miniatura(g, p, bologna.getValue(g), g in scoperte) { onApri(g) }
                    else MiniaturaVecchia(g, p) { onApri(g) }
                    Text(g.format(GIORNO_CORTO), color = Color(0xFFB8C4D6), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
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
            Modifier.fillMaxSize().background(Color(0xF7020617)).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            CartaGrande(giorno, periodo, carta, scoperta, tentativo, girata, { girata = it }, Modifier.widthIn(max = 420.dp).fillMaxWidth(), onScopri = onScopri)
            if (scoperta && girata) BottoneInfo(Modifier.padding(top = 8.dp)) { InfoBologna(giorno, periodo, carta) }
            OutlinedButton(onClick = { tentativo++ }, Modifier.padding(top = 8.dp)) { Text("↻ Ricarica l'immagine", color = Oro3, textAlign = TextAlign.Center) }
            OutlinedButton(onClick = onChiudi) { Text("Chiudi", color = Oro3) }
        }
    }
}
