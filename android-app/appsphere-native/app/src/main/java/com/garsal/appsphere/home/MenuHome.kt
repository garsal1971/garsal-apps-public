package com.garsal.appsphere.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garsal.appsphere.core.Palette
import com.garsal.appsphere.inoltro.SezioneInoltro

/**
 * ☰ Il menù della home (APK 1.0.171), al posto del ⚙️: 📱 versione e aggiornamento, e
 * 📨 Inoltro messaggi diviso per sezione (una voce per [SezioneInoltro]).
 *
 * ⚠️ Voci con `heightIn(min)` e non `NavigationDrawerItem`, che ha un'altezza fissa di 56 dp:
 * coi caratteri di sistema grandi l'etichetta andrebbe tagliata. Il cassetto scorre in verticale.
 */
@Composable
fun MenuHome(
    onVersione: () -> Unit,
    onSezione: (String) -> Unit,
    /** Non null solo quando le notifiche dello studio di Ada sono spente per Salvatore. */
    onRiattivaScuola: (() -> Unit)? = null,
) {
    ModalDrawerSheet {
        Column(
            Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        ) {
            Text(
                "AppSphere",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Voce("📱 Versione e aggiornamento", onClick = onVersione)
            if (onRiattivaScuola != null) {
                Voce("🔔 Notifiche scuola: riattiva", onClick = onRiattivaScuola)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "📨 Inoltro messaggi",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Palette.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            SezioneInoltro.entries.forEach { s ->
                Voce(s.titolo, rientro = true) { onSezione(s.rotta) }
            }
        }
    }
}

@Composable
private fun Voce(testo: String, rientro: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(start = if (rientro) 36.dp else 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(testo, style = MaterialTheme.typography.bodyLarge)
    }
}
