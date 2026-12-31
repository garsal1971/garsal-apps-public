package com.garsal.solstizio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.garsal.solstizio.Astro
import com.garsal.solstizio.CartaBologna
import com.garsal.solstizio.Luogo
import com.garsal.solstizio.Opera
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.oreLuce
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val DATA = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN)
private val ORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
private val Chiaro = Color(0xFFCFD8E3)

/**
 * Sotto la carta resta il solo bottone: il riquadro con le informazioni si apre toccandolo.
 * Con [visibile] spento il posto resta occupato: girando la carta non si sposta niente.
 */
@Composable
internal fun BottoneInfo(modifier: Modifier = Modifier, visibile: Boolean = true, contenuto: @Composable ColumnScope.() -> Unit) {
    var aperto by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { aperto = true }, if (visibile) modifier else modifier.alpha(0f).clearAndSetSemantics {}, enabled = visibile) { Text("ℹ️ Info", color = Oro3) }
    if (aperto) Dialog(onDismissRequest = { aperto = false }) { RiquadroInfo({ aperto = false }, contenuto) }
}

@Composable
internal fun RiquadroInfo(onChiudi: () -> Unit, contenuto: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF16305C))
            // Coi caratteri di sistema grandi può essere più alto dello schermo.
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        contenuto()
        Spacer(Modifier.height(14.dp))
        Button(onClick = onChiudi, colors = ButtonDefaults.buttonColors(containerColor = Oro2, contentColor = Color(0xFF2B1F04))) { Text("Chiudi") }
    }
}

/** Le informazioni di una carta-opera: l'opera, il conto alla rovescia, la luce. */
@Composable
internal fun InfoOpera(giorno: LocalDate, periodo: Periodo, opera: Opera) {
    Text(
        "«${opera.titolo}»", color = Oro3, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
    )
    Text("${opera.autore}, ${opera.anno}", color = Chiaro, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    ContoELuce(giorno, periodo)
}

/** Le informazioni di una carta di Bologna: il luogo, la data, il tempo che fa, il conto alla rovescia, la luce. */
@Composable
internal fun InfoBologna(giorno: LocalDate, periodo: Periodo, carta: CartaBologna) {
    Text(carta.luogo, color = Oro3, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Federo))
    Text(carta.didascalia, color = Chiaro, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(10.dp))
    Text(giorno.format(DATA).replaceFirstChar { it.uppercase() }, color = Color.White, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.titleMedium)
    if (carta.min != null || carta.max != null) Text("🌡️ ${gradi(carta.min)} / ${gradi(carta.max)}",
        color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    ContoELuce(giorno, periodo)
}

@Composable
private fun ContoELuce(giorno: LocalDate, periodo: Periodo) {
    val sole = remember(giorno) { Astro.sole(giorno) }
    val ieri = remember(giorno) { Astro.sole(giorno.minusDays(1)) }
    val evento = remember(periodo) { Astro.sole(periodo.ultimo) }
    val mancano = ChronoUnit.DAYS.between(giorno, periodo.ultimo)
    val diff = sole.minutiLuce - ieri.minutiLuce
    val tipo = periodo.prossimo.tipo
    val varia = when {
        diff > 0 -> " (+$diff min da ieri)"
        diff < 0 -> " ($diff min da ieri)"
        else -> " (come ieri)"
    }
    Spacer(Modifier.height(12.dp))
    Text(
        when (mancano) {
            0L -> "${tipo.emoji} ${tipo.nome} alle ${periodo.prossimo.istante.format(ORA)}!"
            1L -> "${tipo.emoji} Il giorno dopo: ${tipo.nome}"
            else -> "${tipo.emoji} Ancora $mancano giorni a: ${tipo.nome}"
        },
        color = Color(0xFFFFD54F), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(8.dp))
    Text("🌅 Alba ${sole.alba.format(ORA)}  ·  🌇 Tramonto ${sole.tramonto.format(ORA)}",
        color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Text("☀️ ${oreLuce(sole.minutiLuce)} di luce$varia",
        color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    if (mancano > 0) Text("${tipo.emoji} ${tipo.al} ${oreLuce(evento.minutiLuce)}",
        color = Chiaro, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Text("📍 ${Luogo.NOME}", color = Color(0xFFB8C4D6), style = MaterialTheme.typography.bodySmall)
}
