package com.garsal.solstizio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.garsal.solstizio.Tema
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * Lo stile TAROCCHI / ART NOUVEAU (dalla v1.0.4), per le sole carte nuove: le
 * carte pescate prima restano nello stile classico (DisegniClassici.kt).
 *
 * Ogni carta è una finestra ad arco acuto con cornice d'oro e fregi agli angoli;
 * dentro, una scena a campiture piene con un simbolo grande al centro, ripassata
 * da filetti dorati. Tutto su Canvas, niente file. ⚠️ Il caso è seminato con la
 * DATA: la carta di un giorno è sempre la stessa.
 */

private val Inchiostro = Color(0xFF0E0A1F)
private val Filo = Oro2.copy(alpha = 0.85f)

@Composable
fun IllustrazioneTarocchi(tema: Tema, giorno: LocalDate, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = Random(giorno.toEpochDay() * 131 + tema.ordinal * 7 + 3)
        val arco = arco()
        cornice(tema)
        clipPath(arco) {
            when (tema) {
                Tema.SOLE -> scenaSole(r)
                Tema.STELLE -> scenaStelle(r)
                Tema.MARE -> scenaMare(r)
                Tema.LUNA -> scenaLuna(r)
                Tema.MONTAGNA -> scenaMontagna(r)
                Tema.BOSCO -> scenaBosco(r)
                Tema.AURORA -> scenaAurora(r)
            }
        }
        filetti(arco)
    }
}

// ── la cornice ───────────────────────────────────────────────────────────

private fun Random.tra(a: Float, b: Float) = a + nextFloat() * (b - a)

private fun DrawScope.u() = size.minDimension

/** La finestra ad arco acuto, il riquadro della scena. */
private fun DrawScope.arco(rientro: Float = 0f): Path {
    val w = size.width
    val h = size.height
    val m = u() * 0.085f + rientro
    val x0 = m
    val x1 = w - m
    val cx = w / 2
    val imposta = h * 0.40f
    val chiave = m + u() * 0.02f
    return Path().apply {
        moveTo(x0, h - m)
        lineTo(x0, imposta)
        cubicTo(x0, imposta - (imposta - chiave) * 0.62f, cx - (cx - x0) * 0.38f, chiave + (imposta - chiave) * 0.08f, cx, chiave)
        cubicTo(cx + (x1 - cx) * 0.38f, chiave + (imposta - chiave) * 0.08f, x1, imposta - (imposta - chiave) * 0.62f, x1, imposta)
        lineTo(x1, h - m)
        close()
    }
}

/** Il fondo attorno all'arco: scuro, con un velo di trama e i fregi agli angoli. */
private fun DrawScope.cornice(tema: Tema) {
    val w = size.width
    val h = size.height
    val fondo = when (tema) {
        Tema.SOLE, Tema.MONTAGNA -> Color(0xFF2A1406)
        Tema.MARE -> Color(0xFF061A2A)
        Tema.BOSCO -> Color(0xFF0A1C10)
        Tema.AURORA -> Color(0xFF071A1E)
        else -> Color(0xFF120A2A)
    }
    drawRect(fondo)
    // trama: piccoli rombi d'oro sparsi, come una carta da parati
    val passo = u() / 11
    var y = passo / 2
    var riga = 0
    while (y < h) {
        var x = if (riga % 2 == 0) passo / 2 else passo
        while (x < w) {
            val s = passo * 0.09f
            drawPath(Path().apply {
                moveTo(x, y - s); lineTo(x + s, y); lineTo(x, y + s); lineTo(x - s, y); close()
            }, Oro2.copy(alpha = 0.35f))
            x += passo
        }
        y += passo / 2
        riga++
    }
    // doppio bordo esterno
    val b = u() * 0.025f
    drawRect(Oro2, Offset(b, b), Size(w - 2 * b, h - 2 * b), style = Stroke(2.2f * density))
    drawRect(Oro1, Offset(b * 1.9f, b * 1.9f), Size(w - 3.8f * b, h - 3.8f * b), style = Stroke(1f * density))
    // i fregi negli angoli alti (sopra le spalle dell'arco) e in quelli bassi
    val f = u() * 0.075f
    fregio(Offset(f * 1.25f, f * 1.25f), f)
    fregio(Offset(w - f * 1.25f, f * 1.25f), f)
    fregio(Offset(f * 1.25f, h - f * 1.25f), f * 0.7f)
    fregio(Offset(w - f * 1.25f, h - f * 1.25f), f * 0.7f)
}

