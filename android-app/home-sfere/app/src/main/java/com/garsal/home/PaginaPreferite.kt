package com.garsal.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Quante miniature si vedono da chiusa; se le app sono di più, l'ultima è «+N». */
private const val MINIATURE = 4

/** Pagina di destra: le preferite, nell'ordine scelto a mano, anche in cartelle. */
@Composable
fun PaginaPreferite(stato: HomeState, tornaAlCentro: Int, onApri: (AppInstallata) -> Unit, azioni: Azioni) {
    val voci = remember(stato.app, stato.preferite) { stato.vociPreferite }
    var idAperta by remember { mutableStateOf<String?>(null) }
    var daMettere by remember { mutableStateOf<AppInstallata?>(null) }
    var daRinominare by remember { mutableStateOf<Cartella?>(null) }

    // Il tasto Home chiude quel che è aperto, come le altre finestre.
    LaunchedEffect(tornaAlCentro) {
        idAperta = null
        daMettere = null
        daRinominare = null
    }

    Pannello {
        Text(
            "Preferite", color = Colori.scuro, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        if (voci.isEmpty()) {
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
                items(
                    voci,
                    key = { it.chiave },
                    span = {
                        val larga = it is VocePreferita.Gruppo && it.cartella.larga
                        GridItemSpan(if (larga) minOf(2, maxLineSpan) else 1)
                    },
                ) { voce ->
                    when (voce) {
                        is VocePreferita.Singola -> IconaApp(voce.app, onApri) { chiudi ->
                            VociSposta(voce.chiave, voci.map { it.chiave }, azioni)
                            Voce("📁 Metti in una cartella…") { chiudi(); daMettere = voce.app }
                            Voce("★ Togli dalle preferite") {
                                chiudi(); azioni.cambiaPreferite { it.togli(voce.chiave) }
                            }
                            VociComuni(voce.app, azioni, chiudi)
                        }
                        is VocePreferita.Gruppo -> Casella(
                            voce.cartella.nome,
                            onClick = { idAperta = voce.chiave },
                            menu = { chiudi ->
                                val larga = voce.cartella.larga
                                VociSposta(voce.chiave, voci.map { it.chiave }, azioni)
                                Voce("Rinomina…") { chiudi(); daRinominare = voce.cartella }
                                Voce(if (larga) "Stringi a un posto" else "Allarga a due posti") {
                                    chiudi()
                                    azioni.cambiaPreferite { p -> p.cambia(voce.chiave) { it.copy(larga = !larga) } }
                                }
                                Voce("Sciogli la cartella") {
                                    chiudi(); azioni.cambiaPreferite { it.sciogli(voce.chiave) }
                                }
                            },
                        ) { Miniature(voce) }
                    }
                }
            }
        }
    }

    voci.filterIsInstance<VocePreferita.Gruppo>().find { it.chiave == idAperta }?.let { gruppo ->
        CartellaAperta(
            gruppo = gruppo,
            // Tornando dall'app si ritrova la Home, non la cartella aperta.
            onApri = { idAperta = null; onApri(it) },
            onSposta = { idAperta = null; daMettere = it },
            onChiudi = { idAperta = null },
            azioni = azioni,
        )
    }
    daMettere?.let { app ->
        SceltaCartella(app, stato.preferite, azioni) { daMettere = null }
    }
    daRinominare?.let { c ->
        var nome by remember(c.id) { mutableStateOf(c.nome) }
        AlertDialog(
            onDismissRequest = { daRinominare = null },
            title = { Text("Rinomina la cartella") },
            text = { CampoNome(nome, "Nome") { nome = it } },
            confirmButton = {
                TextButton(enabled = nome.isNotBlank(), onClick = {
                    azioni.cambiaPreferite { p -> p.cambia(c.id) { it.copy(nome = nome.trim()) } }
                    daRinominare = null
                }) { Text("Salva") }
            },
            dismissButton = { TextButton(onClick = { daRinominare = null }) { Text("Annulla") } },
        )
    }
}

/**
 * Il menù resta aperto: per spostarla di tre posti si tocca tre volte, senza
 * ricominciare da capo. Si scambia con la vicina **visibile**: una
 * disinstallata in mezzo non conta.
 */
@Composable
private fun VociSposta(chiave: String, visibili: List<String>, azioni: Azioni) {
    val i = visibili.indexOf(chiave)
    visibili.getOrNull(i - 1)?.let { v ->
        Voce("← Sposta prima") { azioni.cambiaPreferite { it.scambia(chiave, v) } }
    }
    visibili.getOrNull(i + 1)?.let { v ->
        Voce("→ Sposta dopo") { azioni.cambiaPreferite { it.scambia(chiave, v) } }
    }
}

