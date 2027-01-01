package com.garsal.solstizio.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.garsal.solstizio.CartaBologna
import com.garsal.solstizio.CarteBologna
import com.garsal.solstizio.Periodo
import com.garsal.solstizio.R
import com.garsal.solstizio.TipoEvento
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * La carta di Bologna: l'immagine arriva dal server già con la sua cornice Art Nouveau; l'app ci
 * mette sopra la targhetta con la data e i giorni che mancano. Il dorso ha il simbolo della stagione e
 * «Bologna» con l'anno.
 */

internal val Federo = FontFamily(Font(R.font.federo))
private val Inchiostro = Color(0xFF3C260A)
private val OroScuro = Color(0xFF8A5F10)

/** Gli angoli dei disegni sono tondi: si ritagliano in proporzione alla carta. */
internal val FormaCarta = RoundedCornerShape(8)

/** I margini di una carta aperta: in alto quanto la barra della home, così la carta non si sposta aprendosi. */
internal val SpazioDialogo = PaddingValues(16.dp, 56.dp, 16.dp, 16.dp)

private fun dorso(s: TipoEvento) = when (s) {
    TipoEvento.EQUINOZIO_PRIMAVERA -> R.drawable.dorso_primavera
    TipoEvento.SOLSTIZIO_ESTATE -> R.drawable.dorso_estate
    TipoEvento.EQUINOZIO_AUTUNNO -> R.drawable.dorso_autunno
    TipoEvento.SOLSTIZIO_INVERNO -> R.drawable.dorso_inverno
}

/**
 * Una scritta grande quanto dice la CARTA e non il sistema: sta dentro una targhetta disegnata,
 * coi caratteri di Android ingranditi uscirebbe. Le stesse cose, in testo che cresce, stanno
 * fuori dalla carta.
 */
@Composable
private fun Scritta(testo: String, alta: Dp, colore: Color, modifier: Modifier = Modifier) {
    val sp = with(LocalDensity.current) { alta.toSp() }
    Text(testo, modifier, color = colore, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
        style = TextStyle(fontFamily = Federo, fontSize = sp, lineHeight = sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false)))
}

@Composable
internal fun DorsoBologna(giorno: LocalDate, periodo: Periodo, modifier: Modifier = Modifier, grigio: Boolean = false) {
    BoxWithConstraints(modifier.aspectRatio(2f / 3f)) {
        val w = maxWidth
        Image(painterResource(dorso(periodo.stagione(giorno))), "Dorso della carta: ${periodo.stagione(giorno).stagione}",
            Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
            colorFilter = if (grigio) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null)
        // La targhetta avorio del disegno va dal 72,5% all'88% dell'altezza, in tutti e quattro.
        Column(Modifier.align(Alignment.TopCenter).offset(y = w * 1.5f * 0.725f).height(w * 1.5f * 0.155f),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Scritta("Bologna", w * 0.1f, Inchiostro)
            Scritta("${giorno.year}", w * 0.08f, OroScuro)
        }
    }
}

/** La carta di Capodanno 2027 è nata coi soli giorni sulla targhetta, e resta così. */
private val DATA_DAL = LocalDate.of(2027, 1, 2)
private val GIORNO_MESE = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)

/** La targhetta: in grande la data della carta («2 Gennaio»), sotto i giorni che mancano. */
private class Targhetta(val sopra: String, val sotto: String, val altaSotto: Float)

private fun targhetta(giorno: LocalDate, periodo: Periodo): Targhetta {
    val n = ChronoUnit.DAYS.between(giorno, periodo.ultimo)
    val t = periodo.prossimo.tipo
    val giorni = if (n == 1L) "1 giorno" else "$n giorni"
    if (giorno < DATA_DAL) return Targhetta(giorni, t.verso, 0.052f)
    val data = GIORNO_MESE.format(giorno).split(" ").joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }
    val inizio = "Oggi comincia l'${t.stagione}".replace("l'primavera", "la primavera")
    return Targhetta(data, if (n == 0L) inizio else "$giorni ${t.verso}", 0.043f)
}

