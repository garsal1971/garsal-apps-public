package com.garsal.appsphere.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.garsal.appsphere.core.Palette
import com.garsal.appsphere.core.Pillola
import com.garsal.appsphere.core.RigaScorrevole
import com.garsal.appsphere.core.coloreDaHex
import com.garsal.appsphere.core.larghezzaPulsanti

/**
 * La **panoramica**, come la disegna `renderDashboard()` in `tasks.html`.
 *
 * Le sezioni sono le stesse cinque e nello stesso ordine — ⚠️ SCADUTI,
 * 🎯 OGGI, 📅 PROSSIMI, 🔄 A LIBERA RIPETIZIONE, 👁️ NON IN PANORAMICA — con
 * la stessa striscia colorata a sinistra, e la scheda porta le stesse cose:
 * segno del tipo, data e ora, etichette delle categorie a destra, titolo, e in
 * fondo i pulsanti che agiscono subito.
 *
 * Quali pulsanti compaiono è la regola del web, non una scelta di qui:
 * **Completa** sempre, **Fallisci** su tutto tranne i `free_repeat`, **Salta**
 * solo su `recurring`, `simple_recurring` e `multiple` — sono gli unici tipi
 * che hanno una prossima occorrenza a cui saltare, e su un `single`
 * `task_skip` chiederebbe di quanti giorni spostarlo. In vista restano
 * i pulsanti che entrano nella scheda (✅ Completa sempre); gli altri stanno nel menù ⋯, come sul web.
 *
 * Le file della scheda — segno e data, etichette, titolo, pulsanti —
 * stanno **ognuna su una riga sola** e non vanno a capo: coi caratteri di
 * sistema grandi quel che non entra si raggiunge scorrendo col dito
 * (`RigaScorrevole`). La scheda non ha comunque nessuna altezza fissa: cresce
 * col testo, semplicemente non si moltiplica in righe.
 */
@Composable
fun VistaPanoramica(
    stato: TasksState,
    onApri: (TsTask) -> Unit,
    onCompleta: (TsTask) -> Unit,
    onCompletaEClona: (TsTask) -> Unit,
    onFallisci: (TsTask) -> Unit,
    onSalta: (TsTask) -> Unit,
    onNascondi: (TsTask) -> Unit,
    onMostra: (TsTask) -> Unit,
    onEscalation: (TsTask) -> Unit,
    onFermaEscalation: (TsTask) -> Unit,
    onArchivia: (TsTask) -> Unit,
) {
    if (stato.panoramicaVuota) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Niente in panoramica.", color = Palette.muted)
        }
        return
    }

    // ▾ Gruppi richiudibili, gemelli di applicaGruppiChiusi() in tasks.html: si ricordano i
    // CHIUSI, su questo telefono, quindi un gruppo nuovo nasce aperto.
    val prefs = LocalContext.current.getSharedPreferences("tasks_panoramica", android.content.Context.MODE_PRIVATE)
    var gruppiChiusi by remember { mutableStateOf(prefs.getStringSet(GRUPPI_CHIUSI, null).orEmpty().toSet()) }
    val piega: (String) -> Unit = { chiave ->
        gruppiChiusi = if (chiave in gruppiChiusi) gruppiChiusi - chiave else gruppiChiusi + chiave
        prefs.edit().putStringSet(GRUPPI_CHIUSI, gruppiChiusi).apply()
    }

    val azioni = AzioniScheda(onApri, onCompleta, onCompletaEClona, onFallisci, onSalta, onNascondi, onMostra, onEscalation, onFermaEscalation, onArchivia, gruppiChiusi, piega)
    val larghezzaPulsanti = larghezzaPulsanti(listOf(COMPLETA, MOSTRA))

    LazyColumn(
        contentPadding = PaddingValues(10.dp, 6.dp, 10.dp, 88.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        sezione("scaduti", "⚠️ SCADUTI", stato.scaduti, Palette.danger, stato, azioni, larghezzaPulsanti, Modo.SCADUTO)
        sezione("oggi", "🎯 OGGI", stato.diOggi, Palette.primary, stato, azioni, larghezzaPulsanti)
        sezione("prossimi", "📅 PROSSIMI", stato.prossimi, Palette.warning, stato, azioni, larghezzaPulsanti)
        sezioneRaggruppata(
            chiave = "liberi",
            titolo = "🔄 A LIBERA RIPETIZIONE",
            gruppi = stato.liberiPerCategoria,
            colore = Palette.accent,
            stato = stato,
            azioni = azioni,
            larghezzaPulsanti = larghezzaPulsanti,
            quanti = stato.liberi.size,
            // Nessuna categoria configurata per la dashboard: la sezione resta
            // e lo dice, come nel web. Se sparisse, quei task non si
            // vedrebbero da nessun'altra parte — non hanno una data che li
            // porti in calendario.
            mostraSeVuota = stato.liberi.isNotEmpty(),
            seVuota = "Nessuna categoria configurata per la dashboard. " +
                "Si attiva da tasks.html → Categorie.",
        )
        // 🙈 NASCOSTI: gli scaduti tolti per qualche giorno, come nel web sta
        // subito prima di NON IN PANORAMICA.
        sezione("nascosti", "🙈 NASCOSTI", stato.scadutiNascosti, Palette.muted, stato, azioni, larghezzaPulsanti, Modo.NASCOSTO)
        sezioneRaggruppata(
            chiave = "fuori",
            titolo = "👁️ NON IN PANORAMICA",
            gruppi = stato.nascostiPerCategoria,
            colore = Palette.muted,
            stato = stato,
            azioni = azioni,
            larghezzaPulsanti = larghezzaPulsanti,
            // Il conteggio del web è quello dei task, non quello dei gruppi:
            // un task in due categorie compare due volte ma resta uno solo.
            quanti = stato.nascosti.size,
        )
    }
}

