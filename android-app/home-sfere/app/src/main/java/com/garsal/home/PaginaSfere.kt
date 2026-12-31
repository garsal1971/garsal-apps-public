package com.garsal.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

internal val Bordo = Color(0xFF111111)
private val MARGINE_TOTALE = 16.dp
private val Ombra = Shadow(Color(0xB3000000), Offset(0f, 2f), 8f)

@Composable
fun PaginaSfere(
    stato: HomeState,
    onApri: (Sfera) -> Unit,
    onApriAppSphere: () -> Unit,
    onSalvaPosizioni: (Map<String, Pair<Float, Float>>) -> Unit,
    onCassetto: (Sfera, Boolean) -> Unit,
    onTotale: () -> Unit,
) {
    var impostazioni by remember { mutableStateOf(false) }
    var elencoCassetto by remember { mutableStateOf(false) }
    var sopraCassetto by remember { mutableStateOf(false) }
    var areaCassetto by remember { mutableStateOf(Rect.Zero) }
    var ingombroTotale by remember { mutableStateOf(IntSize.Zero) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Orologio(onImpostazioni = { impostazioni = true }) {
            if (stato.sfere.isNotEmpty()) Cassetto(
                sfere = stato.sfereNelCassetto,
                evidenziato = sopraCassetto,
                onClick = { elencoCassetto = true },
                modifier = Modifier.onGloballyPositioned { areaCassetto = it.boundsInRoot() },
            )
        }
        if (stato.sfere.isEmpty()) {
            SenzaSfere(onApriAppSphere)
        } else Box(Modifier.fillMaxSize()) {
            // Finché il riquadro non è misurato le sfere aspettano: disegnate
            // prima, salterebbero via da lì sotto un istante dopo.
            val misurato = stato.totale == null || ingombroTotale != IntSize.Zero
            if (stato.sfereInHome.isNotEmpty() && misurato) CampoSfere(
                stato.sfereInHome, stato.posizioni, onApri, onSalvaPosizioni,
                riquadro = ingombroTotale.takeIf { stato.totale != null },
                // Conta il dito e non la sfera, che dal suo campo non esce.
                onDito = { sopraCassetto = it != null && areaCassetto.contains(it) },
                onLasciata = { sfera ->
                    if (sopraCassetto) onCassetto(sfera, true)
                    sopraCassetto = false
                },
            )
            stato.totale?.let { totale ->
                RiquadroTotale(
                    totale, onTotale,
                    Modifier.align(Alignment.BottomStart).padding(MARGINE_TOTALE)
                        .onSizeChanged { ingombroTotale = it },
                )
            }
        }
    }

    if (elencoCassetto) DialogoCassetto(
        sfere = stato.sfereNelCassetto,
        onApri = { elencoCassetto = false; onApri(it) },
        onRimetti = { onCassetto(it, false) },
        onChiudi = { elencoCassetto = false },
    )
    if (impostazioni) DialogoImpostazioni(stato.accessoUtilizzo) { impostazioni = false }
}

@Composable
private fun Orologio(onImpostazioni: () -> Unit, accanto: @Composable () -> Unit) {
    var adesso by remember { mutableStateOf(LocalDateTime.now()) }
    var visibile by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        visibile = true
        onPauseOrDispose { visibile = false }
    }
    // Gira solo a Home in vista: un orologio che nessuno guarda è solo batteria.
    LaunchedEffect(visibile) {
        while (visibile) {
            adesso = LocalDateTime.now()
            delay(60_000L - adesso.second * 1000L - adesso.nano / 1_000_000L)
        }
    }
    val stile = TextStyle(color = Color.White, shadow = Ombra)
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                adesso.format(DateTimeFormatter.ofPattern("HH:mm")),
                style = stile, fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Light,
            )
            Text(
                adesso.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)),
                style = stile, fontSize = 16.sp, lineHeight = 20.sp,
            )
        }
        IconButton(onClick = onImpostazioni) {
            Icon(Icons.Default.Settings, "Impostazioni della Home", tint = Color.White)
        }
        accanto()
    }
}

