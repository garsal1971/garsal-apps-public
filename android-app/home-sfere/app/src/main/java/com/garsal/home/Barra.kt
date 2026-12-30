package com.garsal.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * La barra fissa in basso: tre app scelte a mano, le stesse su tutte le pagine.
 * Un posto vuoto si tocca per riempirlo; uno pieno apre l'app, e tenendolo
 * premuto si cambia o si svuota.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BarraApp(
    stato: HomeState,
    onApri: (AppInstallata) -> Unit,
    onScegli: (posto: Int) -> Unit,
    onTogli: (posto: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Colori.pannello)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        stato.barra.forEachIndexed { posto, app ->
            var menu by remember { mutableStateOf(false) }
            Box {
                val base = Modifier.size(60.dp).clip(RoundedCornerShape(16.dp))
                when {
                    app != null -> Box(
                        base.combinedClickable(onLongClick = { menu = true }) { onApri(app) }
                            .semantics { contentDescription = "${app.nome}, barra" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (app.icona != null) Image(app.icona, null, Modifier.size(52.dp))
                    }
                    // L'elenco delle app non è ancora arrivato: un «+» qui
                    // direbbe che la scelta è andata persa.
                    stato.caricamento -> Box(base)
                    else -> Box(
                        base.border(2.dp, Colori.spento.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            .clickable { onScegli(posto) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Add, "Scegli l'app ${posto + 1} della barra", tint = Colori.spento)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Voce("Cambia app") { menu = false; onScegli(posto) }
                    Voce("Togli dalla barra") { menu = false; onTogli(posto) }
                }
            }
        }
    }
}

/**
 * La scelta di un'app per la barra, a tutto schermo e non in una finestra: coi
 * caratteri grandi e la tastiera aperta, in una finestra resterebbero due righe.
 */
@Composable
fun SceltaApp(app: List<AppInstallata>, onScelta: (AppInstallata) -> Unit, onChiudi: () -> Unit) {
    var ricerca by remember { mutableStateOf("") }
    val trovate = remember(app, ricerca) { cerca(app, ricerca) }
    BackHandler(onBack = onChiudi)
    Column(
        // Scuro dietro le barre di sistema, che hanno i simboli bianchi.
        Modifier.fillMaxSize().background(Colori.scuro)
            // Senza, i tocchi a vuoto passerebbero alle pagine che stanno sotto.
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding().background(Color.White).imePadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Quale app nella barra?", Modifier.weight(1f), color = Colori.scuro,
                fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
            )
            IconButton(onClick = onChiudi) { Icon(Icons.Default.Close, "Chiudi", tint = Colori.scuro) }
        }
        OutlinedTextField(
            value = ricerca, onValueChange = { ricerca = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            placeholder = { Text("Cerca") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true, shape = RoundedCornerShape(18.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(trovate, key = { it.chiave }) { a ->
                Row(
                    Modifier.fillMaxWidth().clickable { onScelta(a) }
                        .heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (a.icona != null) Image(a.icona, null, Modifier.size(44.dp))
                    else Box(Modifier.size(44.dp))
                    Text(a.nome, Modifier.weight(1f), color = Colori.scuro)
                }
            }
        }
    }
}