@Composable
internal fun FronteBologna(carta: CartaBologna, periodo: Periodo, immagine: Bitmap, modifier: Modifier = Modifier) {
    val t = targhetta(carta.giorno, periodo)
    BoxWithConstraints(modifier.aspectRatio(2f / 3f)) {
        val w = maxWidth
        Image(remember(immagine) { immagine.asImageBitmap() }, "${carta.luogo}. ${carta.didascalia}",
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = w * 0.025f).width(w * 0.6f).aspectRatio(516f / 194f),
            contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.targhetta), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Scritta(t.sopra, w * 0.085f, Inchiostro)
                Scritta(t.sotto, w * t.altaSotto, OroScuro)
            }
        }
    }
}

/** L'immagine di una carta, o il motivo per cui non c'è. `null` = la si sta leggendo. */
@Composable
internal fun immagineDi(carta: CartaBologna?, larghezza: Int, tentativo: Int = 0): Result<Bitmap>? {
    val ctx = LocalContext.current
    var r by remember(carta?.percorso) { mutableStateOf<Result<Bitmap>?>(null) }
    LaunchedEffect(carta?.percorso, tentativo) {
        if (carta != null && r?.isSuccess != true) r = CarteBologna.immagine(ctx, carta, larghezza)
    }
    return r
}

/**
 * La carta grande, che si gira al tocco. Se [carta] è `null` non è ancora nata: resta il dorso.
 * Da che parte sta lo tiene chi chiama ([girata]); [titolo] sono le righe appena sotto la carta.
 */
@Composable
internal fun CartaGrande(
    giorno: LocalDate,
    periodo: Periodo,
    carta: CartaBologna?,
    scoperta: Boolean,
    tentativo: Int,
    girata: Boolean,
    onGira: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    invito: String = "✨ Tocca la carta per scoprirla",
    invitoGirata: String? = null,
    titolo: @Composable () -> Unit = {},
    onScopri: () -> Unit,
) {
    val immagine = immagineDi(carta, 1000, tentativo)
    val bmp = immagine?.getOrNull()
    val rot by animateFloatAsState(if (girata && bmp != null) 180f else 0f, tween(800), label = "giro")
    val battito = if (!girata && bmp != null) {
        rememberInfiniteTransition(label = "carta")
            .animateFloat(1f, 1.02f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "battito").value
    } else 1f
    Box(
        modifier
            .aspectRatio(2f / 3f)
            .scale(battito)
            .graphicsLayer { rotationY = rot; cameraDistance = 14f * density }
            .shadow(18.dp, FormaCarta)
            .clip(FormaCarta)
            .clickable(enabled = bmp != null) {
                if (!girata && !scoperta) onScopri()
                onGira(!girata)
            },
    ) {
        if (rot < 90f || bmp == null) {
            DorsoBologna(giorno, periodo, Modifier.fillMaxSize())
            if (carta != null && immagine == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Oro3)
        } else FronteBologna(carta!!, periodo, bmp, Modifier.fillMaxSize().graphicsLayer { rotationY = 180f })
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        titolo()
        val avviso = when {
            carta == null -> "La carta di oggi sta ancora nascendo: riprova fra poco"
            immagine?.isFailure == true -> "Non riesco a scaricare l'immagine: ${motivoRete(immagine.exceptionOrNull())}"
            bmp != null -> if (girata) invitoGirata else invito
            else -> null
        }
        if (avviso != null) Text(avviso, color = Oro3, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

internal fun motivoRete(e: Throwable?): String = when (e) {
    is java.net.UnknownHostException -> "nessuna connessione a internet"
    is java.net.SocketTimeoutException -> "il server non ha risposto in tempo"
    else -> e?.message ?: "errore sconosciuto"
}

/** La carta in piccolo, nell'album: il davanti se scoperta, altrimenti il dorso. */
@Composable
internal fun Miniatura(giorno: LocalDate, periodo: Periodo, carta: CartaBologna, scoperta: Boolean, onTocca: () -> Unit) {
    val bmp = if (scoperta) immagineDi(carta, 300)?.getOrNull() else null
    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(FormaCarta).background(Color(0x22FFFFFF)).clickable(onClick = onTocca)) {
        if (bmp != null) Image(remember(bmp) { bmp.asImageBitmap() }, carta.luogo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else DorsoBologna(giorno, periodo, Modifier.fillMaxSize())
    }
}