@Composable
private fun SenzaSfere(onApriAppSphere: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.clip(RoundedCornerShape(20.dp)).background(Colori.pannello).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Le sfere arrivano da AppSphere nativa. Aggiornala all'ultima versione, " +
                    "aprila una volta e torna qui.",
                color = Colori.scuro, textAlign = TextAlign.Center,
            )
            Button(onClick = onApriAppSphere) { Text("Apri AppSphere") }
        }
    }
}

@Composable
private fun CampoSfere(
    sfere: List<Sfera>,
    salvate: Map<String, Pair<Float, Float>>,
    onApri: (Sfera) -> Unit,
    onSalvaPosizioni: (Map<String, Pair<Float, Float>>) -> Unit,
    /** Quanto occupa il riquadro del totale, in basso a sinistra: le sfere lo scansano. */
    riquadro: IntSize?,
    /** Dov'è il dito mentre trascina, rispetto allo schermo; `null` a gesto annullato. */
    onDito: (Offset?) -> Unit,
    onLasciata: (Sfera) -> Unit,
) {
    val densita = LocalDensity.current.density
    var origine by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origine = it.positionInRoot() }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()

        val raggi = remember(sfere, densita) {
            val massimo = sfere.maxOf { it.punteggio }
            sfere.map { BubbleLayout.diametro(it.punteggio, massimo, densita) / 2f }
        }

        val margine = with(LocalDensity.current) { MARGINE_TOTALE.toPx() }
        val pannelli = remember(riquadro, h) {
            listOfNotNull(riquadro?.let {
                BubbleLayout.Pannello(margine, h - margine - it.height, it.width.toFloat(), it.height.toFloat())
            })
        }

        // Si riparte da dove le sfere erano: un'icona che cambia posto da sola
        // costringe a cercarla ogni volta.
        var posizioni by remember(sfere, w, h, pannelli) {
            val caso = Random(1)
            val nodi = mutableListOf<BubbleLayout.Nodo>()
            sfere.forEachIndexed { i, s ->
                val (x, y) = salvate[s.file]?.let { it.first * w to it.second * h }
                    ?: BubbleLayout.collocazioneIniziale(raggi[i], nodi, w, h, caso)
                nodi += BubbleLayout.Nodo(i, x, y, raggi[i])
            }
            BubbleLayout.assesta(nodi, w, h, pannelli)
            mutableStateOf(nodi.map { Offset(it.x, it.y) })
        }

        fun salva() = onSalvaPosizioni(
            salvate + sfere.mapIndexed { i, s ->
                s.file to (posizioni[i].x / w to posizioni[i].y / h)
            }
        )
        LaunchedEffect(sfere) { if (sfere.any { it.file !in salvate }) salva() }

        sfere.forEachIndexed { i, sfera ->
            SferaCerchio(
                sfera = sfera,
                raggio = raggi[i],
                centro = posizioni[i],
                onApri = { onApri(sfera) },
                onDito = { nelCampo -> onDito(nelCampo?.plus(origine)) },
                onTrascina = { d ->
                    val nodi = posizioni.mapIndexed { j, p -> BubbleLayout.Nodo(j, p.x, p.y, raggi[j]) }
                    nodi[i].x += d.x
                    nodi[i].y += d.y
                    BubbleLayout.risolviTrascinamento(nodi, i, w, h, pannelli)
                    posizioni = nodi.map { Offset(it.x, it.y) }
                },
                onLasciata = { salva(); onLasciata(sfera) },
            )
        }
    }
}