/** Un fiore art nouveau: otto petali a goccia attorno a un bottone. */
private fun DrawScope.fregio(c: Offset, rr: Float) {
    for (i in 0 until 8) {
        val a = 2 * PI * i / 8
        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
        val perp = Offset(-dir.y, dir.x)
        val punta = c + dir * rr
        val base = c + dir * (rr * 0.25f)
        val petalo = Path().apply {
            moveTo(base.x, base.y)
            quadraticTo(base.x + (dir.x * 0.4f + perp.x * 0.35f) * rr, base.y + (dir.y * 0.4f + perp.y * 0.35f) * rr, punta.x, punta.y)
            quadraticTo(base.x + (dir.x * 0.4f - perp.x * 0.35f) * rr, base.y + (dir.y * 0.4f - perp.y * 0.35f) * rr, base.x, base.y)
            close()
        }
        drawPath(petalo, if (i % 2 == 0) Oro2 else Oro1)
    }
    drawCircle(Oro3, rr * 0.24f, c)
    drawCircle(Oro1, rr * 0.24f, c, style = Stroke(1f * density))
}

/** I filetti d'oro sopra la scena: il contorno dell'arco, doppio. */
private fun DrawScope.filetti(arco: Path) {
    drawPath(arco, Oro1, style = Stroke(5f * density, join = StrokeJoin.Round))
    drawPath(arco, Oro3, style = Stroke(2.2f * density, join = StrokeJoin.Round))
    drawPath(arco(u() * 0.022f), Oro2.copy(alpha = 0.7f), style = Stroke(1f * density, join = StrokeJoin.Round))
}

// ── attrezzi ────────────────────────────────────────────────────────────

/** Cielo a FASCE nette, dall'alto in basso: è il segno dello stile. */
private fun DrawScope.fasce(colori: List<Color>, fino: Float = size.height) {
    val alto = fino / colori.size
    for ((i, c) in colori.withIndex()) drawRect(c, Offset(0f, i * alto), Size(size.width, alto + 1f))
}

/** Raggiera a spicchi alterni dietro a un simbolo, come nei tarocchi. */
private fun DrawScope.raggiera(c: Offset, n: Int, a: Color, b: Color, giro: Float = 0f) {
    val lungo = u() * 1.5f
    for (i in 0 until n) {
        val a0 = 2 * PI * i / n + giro
        val a1 = 2 * PI * (i + 1) / n + giro
        drawPath(Path().apply {
            moveTo(c.x, c.y)
            lineTo(c.x + cos(a0).toFloat() * lungo, c.y + sin(a0).toFloat() * lungo)
            lineTo(c.x + cos(a1).toFloat() * lungo, c.y + sin(a1).toFloat() * lungo)
            close()
        }, if (i % 2 == 0) a else b)
    }
}

