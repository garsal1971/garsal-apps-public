package com.garsal.solstizio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garsal.solstizio.Astro
import com.garsal.solstizio.CartaBologna
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.oreLuce
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATA = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN)
private val ORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)

/** Sotto la carta scoperta: il luogo, la data, il tempo che fa e la luce. */
@Composable
internal fun InfoBologna(giorno: LocalDate, periodo: Periodo, carta: CartaBologna) {
    val sole = remember(giorno) { Astro.sole(giorno) }
    val diff = remember(giorno) { sole.minutiLuce - Astro.sole(giorno.minusDays(1)).minutiLuce }
    val testo2 = Color(0xFFB8C4D6)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(carta.luogo, color = Oro3, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Federo))
        Text(giorno.format(DATA).replaceFirstChar { it.uppercase() }, color = Color.White, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium)
        Text(carta.didascalia, color = testo2, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        if (carta.min != null || carta.max != null) Text("🌡️ ${gradi(carta.min)} / ${gradi(carta.max)}", Modifier.padding(top = 6.dp),
            color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text("🌅 ${sole.alba.format(ORA)}  ·  🌇 ${sole.tramonto.format(ORA)}", color = Color.White, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
        Text("☀️ ${oreLuce(sole.minutiLuce)} di luce" + (if (diff > 0) " (+$diff min da ieri)" else if (diff < 0) " ($diff min da ieri)" else ""),
            color = testo2, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        if (giorno == periodo.ultimo) Text("${periodo.prossimo.tipo.emoji} ${periodo.prossimo.tipo.nome} alle ${periodo.prossimo.istante.format(ORA)}",
            color = Color(0xFFFFD54F), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}