/** Le cose che si possono fare su una scheda, passate in blocco. */
private data class AzioniScheda(
    val apri: (TsTask) -> Unit,
    val completa: (TsTask) -> Unit,
    val completaEClona: (TsTask) -> Unit,
    val fallisci: (TsTask) -> Unit,
    val salta: (TsTask) -> Unit,
    val nascondi: (TsTask) -> Unit,
    val mostra: (TsTask) -> Unit,
    val escalation: (TsTask) -> Unit,
    val fermaEscalation: (TsTask) -> Unit,
    val archivia: (TsTask) -> Unit,
    val chiusi: Set<String>,
    val piega: (String) -> Unit,
)

/** In quale sezione sta la scheda: decide se offrire 🙈 Nascondi o 👁 Mostra. */
private enum class Modo { NORMALE, SCADUTO, NASCOSTO }

/**
 * Una sezione è **un solo `item`** della lista, non un'intestazione più tante
 * righe: la striscia colorata a sinistra deve correre senza interruzioni da
 * cima a fondo, e fra due `item` distinti si spezzerebbe alla prima spaziatura.
 * I task in panoramica sono qualche decina, quindi non c'è niente da
 * risparmiare tenendoli pigri.
 */
private fun LazyListScope.sezione(
    chiave: String,
    titolo: String,
    task: List<TsTask>,
    colore: Color,
    stato: TasksState,
    azioni: AzioniScheda,
    larghezzaPulsanti: Dp,
    modo: Modo = Modo.NORMALE,
) {
    if (task.isEmpty()) return
    item(key = "sezione-$titolo") {
        Sezione(titolo, task.size, colore, chiave in azioni.chiusi, { azioni.piega(chiave) }) {
            task.forEach { SchedaTask(it, stato, azioni, larghezzaPulsanti, modo) }
        }
    }
}

private fun LazyListScope.sezioneRaggruppata(
    chiave: String,
    titolo: String,
    gruppi: List<GruppoCategoria>,
    colore: Color,
    stato: TasksState,
    azioni: AzioniScheda,
    larghezzaPulsanti: Dp,
    quanti: Int = gruppi.sumOf { it.task.size },
    mostraSeVuota: Boolean = false,
    seVuota: String = "",
) {
    if (gruppi.isEmpty() && !mostraSeVuota) return
    item(key = "sezione-$titolo") {
        Sezione(titolo, quanti, colore, chiave in azioni.chiusi, { azioni.piega(chiave) }) {
            if (gruppi.isEmpty()) {
                Text(seVuota, color = Palette.muted, style = MaterialTheme.typography.bodyMedium)
            }
            gruppi.forEach { gruppo ->
                val chiaveGruppo = "$chiave:${gruppo.chiave}"
                val chiuso = chiaveGruppo in azioni.chiusi
                Text(
                    text = "${if (chiuso) "▸" else "▾"} ${gruppo.etichetta} (${gruppo.task.size})",
                    fontWeight = FontWeight.Bold,
                    color = coloreDaHex(gruppo.colore) ?: Palette.muted,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { azioni.piega(chiaveGruppo) }
                        .padding(top = 10.dp, bottom = 6.dp),
                )
                if (!chiuso) gruppo.task.forEach { SchedaTask(it, stato, azioni, larghezzaPulsanti) }
            }
        }
    }
}