/** Una stella a [punte] punte. */
private fun stella(c: Offset, fuori: Float, dentro: Float, punte: Int = 8, giro: Float = -PI.toFloat() / 2) = Path().apply {
    for (i in 0 until punte * 2) {
        val rr = if (i % 2 == 0) fuori else dentro
        val a = giro + PI.toFloat() * i / punte
        val p = Offset(c.x + cos(a) * rr, c.y + sin(a) * rr)
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

/** Un profilo di colline morbide che parte da [base] e chiude in basso. */
private fun DrawScope.colle(r: Random, base: Float, ampiezza: Float, onde: Float): Path {
    val w = size.width
    val h = size.height
    val fase = r.tra(0f, 6.28f)
    return Path().apply {
        moveTo(0f, h)
        var x = 0f
        lineTo(0f, base - sin(fase) * ampiezza)
        while (x <= w) {
            lineTo(x, base - sin(x / w * onde * 2 * PI.toFloat() + fase) * ampiezza)
            x += w / 48
        }
        lineTo(w, h); close()
    }
}

private fun DrawScope.pieno(p: Path, c: Color, filo: Boolean = true) {
    drawPath(p, c)
    if (filo) drawPath(p, Filo, style = Stroke(1.3f * density, join = StrokeJoin.Round))
}

private fun DrawScope.stellineSparse(r: Random, n: Int, fino: Float) {
    repeat(n) {
        val p = Offset(r.nextFloat() * size.width, r.nextFloat() * fino)
        val s = r.tra(1.5f, 4f) * density
        if (r.nextInt(4) == 0) drawPath(stella(p, s * 1.6f, s * 0.4f, 4), Oro3)
        else drawCircle(Color.White.copy(alpha = r.tra(0.5f, 1f)), s * 0.4f, p)
    }
}

// ── le scene ────────────────────────────────────────────────────────────

private fun DrawScope.scenaSole(r: Random) {
    val w = size.width
    val h = size.height
    val palette = listOf(
        listOf(Color(0xFFFFB300), Color(0xFFFFCA28)),
        listOf(Color(0xFFFF8F00), Color(0xFFFFB74D)),
        listOf(Color(0xFFE65100), Color(0xFFFF9800)),
    )[r.nextInt(3)]
    val c = Offset(w / 2, h * r.tra(0.38f, 0.44f))
    val rag = u() * 0.17f
    raggiera(c, 24, palette[0], palette[1], r.tra(0f, 0.3f))
    // anelli concentrici dietro al disco
    drawCircle(Color(0xFFFFE082), rag * 1.9f, c)
    drawCircle(Oro2, rag * 1.9f, c, style = Stroke(1.3f * density))
    // raggi a fiamma, alternati dritti e ondulati
    for (i in 0 until 16) {
        val a = 2 * PI.toFloat() * i / 16
        val d = Offset(cos(a), sin(a))
        val pp = Offset(-d.y, d.x)
        val base = c + d * (rag * 1.05f)
        val lungo = if (i % 2 == 0) 1.75f else 1.45f
        val punta = c + d * (rag * lungo)
        val larg = rag * 0.16f
        val fiamma = Path().apply {
            moveTo(base.x + pp.x * larg, base.y + pp.y * larg)
            if (i % 2 == 0) {
                lineTo(punta.x, punta.y)
            } else {
                val m = c + d * (rag * 1.25f)
                quadraticTo(m.x - pp.x * larg * 1.6f, m.y - pp.y * larg * 1.6f, punta.x, punta.y)
            }
            lineTo(base.x - pp.x * larg, base.y - pp.y * larg)
            close()
        }
        pieno(fiamma, if (i % 2 == 0) Color(0xFFFF8F00) else Color(0xFFFFC107))
    }
    // il disco col volto
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF59D), Color(0xFFFFD54F), Color(0xFFFFA000)), c, rag), rag, c)
    drawCircle(Oro1, rag, c, style = Stroke(2f * density))
    val occhio = rag * 0.3f
    val linea = Stroke(rag * 0.06f, cap = StrokeCap.Round)
    for (s in listOf(-1f, 1f)) {
        val o = Offset(c.x + s * occhio, c.y - rag * 0.12f)
        drawArc(Oro1, 200f, 140f, false, Offset(o.x - rag * 0.15f, o.y - rag * 0.1f), Size(rag * 0.3f, rag * 0.2f), style = linea)
        drawCircle(Color(0x55FF7043), rag * 0.13f, Offset(c.x + s * rag * 0.48f, c.y + rag * 0.22f))
    }
    drawArc(Oro1, 20f, 140f, false, Offset(c.x - rag * 0.3f, c.y + rag * 0.05f), Size(rag * 0.6f, rag * 0.4f), style = linea)
    // il muretto e i girasoli, come nella carta del Sole
    val muro = h * 0.8f
    pieno(Path().apply { addRect(Rect(0f, muro, w, h)) }, Color(0xFFB0643A))
    val mattone = w / 9
    var x = 0f
    while (x < w) {
        drawLine(Color(0xFF7A3E1E), Offset(x, muro), Offset(x, h), strokeWidth = 1.2f * density); x += mattone
    }
    drawLine(Color(0xFF7A3E1E), Offset(0f, muro + (h - muro) / 2), Offset(w, muro + (h - muro) / 2), strokeWidth = 1.2f * density)
    for (k in 0 until 3) {
        val gx = w * (0.22f + k * 0.28f) + r.tra(-1f, 1f) * w * 0.03f
        val gy = muro - u() * r.tra(0.05f, 0.1f)
        drawLine(Color(0xFF33691E), Offset(gx, gy), Offset(gx, muro), strokeWidth = 2.5f * density)
        val gr = u() * 0.045f
        for (i in 0 until 12) {
            val a = 2 * PI.toFloat() * i / 12
            drawOval(Color(0xFFFFC107), Offset(gx + cos(a) * gr * 0.9f - gr * 0.35f, gy + sin(a) * gr * 0.9f - gr * 0.35f), Size(gr * 0.7f, gr * 0.7f))
        }
        drawCircle(Color(0xFF5D4037), gr * 0.6f, Offset(gx, gy))
    }
}

