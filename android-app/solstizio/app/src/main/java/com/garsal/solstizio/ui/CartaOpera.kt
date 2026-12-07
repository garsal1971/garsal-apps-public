package com.garsal.solstizio.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garsal.solstizio.Astro
import com.garsal.solstizio.Luogo
import com.garsal.solstizio.Opera
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.oreLuce
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * La carta-opera (dalla v1.0.5): l'immagine è già una carta fatta e finita
 * (cornice, fondo e quadro, preparati con scripts/carte_solstizio.py). Sulla
 * carta l'app scrive SOLO il giorno e le temperature, nella fascia scura in
 * basso che l'immagine lascia libera; tutto il resto sta fuori ([InfoOpera]).
 */

private val IT = Locale.ITALIAN
private val GIORNO = DateTimeFormatter.ofPattern("EEEE", IT)
private val DATA = DateTimeFormatter.ofPattern("d MMMM yyyy", IT)
private val ORA = DateTimeFormatter.ofPattern("HH:mm", IT)

private val Ombra = Shadow(Color(0xCC000000), blurRadius = 8f)

@Composable
internal fun FronteOpera(giorno: LocalDate, opera: Opera, meteo: StatoMeteo, modifier: Modifier) {
    Box(modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
        Image(
            painterResource(opera.res), contentDescription = "${opera.titolo}, ${opera.autore}",
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        )
        // Il giorno e le temperature: niente altezze fisse, coi caratteri grandi
        // la fascia sale sul quadro invece di tagliare il testo.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Color(0xE6000000))))
                .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                giorno.format(GIORNO).replaceFirstChar { it.uppercase() },
                color = Oro3,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, shadow = Ombra,
                ),
            )
            Text(
                giorno.format(DATA),
                color = Color.White,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, shadow = Ombra,
                ),
            )
            Spacer(Modifier.height(6.dp))
            when (meteo) {
                StatoMeteo.Carico -> Text("…", color = Color(0xFFCFD8E3))
                is StatoMeteo.Manca -> Text("Temperature non disponibili", color = Color(0xFFFFAB91),
                    style = MaterialTheme.typography.bodyMedium)
                is StatoMeteo.Pronto -> Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Temperatura("min", gradi(meteo.t.min), Color(0xFF90CAF9))
                    Text("·", color = Oro2, style = MaterialTheme.typography.headlineSmall)
                    Temperatura("max", gradi(meteo.t.max), Color(0xFFFFAB91))
                }
            }
        }
    }
}

@Composable
private fun Temperatura(etichetta: String, valore: String, colore: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(valore, color = Color.White, style = MaterialTheme.typography.headlineMedium.copy(
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, shadow = Ombra))
        Text(etichetta, color = colore, style = MaterialTheme.typography.labelMedium)
    }
}

/** Tutto quel che non sta sulla carta: l'opera, il conto alla rovescia, la luce. */
@Composable
internal fun InfoOpera(giorno: LocalDate, periodo: Periodo, opera: Opera) {
    val sole = remember(giorno) { Astro.sole(giorno) }
    val ieri = remember(giorno) { Astro.sole(giorno.minusDays(1)) }
    val evento = remember(periodo) { Astro.sole(periodo.ultimo) }
    val mancano = ChronoUnit.DAYS.between(giorno, periodo.ultimo)
    val diff = sole.minutiLuce - ieri.minutiLuce
    val varia = when {
        diff > 0 -> " (+$diff min da ieri)"
        diff < 0 -> " ($diff min da ieri)"
        else -> " (come ieri)"
    }
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x22FFFFFF))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "«${opera.titolo}»", color = Oro3, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
        )
        Text("${opera.autore}, ${opera.anno}", color = Color(0xFFCFD8E3), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            when {
                giorno == periodo.ultimo -> "${periodo.prossimo.tipo.emoji} Oggi alle ${periodo.prossimo.istante.format(ORA)}: ${periodo.prossimo.tipo.nome}!"
                mancano == 1L -> "${periodo.prossimo.tipo.emoji} Domani: ${periodo.prossimo.tipo.nome}"
                else -> "${periodo.prossimo.tipo.emoji} Ancora $mancano giorni a: ${periodo.prossimo.tipo.nome}"
            },
            color = Color(0xFFFFD54F), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text("🌅 Alba ${sole.alba.format(ORA)}  ·  🌇 Tramonto ${sole.tramonto.format(ORA)}",
            color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Text("☀️ ${oreLuce(sole.minutiLuce)} di luce$varia",
            color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Text("${periodo.prossimo.tipo.emoji} ${periodo.prossimo.tipo.al} ${oreLuce(evento.minutiLuce)}",
            color = Color(0xFFCFD8E3), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Text("📍 ${Luogo.NOME}", color = Color(0xFFB8C4D6), style = MaterialTheme.typography.bodySmall)
    }
}
