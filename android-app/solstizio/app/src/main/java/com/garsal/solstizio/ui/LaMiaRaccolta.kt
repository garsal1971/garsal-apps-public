package com.garsal.solstizio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garsal.solstizio.Raccolta
import kotlinx.coroutines.launch

/** Il codice della raccolta, com'è andato il salvataggio, e il recupero da un altro telefono. */
@Composable
internal fun DialogoRaccolta(onCambiata: () -> Unit, onChiudi: () -> Unit) {
    val ctx = LocalContext.current
    val appunti = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var codice by remember { mutableStateOf(Raccolta.codice(ctx)) }
    var stato by remember { mutableStateOf("Salvo sul server…") }
    var recupero by remember { mutableStateOf(false) }
    var scritto by remember { mutableStateOf("") }
    var lavora by remember { mutableStateOf(false) }

    fun riferisci(r: Result<Raccolta.Esito>, bene: String) {
        stato = r.fold({ if (it.nuove) onCambiata(); "✅ $bene: ${it.carte} carte" }, { "⚠️ Non riuscito: ${motivoRete(it)}" })
    }
    LaunchedEffect(Unit) { riferisci(Raccolta.sincronizza(ctx), "Salvate sul server") }

    AlertDialog(
        onDismissRequest = onChiudi,
        title = { Text("💾 La mia raccolta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stato, color = Color.White)
                Text("Questo è il tuo codice. Conservalo: se cambi telefono o disinstalli l'app, è l'unico modo per ritrovare le carte.")
                Text(Raccolta.leggibile(codice), Modifier.fillMaxWidth(), color = Oro3, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge)
                TextButton({ appunti.setText(AnnotatedString(Raccolta.leggibile(codice))); stato = "📋 Codice copiato" }) { Text("📋 Copia il codice") }
                if (!recupero) TextButton({ recupero = true }) { Text("↩ Ho già una raccolta") }
                else {
                    OutlinedTextField(scritto, { scritto = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Il codice della raccolta") })
                    val pulito = Raccolta.ripulisci(scritto)
                    TextButton({
                        lavora = true
                        scope.launch {
                            val r = Raccolta.recupera(ctx, pulito!!)
                            riferisci(r, "Raccolta ritrovata")
                            if (r.isSuccess) { codice = Raccolta.codice(ctx); recupero = false; scritto = "" }
                            lavora = false
                        }
                    }, enabled = pulito != null && !lavora) { Text(if (lavora) "Cerco…" else "Ritrova le mie carte") }
                }
            }
        },
        confirmButton = { TextButton(onChiudi) { Text("Chiudi") } },
    )
}