private fun DrawScope.scenaStelle(r: Random) {
    val w = size.width
    val h = size.height
    fasce(listOf(Color(0xFF0D0A2B), Color(0xFF16124A), Color(0xFF221B66), Color(0xFF2E2580)), h * 0.78f)
    stellineSparse(r, 50, h * 0.7f)
    // la grande stella, con alone e raggiera sottile
    val c = Offset(w / 2, h * 0.36f)
    val s = u() * 0.2f
    drawCircle(Brush.radialGradient(listOf(Color(0x66FFF59D), Color.Transparent), c, s * 2f), s * 2f, c)
    pieno(stella(c, s, s * 0.42f, 8), Oro3)
    drawPath(stella(c, s * 0.62f, s * 0.26f, 8, -PI.toFloat() / 2 + PI.toFloat() / 8), Color(0xFFFFF8E1))
    // le sette piccole attorno
    for (i in 0 until 7) {
        val a = PI.toFloat() * (1.05f + i * 0.15f)
        val p = Offset(c.x + cos(a) * s * 2.15f, c.y + sin(a) * s * 1.6f + s * 0.25f)
        val sp = s * r.tra(0.22f, 0.32f)
        pieno(stella(p, sp, sp * 0.4f, 8), if (i % 2 == 0) Color(0xFFFFF59D) else Color.White)
    }
    // colline e lo specchio d'acqua
    pieno(colle(r, h * 0.76f, h * 0.03f, 1.3f), Color(0xFF1B3A2F))
    val lago = Path().apply { addOval(Rect(w * 0.18f, h * 0.83f, w * 0.82f, h * 0.97f)) }
    pieno(lago, Color(0xFF1E5A8C))
    for (k in 0 until 3) {
        val y = h * (0.865f + k * 0.03f)
        drawLine(Color(0x88B3E5FC), Offset(w * (0.3f + k * 0.04f), y), Offset(w * (0.7f - k * 0.04f), y), strokeWidth = 1.4f * density, cap = StrokeCap.Round)
    }
    drawPath(stella(Offset(w / 2, h * 0.9f), s * 0.25f, s * 0.1f, 8), Color(0x99FFF59D))
}

