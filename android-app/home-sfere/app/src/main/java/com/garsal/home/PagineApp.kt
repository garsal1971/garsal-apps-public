package com.garsal.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Pannello(contenuto: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp)).background(Colori.pannello),
        content = contenuto,
    )
}

/** Pagina di sinistra: ricerca e tutte le app, dalla più usata. */
@Composable
fun PaginaTutte(
    stato: HomeState,
    ricerca: String,
    onRicerca: (String) -> Unit,
    onApri: (AppInstallata) -> Unit,
    azioni: Azioni,
) {
    val trovate = remember(stato.app, ricerca) { cerca(stato.app, ricerca) }
    val griglia = rememberLazyGridState()
    // Cambiata la ricerca (o l'ordine) si riparte dall'alto, dove sta la più usata.
    LaunchedEffect(trovate) { griglia.scrollToItem(0) }

    Pannello {
        OutlinedTextField(
            value = ricerca,
            onValueChange = onRicerca,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            placeholder = { Text("Cerca un'app") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (ricerca.isNotEmpty()) IconButton(onClick = { onRicerca("") }) {
                    Icon(Icons.Default.Close, "Cancella la ricerca")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            // «Vai» apre la prima, che fra quelle trovate è la più usata.
            keyboardActions = KeyboardActions(onGo = {
                if (ricerca.isNotBlank()) trovate.firstOrNull()?.let(onApri)
            }),
        )
        if (trovate.isEmpty()) {
            Messaggio(
                if (stato.caricamento) "Leggo le app del telefono…"
                else "Nessuna app si chiama «${ricerca.trim()}»."
            )
        } else {
            LazyVerticalGrid(
                columns = colonne(),
                state = griglia,
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
            ) {
                items(trovate, key = { it.chiave }) { app ->
                    IconaApp(app, onApri) { chiudi ->
                        val gia = app.chiave in stato.chiaviPreferite
                        Voce(if (gia) "★ Togli dalle preferite" else "☆ Aggiungi alle preferite") {
                            chiudi(); azioni.cambiaPreferita(app)
                        }
                        VociComuni(app, azioni, chiudi)
                    }
                }
            }
        }
    }
}

/** Pagina di destra: le preferite, nell'ordine scelto a mano. */
@Composable
fun PaginaPreferite(stato: HomeState, onApri: (AppInstallata) -> Unit, azioni: Azioni) {
    val preferite = stato.preferite
    Pannello {
        Text(
            "Preferite", color = Colori.scuro, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        if (preferite.isEmpty()) {
            Messaggio(
                if (stato.caricamento) "Leggo le app del telefono…"
                else "Ancora nessuna.\n\nVai alla pagina di sinistra, tieni premuta un'app e " +
                    "scegli «Aggiungi alle preferite»."
            )
        } else {
            LazyVerticalGrid(
                columns = colonne(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
            ) {
                items(preferite, key = { it.chiave }) { app ->
                    IconaApp(app, onApri) { chiudi ->
                        // Il menù resta aperto: per spostarla di tre posti si
                        // tocca tre volte, senza ricominciare da capo.
                        if (app != preferite.first()) Voce("← Sposta prima") { azioni.spostaPreferita(app, -1) }
                        if (app != preferite.last()) Voce("→ Sposta dopo") { azioni.spostaPreferita(app, 1) }
                        Voce("★ Togli dalle preferite") { chiudi(); azioni.cambiaPreferita(app) }
                        VociComuni(app, azioni, chiudi)
                    }
                }
            }
        }
    }
}

/** Colonne che si allargano coi caratteri di sistema: quattro, o tre se grandi. */
@Composable
private fun colonne() =
    GridCells.Adaptive(80.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f))

@Composable
private fun Messaggio(testo: String) {
    Text(
        testo, color = Colori.spento, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(28.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IconaApp(
    app: AppInstallata,
    onApri: (AppInstallata) -> Unit,
    menu: @Composable ColumnScope.(chiudi: () -> Unit) -> Unit,
) {
    var aperto by remember { mutableStateOf(false) }
    val scala = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)
    // Anche il nome cresce fino a un tetto, lo stesso delle colonne: oltre,
    // «WhatsApp» non sta più in una riga e si spezza a metà parola.
    val freno = (1.4f / LocalDensity.current.fontScale).coerceAtMost(1f)
    Box {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(onLongClick = { aperto = true }) { onApri(app) }
                .padding(horizontal = 1.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val lato = Modifier.size(52.dp * scala)
            if (app.icona != null) Image(app.icona, null, lato) else Box(lato)
            Text(
                app.nome, color = Colori.scuro, textAlign = TextAlign.Center,
                fontSize = 13.sp * freno, lineHeight = 16.sp * freno, letterSpacing = 0.sp,
                // Sempre due righe: con nomi di lunghezza diversa le file si
                // sfalserebbero.
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = aperto, onDismissRequest = { aperto = false }) {
            menu { aperto = false }
        }
    }
}

@Composable
internal fun Voce(testo: String, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(testo) }, onClick = onClick)

@Composable
private fun VociComuni(app: AppInstallata, azioni: Azioni, chiudi: () -> Unit) {
    val context = LocalContext.current
    Voce("Informazioni app") { chiudi(); azioni.apriScheda(app) }
    if (app.disinstallabile) Voce("Disinstalla…") { chiudi(); context.disinstalla(app.pacchetto) }
}