@Composable
private fun SferaCerchio(
    sfera: Sfera,
    raggio: Float,
    centro: Offset,
    onApri: () -> Unit,
    onDito: (Offset?) -> Unit,
    onTrascina: (Offset) -> Unit,
    onLasciata: () -> Unit,
) {
    val densita = LocalDensity.current.density
    val vibra = LocalHapticFeedback.current
    val trascina by rememberUpdatedState(onTrascina)
    val lasciata by rememberUpdatedState(onLasciata)
    val seguiDito by rememberUpdatedState(onDito)
    val centroAttuale by rememberUpdatedState(centro)
    val raggioAttuale by rememberUpdatedState(raggio)

    val sfondo = coloreDaHex(sfera.colore)
    val testo = if (sfondo.luminance() > 0.6f) Colori.scuro else Color.White
    val diametro = raggio * 2f / densita
    // Zero non si scrive e i conteggi nemmeno: stessa regola della home di
    // AppSphere, che dice quali numeri sono punti (`mostra_punteggio`).
    val conPunteggio = sfera.mostraPunteggio && sfera.punteggio != 0

    Box(
        Modifier
            .offset {
                IntOffset((centro.x - raggio).roundToInt(), (centro.y - raggio).roundToInt())
            }
            .size(diametro.dp)
            .clip(CircleShape)
            .background(sfondo)
            .border(3.dp, Bordo, CircleShape)
            .clickable(onClick = onApri)
            // ⚠️ Si sposta solo dopo una pressione lunga: qui strisciare il
            // dito cambia pagina, e le sfere occupano quasi tutto lo schermo.
            // Sta **dopo** `clickable`, quindi vede il gesto per primo: il dito
            // che si alza a fine spostamento non deve anche aprire l'app.
            .pointerInput(sfera.file) {
                var dito = Offset.Zero
                // Finita nel cassetto la sfera sparisce, e il gesto già chiuso
                // verrebbe anche annullato: si conclude una volta sola.
                var inMano = false
                fun concludi() {
                    if (inMano) lasciata()
                    inMano = false
                }
                detectDragGesturesAfterLongPress(
                    onDragStart = { tocco ->
                        vibra.performHapticFeedback(HapticFeedbackType.LongPress)
                        inMano = true
                        dito = centroAttuale - Offset(raggioAttuale, raggioAttuale) + tocco
                    },
                    onDragEnd = { concludi() },
                    onDragCancel = { if (inMano) seguiDito(null); concludi() },
                ) { cambio, d ->
                    cambio.consume()
                    dito += d
                    seguiDito(dito)
                    trascina(d)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Il testo segue il diametro e non i caratteri di sistema: ingrandito
        // due volte uscirebbe dal cerchio.
        val parola = max(sfera.nome.split(" ").maxOf { it.length }, 1)
        val tetto = diametro * if (conPunteggio) 0.22f else 0.26f
        val corpo = with(LocalDensity.current) {
            (diametro * 0.64f / (parola * 0.58f)).coerceIn(9f, max(9f, tetto)).dp.toSp()
        }
        val corpoPunti = with(LocalDensity.current) { max(diametro * 0.13f, 10f).dp.toSp() }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = (diametro * 0.1f).dp),
        ) {
            Text(
                sfera.nome, color = testo, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, fontSize = corpo, lineHeight = corpo * 1.2f,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (conPunteggio) Text(
                "${sfera.punteggio}", color = testo.copy(alpha = 0.75f),
                fontSize = corpoPunti, lineHeight = corpoPunti * 1.2f, maxLines = 1,
            )
        }
    }
}

internal fun coloreDaHex(hex: String): Color =
    hex.trim().removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)
        ?.let { Color(0xFF000000 or it) } ?: Colori.blu

/** Il riquadro rosso del totale, com'è nella home di AppSphere: si tocca e porta ai premi. */
@Composable
private fun RiquadroTotale(totale: Int, onClick: () -> Unit, modifier: Modifier) {
    val forma = RoundedCornerShape(10.dp)
    Column(
        modifier.clip(forma).background(Color(0xFFEE334E)).border(3.dp, Bordo, forma)
            .clickable(onClickLabel = "Apri i premi", onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            "TOTALE", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
            lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            String.format(Locale.ITALY, "%,d", totale), color = Color.White, fontSize = 28.sp,
            lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}