private fun DrawScope.scenaMare(r: Random) {
    val w = size.width
    val h = size.height
    val tramonto = r.nextBoolean()
    val cielo = if (tramonto) listOf(Color(0xFF4A148C), Color(0xFF8E24AA), Color(0xFFE64A19), Color(0xFFFF8F00), Color(0xFFFFCA28))
    else listOf(Color(0xFF0D47A1), Color(0xFF1976D2), Color(0xFF42A5F5), Color(0xFF90CAF9), Color(0xFFE3F2FD))
    val orizzonte = h * 0.55f
    fasce(cielo, orizzonte)
    // il disco a strisce che tramonta (o sorge) sull'orizzonte
    val c = Offset(w * r.tra(0.4f, 0.6f), orizzonte)
    val sr = u() * 0.2f
    clipPath(Path().apply { addRect(Rect(0f, 0f, w, orizzonte)) }) {
        drawCircle(if (tramonto) Color(0xFFFFE082) else Color(0xFFFFF59D), sr, c)
        for (k in 1..3) {
            val y = c.y - sr * 0.22f * k
            drawLine(cielo[cielo.size - 1 - k % cielo.size], Offset(c.x - sr, y), Offset(c.x + sr, y), strokeWidth = sr * 0.07f * k)
        }
        drawCircle(Oro1, sr, c, style = Stroke(1.5f * density))
    }
    drawRect(Color(0xFF0B3C6E), Offset(0f, orizzonte), Size(w, h - orizzonte))
    // le onde a ricciolo, file su file, più grandi verso chi guarda
    val toni = listOf(Color(0xFF0E4D8A), Color(0xFF1565C0), Color(0xFF1E6FB8), Color(0xFF2A82C9), Color(0xFF3A93D6))
    for (fila in 0 until 5) {
        val base = orizzonte + (h - orizzonte) * (0.12f + fila * 0.21f)
        val raggio = u() * (0.035f + fila * 0.018f)
        val fase = r.tra(0f, raggio * 2)
        val p = Path().apply {
            moveTo(0f, h)
            lineTo(-fase, base)
            var x = -fase
            while (x < w + raggio * 2) {
                // la cresta: un mezzo cerchio, poi il ricciolo che rientra
                arcTo(Rect(Offset(x + raggio, base), raggio), 180f, 180f, false)
                x += raggio * 2
            }
            lineTo(w, h); close()
        }
        pieno(p, toni[fila])
        // la schiuma: archetti bianchi dentro ogni cresta
        var x = -fase + raggio
        while (x < w + raggio) {
            drawArc(Color(0xCCFFFFFF), 200f, 120f, false, Offset(x - raggio * 0.55f, base - raggio * 0.55f), Size(raggio * 1.1f, raggio * 1.1f), style = Stroke(1.3f * density, cap = StrokeCap.Round))
            x += raggio * 2
        }
    }
    // gabbiani a V
    repeat(2 + r.nextInt(3)) {
        val g = Offset(w * r.tra(0.15f, 0.85f), orizzonte * r.tra(0.2f, 0.6f))
        val s = r.tra(7f, 12f) * density
        drawPath(Path().apply {
            moveTo(g.x - s, g.y); quadraticTo(g.x - s / 2, g.y - s * 0.7f, g.x, g.y)
            quadraticTo(g.x + s / 2, g.y - s * 0.7f, g.x + s, g.y)
        }, Inchiostro, style = Stroke(1.8f * density, cap = StrokeCap.Round))
    }
}