/** La cartella chiusa, alta come un'icona: quattro in fila se larga, due per due se stretta. */
@Composable
private fun Miniature(gruppo: VocePreferita.Gruppo) {
    val scala = scalaIcone()
    val larga = gruppo.cartella.larga
    val lato = (if (larga) 34.dp else 22.dp) * scala
    val mostrate = if (gruppo.app.size > MINIATURE) gruppo.app.take(MINIATURE - 1) else gruppo.app
    val altre = gruppo.app.size - mostrate.size
    val fondo = Modifier.clip(RoundedCornerShape(16.dp)).background(Colori.blu.copy(alpha = 0.14f))

    @Composable
    fun Posto(i: Int) = Box(Modifier.size(lato), contentAlignment = Alignment.Center) {
        val app = mostrate.getOrNull(i)
        when {
            app?.icona != null -> Image(app.icona, null, Modifier.size(lato))
            app == null && i == mostrate.size && altre > 0 -> Text(
                "+$altre", color = Colori.scuro, fontWeight = FontWeight.Bold, maxLines = 1,
                fontSize = (if (larga) 14.sp else 10.sp) * frenoTesto(), letterSpacing = 0.sp,
            )
        }
    }

    if (larga) Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).then(fondo)
            .heightIn(min = 52.dp * scala).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) { repeat(MINIATURE) { Posto(it) } }
    else Column(
        fondo.size(52.dp * scala), Arrangement.Center, Alignment.CenterHorizontally,
    ) { repeat(2) { riga -> Row { repeat(2) { Posto(riga * 2 + it) } } } }
}

@Composable
private fun CartellaAperta(
    gruppo: VocePreferita.Gruppo,
    onApri: (AppInstallata) -> Unit,
    onSposta: (AppInstallata) -> Unit,
    onChiudi: () -> Unit,
    azioni: Azioni,
) {
    // Larga quanto lo schermo: nella larghezza di una finestra normale, coi
    // caratteri grandi, resterebbero due colonne.
    Dialog(onDismissRequest = onChiudi, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp)
                // Pieno, non come il pannello: sotto ci sono le altre icone.
                .clip(RoundedCornerShape(24.dp)).background(Color.White),
        ) {
            Text(
                gruppo.cartella.nome, color = Colori.scuro, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
            )
            LazyVerticalGrid(
                columns = colonne(),
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
            ) {
                items(gruppo.app, key = { it.chiave }) { app ->
                    IconaApp(app, onApri) { chiudi ->
                        VociSposta(app.chiave, gruppo.app.map { it.chiave }, azioni)
                        Voce("Togli dalla cartella") { chiudi(); azioni.cambiaPreferite { it.estrai(app.chiave) } }
                        Voce("📁 Metti in un'altra…") { chiudi(); onSposta(app) }
                        Voce("★ Togli dalle preferite") { chiudi(); azioni.cambiaPreferite { it.togli(app.chiave) } }
                        VociComuni(app, azioni, chiudi)
                    }
                }
            }
        }
    }
}

/** Una delle cartelle che ci sono già, o una nuova scrivendone il nome. */
@Composable
private fun SceltaCartella(app: AppInstallata, preferite: Preferite, azioni: Azioni, onChiudi: () -> Unit) {
    var nome by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onChiudi,
        title = { Text("Metti «${app.nome}» in…") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                preferite.cartelle.filter { app.chiave !in it.app }.forEach { c ->
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { azioni.cambiaPreferite { it.metti(app.chiave, c.id) }; onChiudi() }
                            .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text("📁 ${c.nome}", color = Colori.scuro) }
                }
                CampoNome(nome, "Nuova cartella") { nome = it }
            }
        },
        confirmButton = {
            TextButton(enabled = nome.isNotBlank(), onClick = {
                val id = "cartella:${System.currentTimeMillis()}"
                azioni.cambiaPreferite { it.nuova(app.chiave, id, nome.trim()) }
                onChiudi()
            }) { Text("Crea") }
        },
        dismissButton = { TextButton(onClick = onChiudi) { Text("Annulla") } },
    )
}

@Composable
private fun CampoNome(nome: String, etichetta: String, onCambia: (String) -> Unit) = OutlinedTextField(
    value = nome, onValueChange = onCambia, label = { Text(etichetta) },
    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
)
