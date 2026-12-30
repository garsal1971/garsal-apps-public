package com.garsal.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Prova gli intent in ordine: non tutti i telefoni hanno le stesse schermate. */
private fun Context.apriPrimo(vararg intent: Intent) {
    for (i in intent) try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    } catch (_: Exception) {
        // Si passa al successivo.
    }
    Toast.makeText(this, "Questo telefono non ha quella schermata", Toast.LENGTH_SHORT).show()
}

fun Context.disinstalla(pacchetto: String) =
    apriPrimo(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pacchetto")))

private fun Context.eLaHome(): Boolean = packageManager.resolveActivity(
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
    PackageManager.MATCH_DEFAULT_ONLY,
)?.activityInfo?.packageName == packageName

@Composable
fun DialogoImpostazioni(accessoUtilizzo: Boolean, onChiudi: () -> Unit) {
    val context = LocalContext.current
    val eLaHome = remember { context.eLaHome() }
    var versione by remember { mutableStateOf(false) }
    if (versione) {
        DialogoAggiornamento(onChiudi = { versione = false })
        return
    }

    @Composable
    fun Riga(pulsante: String, spiega: String, onClick: () -> Unit) {
        Column {
            OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(pulsante) }
            Text(spiega, color = Colori.spento, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }

    AlertDialog(
        onDismissRequest = onChiudi,
        confirmButton = { TextButton(onClick = onChiudi) { Text("Chiudi") } },
        title = { Text("Home Sfere · v${BuildConfig.VERSION_NAME}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Riga(
                    "Scegli la schermata Home",
                    if (eLaHome) "Ora è questa. Da qui si torna a quella di prima."
                    else "Ora è un'altra: scegli «Home Sfere» per usare questa.",
                ) {
                    context.apriPrimo(
                        Intent(Settings.ACTION_HOME_SETTINGS),
                        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
                    )
                }
                Riga(
                    "Conteggio delle aperture",
                    if (accessoUtilizzo) "Attivo: contano tutte le aperture degli ultimi 7 giorni."
                    else "Ora contano solo le app aperte da questa Home. Consentendo l'accesso " +
                        "ai dati di utilizzo contano anche quelle aperte da notifiche e recenti.",
                ) {
                    context.apriPrimo(
                        Intent(
                            Settings.ACTION_USAGE_ACCESS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                        ),
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                    )
                }
                Riga("Cambia lo sfondo", "Lo sfondo è quello del telefono.") {
                    context.apriPrimo(Intent(Intent.ACTION_SET_WALLPAPER))
                }
                Riga("Versione app", "Dice se ce n'è una più nuova e la scarica.") { versione = true }
            }
        },
    )
}