private fun DrawScope.scenaLuna(r: Random) {
    val w = size.width
    val h = size.height
    fasce(listOf(Color(0xFF0B0D2E), Color(0xFF141A45), Color(0xFF1F275C), Color(0xFF2A3473), Color(0xFF34408A)), h * 0.8f)
    stellineSparse(r, 35, h * 0.6f)
    val c = Offset(w / 2, h * 0.38f)
    val mr = u() * 0.19f
    // raggiera di luce argentata
    raggiera(c, 32, Color(0x22E1F5FE), Color(0x00000000))
    drawCircle(Brush.radialGradient(listOf(Color(0x55E1F5FE), Color.Transparent), c, mr * 2.2f), mr * 2.2f, c)
    // la falce grande
    val disco = Path().apply { addOval(Rect(c, mr)) }
    val ombra = Path().apply { addOval(Rect(Offset(c.x + mr * 0.42f, c.y - mr * 0.12f), mr * 0.92f)) }
    val falce = Path.combine(PathOperation.Difference, disco, ombra)
    drawPath(falce, Color(0xFFFFF8E1))
    drawPath(falce, Oro2, style = Stroke(1.6f * density))
    // le fasi in fila sotto l'arco
    val fasi = 5
    for (i in 0 until fasi) {
        val p = Offset(w * (0.22f + i * 0.14f), h * 0.14f + (if (i == 2) -h * 0.02f else 0f))
        val pr = u() * 0.03f
        drawCircle(Color(0xFF1A1F4A), pr, p)
        val luce = Path().apply { addOval(Rect(p, pr)) }
        // falce, quasi metà, piena, quasi metà, falce
        val spost = pr * listOf(-0.6f, -1.1f, 0f, 1.1f, 0.6f)[i]
        val o = Path().apply { addOval(Rect(Offset(p.x + spost, p.y), pr)) }
        drawPath(if (i == 2) luce else Path.combine(PathOperation.Difference, luce, o), Color(0xFFFFF8E1))
        drawCircle(Oro2, pr, p, style = Stroke(1f * density))
    }
    // le due torri ai lati e il sentiero nell'acqua
    for (s in listOf(-1f, 1f)) {
        val tx = w / 2 + s * w * 0.3f
        val tw = w * 0.11f
        val top = h * 0.55f
        val torre = Path().apply {
            moveTo(tx - tw / 2, h); lineTo(tx - tw / 2, top); lineTo(tx, top - tw * 0.8f); lineTo(tx + tw / 2, top); lineTo(tx + tw / 2, h); close()
        }
        pieno(torre, Color(0xFF3A3F6B))
        drawRect(Color(0xFFFFE082), Offset(tx - tw * 0.12f, top + tw * 0.4f), Size(tw * 0.24f, tw * 0.4f))
    }
    pieno(colle(r, h * 0.8f, h * 0.02f, 1f), Color(0xFF1C3A4A))
    val via = Path().apply {
        moveTo(w * 0.47f, h * 0.8f); lineTo(w * 0.53f, h * 0.8f); lineTo(w * 0.7f, h); lineTo(w * 0.3f, h); close()
    }
    pieno(via, Color(0xFFC9B27A))
}

