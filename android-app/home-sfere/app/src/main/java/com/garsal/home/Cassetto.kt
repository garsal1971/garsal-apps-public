package com.garsal.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PER_RIGA = 3
private const val MASSIMO = PER_RIGA * PER_RIGA

/**
 * 🗄️ Il cassetto delle sfere che si usano meno: ci si trascina sopra una sfera,
 * e toccandolo si apre l'elenco. È **separato** da quello di AppSphere.
 *
 * ⚠️ Misura fissa, e si vede anche da vuoto: se crescesse o comparisse durante
 * un trascinamento cambierebbe l'altezza del campo, e le sfere si
 * ricollocherebbero sotto il dito.
 */
@Composable
fun Cassetto(sfere: List<Sfera>, evidenziato: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
            .background(if (evidenziato) Color(0xFFFDE68A) else Color(0xFFE5E7EB))
            .border(3.dp, Bordo, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Cassetto, ${sfere.size} sfere" },
        contentAlignment = Alignment.Center,
    ) {
        if (sfere.isEmpty()) Text("🗄️", fontSize = 22.sp)
        else Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            sfere.take(MASSIMO).chunked(PER_RIGA).forEach { riga ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    riga.forEach { Pallina(it, 14) }
                }
            }
        }
    }
}

@Composable
private fun Pallina(sfera: Sfera, lato: Int) = Box(
    Modifier.size(lato.dp).clip(CircleShape).background(coloreDaHex(sfera.colore))
        .border(1.5.dp, Bordo, CircleShape)
)

/** Un tocco sul nome apre la sfera, la freccia la rimette in home. */
@Composable
fun DialogoCassetto(
    sfere: List<Sfera>,
    onApri: (Sfera) -> Unit,
    onRimetti: (Sfera) -> Unit,
    onChiudi: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onChiudi,
        confirmButton = { TextButton(onClick = onChiudi) { Text("Chiudi") } },
        title = { Text("Cassetto") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (sfere.isEmpty()) "È vuoto."
                    else "Tocca una sfera per aprirla.",
                    color = Colori.spento,
                )
                sfere.forEach { s ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF3F4F6)).padding(start = 12.dp, end = 4.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().clickable { onApri(s) }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Pallina(s, 24)
                            Text(s.nome, Modifier.weight(1f), color = Colori.scuro, fontSize = 16.sp)
                        }
                        // Sotto e non accanto: coi caratteri grandi, sulla
                        // stessa riga al nome resterebbero tre lettere.
                        TextButton(onClick = { onRimetti(s) }, Modifier.align(Alignment.End)) {
                            Text("↩ Rimetti in home")
                        }
                    }
                }
                Text(
                    "Per metterne una qui, tienila premuta e trascinala sul quadrato.",
                    color = Colori.spento, fontSize = 13.sp, lineHeight = 17.sp,
                )
            }
        },
    )
}