/**
 * Il riquadro bianco con la striscia colorata a sinistra (`border-left: 4px`).
 *
 * La striscia è uno sfondo dietro la colonna, non un `Box` alto quanto le
 * schede: si stira da sé sull'altezza del contenuto, che coi caratteri grandi
 * è l'unica misura che non si può decidere prima.
 */
@Composable
private fun Sezione(
    titolo: String,
    quanti: Int,
    colore: Color,
    chiuso: Boolean,
    onPiega: () -> Unit,
    contenuto: @Composable () -> Unit,
) {
    val larghezzaStriscia = with(LocalDensity.current) { 4.dp.toPx() }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(Palette.cardBg)
            .border(1.dp, Palette.border, RoundedCornerShape(6.dp))
            .drawBehind { drawRect(colore, size = Size(larghezzaStriscia, size.height)) }
            .padding(start = 4.dp)
            .padding(12.dp),
    ) {
        Text(
            text = "${if (chiuso) "▸" else "▾"} $titolo ($quanti)",
            color = colore,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onPiega)
                .padding(top = 4.dp, bottom = if (chiuso) 4.dp else 8.dp),
        )
        if (!chiuso) contenuto()
    }
}

@Composable
private fun SchedaTask(
    task: TsTask,
    stato: TasksState,
    azioni: AzioniScheda,
    larghezzaPulsanti: Dp,
    modo: Modo = Modo.NORMALE,
) {
    // Le prime due categorie e poi «+N», come nel web: tre etichette lunghe
    // riempirebbero da sole tutta la riga.
    val categorie = task.categorie.mapNotNull { stato.categoriaDi(it) }
    val data = dataOraItaliana(task.dataDiRiferimento)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Palette.inputBg)
            .border(1.dp, Palette.border, RoundedCornerShape(6.dp))
            .clickable { azioni.apri(task) }
            .padding(10.dp),
    ) {
        // Data ed etichette su due righe distinte, non una riga sola scorrevole:
        // insieme, la prima categoria comincia dove la data finisce e con
        // l'ingrandimento alto è già fuori dallo schermo — cioè si dovrebbe
        // trascinare ogni scheda per sapere di che categoria è.
        RigaScorrevole(Arrangement.Start) {
            Text(
                text = "${TsTask.segnoTipo(task.tipo)}  ${data.ifEmpty { TsTask.etichettaTipo(task.tipo) }}",
                fontWeight = FontWeight.SemiBold,
                color = Palette.dark,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                softWrap = false,
            )
        }

        if (categorie.isNotEmpty()) {
            RigaScorrevole(Arrangement.spacedBy(6.dp), Modifier.padding(top = 6.dp)) {
                categorie.take(2).forEach { c ->
                    Etichetta(c.etichetta, coloreDaHex(c.colore) ?: Palette.accent)
                }
                if (categorie.size > 2) Etichetta("+${categorie.size - 2}", Palette.muted)
            }
        }

        RigaScorrevole(Arrangement.Start, Modifier.padding(top = 6.dp, bottom = 8.dp)) {
            Text(
                text = task.titolo,
                color = Palette.dark,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
            )
        }

        // Gemella di vociMenuTask() / pulsanteMenuTask() / adattaRigaAzioni() in tasks.html
        // (v19.36.1): ordine 🙈 Nascondi, ✅ Completa, Completa e clona, Fallisci, Salta, Escalation, Archivia.
        // In fila ci stanno quelli che entrano nella larghezza della scheda (misurati col testo vero,
        // quindi col fontScale), gli altri finiscono nel ⋯ partendo dalla coda: Nascondi è l'ultimo a
        // uscire e ✅ Completa resta sempre. Senza voci fuori, il ⋯ non c'è.
        val voci = buildList<Triple<String, Color, () -> Unit>> {
            if (modo == Modo.SCADUTO) add(Triple(NASCONDI, Color(0xFF6B7280), { azioni.nascondi(task) }))
            if (task.tipo != "workflow" && modo != Modo.NASCOSTO) {
                add(Triple(COMPLETA_CLONA, Color(0xFF0E7C66), { azioni.completaEClona(task) }))
                if (task.tipo != "free_repeat") add(Triple(FALLISCI, Color(0xFFE74C3C), { azioni.fallisci(task) }))
                if (task.tipo in TIPI_CON_SALTA) add(Triple(SALTA, Color(0xFF2563EB), { azioni.salta(task) }))
            }
            if (modo == Modo.SCADUTO) add(Triple(ESCALATION, Color(0xFFB91C1C), { azioni.escalation(task) }))
            add(Triple(ARCHIVIA, Color(0xFF6C5CE7), { azioni.archivia(task) }))
        }
        val misuratore = rememberTextMeasurer()
        val stilePillola = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
        val stileAltre = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Black)
        val densita = LocalDensity.current
        val larghezzeVoci = voci.map { (testo, _, _) ->
            with(densita) { misuratore.measure(testo, stilePillola).size.width.toDp() } + 28.dp
        }
        val larghezzaAltre = with(densita) { misuratore.measure("⋯", stileAltre).size.width.toDp() } + 36.dp
        val passo = 8.dp
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fisse = larghezzaPulsanti + if (modo == Modo.NASCOSTO) passo + larghezzaPulsanti else 0.dp
            // Quante voci (dall'inizio) stanno in fila: la più lunga fila che entra.
            var quante = 0
            for (k in voci.size downTo 0) {
                val totale = fisse + larghezzeVoci.take(k).fold(0.dp) { t, l -> t + passo + l } +
                    (if (k < voci.size) passo + larghezzaAltre else 0.dp)
                if (totale <= maxWidth) { quante = k; break }
            }
            val inFila = voci.take(quante).zip(larghezzeVoci.take(quante))
            val fuori = voci.drop(quante)
            Row(horizontalArrangement = Arrangement.spacedBy(passo), verticalAlignment = Alignment.CenterVertically) {
                inFila.filter { it.first.first == NASCONDI }.forEach { (v, l) -> Pillola(v.first, v.second, l) { v.third() } }
                Pillola(COMPLETA, Palette.success, larghezzaPulsanti) { azioni.completa(task) }
                if (modo == Modo.NASCOSTO) {
                    Pillola(MOSTRA, Palette.muted, larghezzaPulsanti) { azioni.mostra(task) }
                }
                inFila.filter { it.first.first != NASCONDI }.forEach { (v, l) -> Pillola(v.first, v.second, l) { v.third() } }
                if (fuori.isNotEmpty()) {
                    var aperto by remember { mutableStateOf(false) }
                    Box {
                        Text(
                            text = "⋯",
                            color = Palette.dark,
                            fontWeight = FontWeight.Black,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFFE5E7EB))
                                .clickable { aperto = true }
                                .semantics { contentDescription = "Altre azioni" }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                        DropdownMenu(expanded = aperto, onDismissRequest = { aperto = false }) {
                            fuori.forEach { (testo, colore, azione) ->
                                DropdownMenuItem(
                                    text = { Text(testo, color = colore, fontWeight = FontWeight.SemiBold) },
                                    onClick = { aperto = false; azione() },
                                )
                            }
                        }
                    }
                }
            }
        }

        stato.escalation[task.id]?.let { e ->
            // Gemella di rigaEscalation() in tasks.html: fino a quando e quante ne restano,
            // e la ✕ per fermarla.
            Text(
                text = "🚨 Escalation fino al ${istanteLocale(e.fino)} · ${e.rimaste} " +
                    (if (e.rimaste == 1) "rimasta" else "rimaste") + "   ✕ Ferma",
                color = Palette.danger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp).clickable { azioni.fermaEscalation(task) },
            )
        }

        if (modo == Modo.NASCOSTO) {
            Text(
                text = "🙈 Nascosto fino al ${dataItaliana(task.nascostoFino)}",
                color = Palette.muted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Gli unici tipi su cui il web offre **Salta**: hanno una prossima occorrenza. */
private val TIPI_CON_SALTA = setOf("recurring", "simple_recurring", "multiple")

private const val GRUPPI_CHIUSI = "gruppi_chiusi"
private const val COMPLETA = "✅ Completa"
private const val COMPLETA_CLONA = "✅📋 Completa e clona"
private const val FALLISCI = "❌ Fallisci"
private const val SALTA = "⏭ Salta"
private const val NASCONDI = "🙈 Nascondi"
private const val ARCHIVIA = "📦 Archivia"
private const val MOSTRA = "👁 Mostra"

/**
 * `fino` è un istante vero (timestamptz), non un orario «già locale» come le date dei task:
 * si porta all'ora del telefono invece di tagliare la stringa.
 */
private fun istanteLocale(iso: String): String = runCatching {
    java.time.OffsetDateTime.parse(iso.replace(' ', 'T'))
        .atZoneSameInstant(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
}.getOrDefault(iso)
private const val ESCALATION = "🚨 Escalation"

@Composable
private fun Etichetta(testo: String, colore: Color) {
    Text(
        text = testo,
        color = Palette.light,
        fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colore)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