private fun DrawScope.scenaMontagna(r: Random) {
    val w = size.width
    val h = size.height
    val alba = r.nextBoolean()
    fasce(
        if (alba) listOf(Color(0xFF5C2A86), Color(0xFFB3478F), Color(0xFFF06A5C), Color(0xFFFFA65C), Color(0xFFFFD58A))
        else listOf(Color(0xFF1565C0), Color(0xFF1E88E5), Color(0xFF42A5F5), Color(0xFF80CBC4), Color(0xFFE0F2F1)),
        h * 0.7f,
    )
    // il sole fra le cime
    val c = Offset(w * 0.5f, h * 0.42f)
    val sr = u() * 0.13f
    raggiera(c, 20, Color(0x33FFF59D), Color(0x00000000))
    drawCircle(Color(0xFFFFE082), sr, c)
    drawCircle(Oro1, sr, c, style = Stroke(1.5f * density))
    // tre file di cime, dalla più lontana
    val toni = listOf(Color(0xFF6D6A9C), Color(0xFF4A4778), Color(0xFF2F2C57))
    for (fila in 0 until 3) {
        val base = h * (0.62f + fila * 0.12f)
        val n = 3 - (fila % 2)
        val p = Path().apply { moveTo(0f, h); lineTo(0f, base) }
        val neve = mutableListOf<Triple<Offset, Float, Float>>()
        for (i in 0 until n) {
            val x0 = w * i / n
            val x1 = w * (i + 1) / n
            val cx = (x0 + x1) / 2 + r.tra(-1f, 1f) * w * 0.05f
            val cima = base - h * r.tra(0.22f, 0.32f) * (1f - fila * 0.2f)
            p.lineTo(cx, cima)
            p.lineTo(x1, base)
            neve += Triple(Offset(cx, cima), (cx - x0), (x1 - cx))
        }
        p.lineTo(w, h); p.close()
        pieno(p, toni[fila])
        // la neve a zigzag sulle cime
        for ((cima, sx, dx) in neve) {
            val f = 0.3f
            val alt = (base - cima.y) * f
            val ns = Path().apply {
                moveTo(cima.x, cima.y)
                lineTo(cima.x + dx * f, cima.y + alt)
                lineTo(cima.x + dx * f * 0.45f, cima.y + alt * 0.75f)
                lineTo(cima.x, cima.y + alt * 1.05f)
                lineTo(cima.x - sx * f * 0.45f, cima.y + alt * 0.75f)
                lineTo(cima.x - sx * f, cima.y + alt)
                close()
            }
            pieno(ns, Color(0xFFF5F5F5))
        }
    }
    // abeti stilizzati in primo piano
    for (k in 0 until 6) {
        val x = w * (0.05f + k * 0.18f) + r.tra(-1f, 1f) * w * 0.02f
        val hh = u() * r.tra(0.1f, 0.16f)
        val base = h * 0.97f
        val p = Path().apply {
            moveTo(x, base - hh)
            lineTo(x + hh * 0.3f, base - hh * 0.45f); lineTo(x + hh * 0.15f, base - hh * 0.45f)
            lineTo(x + hh * 0.4f, base - hh * 0.05f); lineTo(x - hh * 0.4f, base - hh * 0.05f)
            lineTo(x - hh * 0.15f, base - hh * 0.45f); lineTo(x - hh * 0.3f, base - hh * 0.45f); close()
        }
        pieno(p, Color(0xFF1B4D3E))
    }
}

private fun DrawScope.scenaBosco(r: Random) {
    val w = size.width
    val h = size.height
    fasce(listOf(Color(0xFF0F2027), Color(0xFF173A3A), Color(0xFF22504A), Color(0xFF2F6B55), Color(0xFF3F8560)), h)
    // la luna piena dietro agli alberi
    val mc = Offset(w * r.tra(0.35f, 0.65f), h * 0.3f)
    val mr = u() * 0.14f
    drawCircle(Brush.radialGradient(listOf(Color(0x66FFF8E1), Color.Transparent), mc, mr * 2.4f), mr * 2.4f, mc)
    drawCircle(Color(0xFFFFF3C4), mr, mc)
    drawCircle(Oro2, mr, mc, style = Stroke(1.5f * density))
    // due file di alberi: chiome a goccia sopra tronchi sottili
    for (fila in 0 until 2) {
        val n = 5 - fila
        val tono = if (fila == 0) Color(0xFF1E5B47) else Color(0xFF0F3A2C)
        val tronco = if (fila == 0) Color(0xFF4E342E) else Color(0xFF3E2723)
        val base = h * (0.82f + fila * 0.1f)
        for (i in 0 until n) {
            val x = w * (i + 0.5f) / n + r.tra(-1f, 1f) * w * 0.04f
            val alto = u() * r.tra(0.28f, 0.4f) * (1f + fila * 0.15f)
            val larg = alto * 0.38f
            drawRect(tronco, Offset(x - larg * 0.08f, base - alto * 0.4f), Size(larg * 0.16f, alto * 0.4f + h * 0.1f))
            val top = base - alto
            val chioma = Path().apply {
                moveTo(x, top)
                cubicTo(x + larg * 1.1f, top + alto * 0.3f, x + larg * 0.9f, base - alto * 0.3f, x, base - alto * 0.3f)
                cubicTo(x - larg * 0.9f, base - alto * 0.3f, x - larg * 1.1f, top + alto * 0.3f, x, top)
                close()
            }
            pieno(chioma, tono)
            // le venature della chioma
            drawLine(Filo, Offset(x, top + alto * 0.12f), Offset(x, base - alto * 0.34f), strokeWidth = 1.1f * density)
            for (k in 1..3) {
                val y = top + alto * (0.12f + k * 0.12f)
                drawLine(Filo, Offset(x, y + alto * 0.06f), Offset(x + larg * 0.35f, y), strokeWidth = 1f * density)
                drawLine(Filo, Offset(x, y + alto * 0.06f), Offset(x - larg * 0.35f, y), strokeWidth = 1f * density)
            }
        }
    }
    pieno(colle(r, h * 0.95f, h * 0.015f, 1.5f), Color(0xFF0B2A1F))
    // le lucciole
    repeat(18 + r.nextInt(10)) {
        val p = Offset(r.nextFloat() * w, h * r.tra(0.45f, 0.95f))
        val s = r.tra(2f, 4f) * density
        drawCircle(Color(0x55FFF176), s * 2.5f, p)
        drawCircle(Color(0xFFFFF59D), s * 0.6f, p)
    }
}

