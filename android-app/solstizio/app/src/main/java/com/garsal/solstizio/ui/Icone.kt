package com.garsal.solstizio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* Le icone della barra, a tratto d'oro come le cornici delle carte. Disegnate su una tela 24 × 24. */

/** Cresce coi caratteri di sistema, fino a una volta e mezza: accanto al titolo ingrandito sembrerebbe piccola. */
@Composable
internal fun PulsanteIcona(etichetta: String, onTocca: () -> Unit, disegno: DrawScope.() -> Unit) {
    val lato = 30.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Box(Modifier.clip(CircleShape).clickable(onClickLabel = etichetta, role = Role.Button, onClick = onTocca).padding(9.dp)) {
        Canvas(Modifier.size(lato), etichetta) { disegno() }
    }
}

private fun DrawScope.tratto(spesso: Float = 1.4f) =
    Stroke(size.width / 24f * spesso, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.p(x: Float, y: Float) = Offset(size.width / 24f * x, size.height / 24f * y)

/** Le mie carte: due carte a ventaglio, con una stella su quella davanti. */
internal fun DrawScope.iconaCarte() {
    val u = size.width / 24f
    val carta = Size(11.5f * u, 17f * u)
    val tondo = CornerRadius(2f * u)
    rotate(-14f, p(12f, 24f)) { drawRoundRect(Oro2, p(5f, 3.2f), carta, tondo, tratto()) }
    rotate(12f, p(12f, 24f)) {
        // La carta davanti copre quella dietro.
        drawRoundRect(Color(0xFF0B1D3A), p(6.5f, 3.6f), carta, tondo)
        drawRoundRect(Oro3, p(6.5f, 3.6f), carta, tondo, tratto())
        val c = p(12.25f, 12.1f)
        val stella = Path()
        for (i in 0 until 8) {
            val r = (if (i % 2 == 0) 4.2f else 1.3f) * u
            val a = i * PI.toFloat() / 4f - PI.toFloat() / 2f
            val q = Offset(c.x + r * cos(a), c.y + r * sin(a))
            if (i == 0) stella.moveTo(q.x, q.y) else stella.lineTo(q.x, q.y)
        }
        stella.close()
        drawPath(stella, Oro3)
    }
}

/** Le impostazioni: un ingranaggio sottile con un fiore al centro. */
internal fun DrawScope.iconaIngranaggio() {
    val u = size.width / 24f
    val c = p(12f, 12f)
    fun a(gradi: Float, r: Float): Offset {
        val x = gradi * PI.toFloat() / 180f
        return Offset(c.x + r * u * cos(x), c.y + r * u * sin(x))
    }
    val ruota = Path()
    for (i in 0 until 8) {
        val g = i * 45f - 90f
        val punti = listOf(a(g - 13f, 8.4f), a(g - 9f, 11f), a(g + 9f, 11f), a(g + 13f, 8.4f))
        punti.forEachIndexed { n, q -> if (i == 0 && n == 0) ruota.moveTo(q.x, q.y) else ruota.lineTo(q.x, q.y) }
    }
    ruota.close()
    drawPath(ruota, Oro3, style = tratto())
    for (i in 0 until 6) rotate(i * 60f, c) {
        drawOval(Oro3, Offset(c.x - 1.35f * u, c.y - 5.4f * u), Size(2.7f * u, 3.9f * u), style = tratto(1.1f))
    }
    drawCircle(Oro3, 1.1f * u, c)
}

/** Chiude l'album. */
internal fun DrawScope.iconaChiudi() {
    val s = size.width / 24f * 1.8f
    drawLine(Oro3, p(6f, 6f), p(18f, 18f), s, StrokeCap.Round)
    drawLine(Oro3, p(18f, 6f), p(6f, 18f), s, StrokeCap.Round)
}