private fun DrawScope.scenaAurora(r: Random) {
    val w = size.width
    val h = size.height
    fasce(listOf(Color(0xFF020C1B), Color(0xFF06182E), Color(0xFF0A2540), Color(0xFF0E3352)), h * 0.72f)
    stellineSparse(r, 45, h * 0.6f)
    // i veli dell'aurora: nastri ondulati che sfumano verso l'alto
    val colori = listOf(Color(0xFF00E676), Color(0xFF1DE9B6), Color(0xFFB388FF), Color(0xFF64FFDA))
    for (k in 0 until 4) {
        val c = colori[(k + r.nextInt(2)) % colori.size]
        val base = h * (0.3f + k * 0.07f)
        val alto = h * r.tra(0.18f, 0.28f)
        val fase = r.tra(0f, 6.28f)
        val onde = r.tra(1.2f, 2.2f)
        val sotto = mutableListOf<Offset>()
        var x = 0f
        while (x <= w) {
            sotto += Offset(x, base + sin(x / w * onde * 2 * PI.toFloat() + fase) * h * 0.06f)
            x += w / 40
        }
        val p = Path().apply {
            moveTo(sotto.first().x, sotto.first().y)
            for (q in sotto) lineTo(q.x, q.y)
            for (q in sotto.reversed()) lineTo(q.x, q.y - alto)
            close()
        }
        drawPath(p, Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.35f), c.copy(alpha = 0.75f)), base - alto, base + h * 0.06f))
        // le pieghe del velo: filamenti verticali
        for (q in sotto.filterIndexed { i, _ -> i % 3 == 0 }) {
            drawLine(
                Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.6f)), q.y - alto, q.y),
                Offset(q.x, q.y - alto), q, strokeWidth = 1.2f * density,
            )
        }
    }
    // i monti scuri e il lago che riflette
    val lago = h * 0.8f
    pieno(Path().apply {
        moveTo(0f, lago); lineTo(0f, h * 0.66f); lineTo(w * 0.2f, h * 0.58f); lineTo(w * 0.35f, h * 0.68f)
        lineTo(w * 0.55f, h * 0.55f); lineTo(w * 0.78f, h * 0.67f); lineTo(w, h * 0.6f); lineTo(w, lago); close()
    }, Color(0xFF071521))
    drawRect(Color(0xFF0A2238), Offset(0f, lago), Size(w, h - lago))
    for (k in 0 until 6) {
        val y = lago + (h - lago) * (0.12f + k * 0.15f)
        val l = w * r.tra(0.15f, 0.35f)
        val x = w * r.tra(0.2f, 0.8f)
        drawLine(colori[k % colori.size].copy(alpha = 0.5f), Offset(x - l / 2, y), Offset(x + l / 2, y), strokeWidth = 2f * density, cap = StrokeCap.Round)
    }
    drawLine(Filo, Offset(0f, lago), Offset(w, lago), strokeWidth = 1.2f * density)
}
