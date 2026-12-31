package com.garsal.pronuncia.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.garsal.pronuncia.Ciclo
import com.garsal.pronuncia.Consigli
import com.garsal.pronuncia.Domande
import com.garsal.pronuncia.Frase
import com.garsal.pronuncia.Frasi
import com.garsal.pronuncia.NessunaVoce
import com.garsal.pronuncia.Parlato
import com.garsal.pronuncia.Riascolto
import com.garsal.pronuncia.Risposta
import com.garsal.pronuncia.Servizi
import com.garsal.pronuncia.SessioneScaduta
import com.garsal.pronuncia.Storico
import com.garsal.pronuncia.Valutatore
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

private enum class Passo { FERMO, SUONA, ASCOLTA }

/**
 * 🗣️ Parlato libero (v1.40.0): una domanda, si risponde con parole proprie, e
 * Azure valuta pronuncia e scioltezza senza un testo da confrontare.
 *
 * ⚠️ Si giudica COME si è parlato, non cosa si è detto: grammatica e senso non
 * li guarda nessuno, e la pagina lo scrive.
 * ⚠️ Non fa sessione e non tocca Obiettivi. Il tentativo va nello storico — i
 * suoi suoni servono al profilo — con `tema = 'parlato'` e `fonte = 'esercizio'`:
 * il database ammette solo le due fonti di sempre.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParlatoLibero() {
    val ctx = LocalContext.current
    val prefs = Servizi.prefs
    val scope = rememberCoroutineScope()
    var livello by remember { mutableStateOf(prefs.livello) }
    var domanda by remember { mutableStateOf(Domande.aCaso(livello)) }
    var passo by remember { mutableStateOf(Passo.FERMO) }
    var risposta by remember { mutableStateOf<Risposta?>(null) }
    var voce by remember { mutableStateOf<ByteArray?>(null) }
    var nota by remember { mutableStateOf<String?>(null) }
    val basta = remember { AtomicBoolean(false) }
    val ciclo by Ciclo.stato.collectAsState()
    val libero = passo == Passo.FERMO && !ciclo.attivo

    fun esegui(p: Passo, blocco: suspend () -> Unit) {
        if (passo != Passo.FERMO) return
        passo = p
        nota = null
        scope.launch {
            try {
                blocco()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SessioneScaduta) {
                Servizi.connesso.value = false
            } catch (e: NessunaVoce) {
                nota = "Non ho sentito niente: riprova parlando dopo il bip."
            } catch (e: Exception) {
                nota = "⚠️ ${e.message ?: e.javaClass.simpleName}"
            }
            passo = Passo.FERMO
        }
    }

    fun cambia() { domanda = Domande.aCaso(livello, domanda.id); risposta = null; voce = null; nota = null }

    fun rispondi() = esegui(Passo.ASCOLTA) {
        risposta = null; voce = null
        basta.set(false)
        val r = Servizi.valutatore.libero(prefs.accento) { basta.get() }
        voce = Servizi.valutatore.ultimaVoce
        risposta = r
        Storico.registra(ctx, Frase(domanda.id, domanda.livello, Domande.TEMA, domanda.testo), r.esito, "esercizio")
    }

    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) rispondi() else nota = "Senza il permesso del microfono non posso ascoltarti."
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Tendina("Livello", livello, listOf(null) + Frasi.LIVELLI, { it ?: "Tutti" }) {
                if (libero) { livello = it; cambia() }
            }
            Nota("Rispondi in inglese con parole tue, fino a ${Valutatore.LIBERO_MAX_MS / 1000} secondi. Il voto riguarda pronuncia e scioltezza, non la grammatica né quello che dici. Non conta per Obiettivi.")
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TestoConTraduzione(Frase(domanda.id, domanda.livello, Domande.TEMA, domanda.testo))
            val largo = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            OutlinedButton(
                onClick = { esegui(Passo.SUONA) { Servizi.tts.pronuncia(domanda.testo, prefs.voce, prefs.accento) } },
                enabled = libero, modifier = largo,
            ) { Text("▶ Ascolta la domanda") }
            OutlinedButton(onClick = { cambia() }, enabled = libero, modifier = largo) { Text("⏭ Altra domanda") }
            Button(
                onClick = {
                    if (passo == Passo.ASCOLTA) basta.set(true)
                    else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) rispondi()
                    else permesso.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = libero || passo == Passo.ASCOLTA,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(
                    when (passo) {
                        Passo.ASCOLTA -> "✋ Ho finito"
                        Passo.SUONA -> "🔊 Sta parlando…"
                        Passo.FERMO -> "🎙 Rispondi"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (passo == Passo.ASCOLTA) Nota("Parla dopo il bip. Si ferma anche da solo dopo una pausa lunga, poi arriva il voto.")
            voce?.let { v ->
                OutlinedButton(onClick = { esegui(Passo.SUONA) { Riascolto.suona(v) } }, enabled = libero, modifier = largo) {
                    Text("▶ Riascoltami")
                }
            }
            nota?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            risposta?.let { r ->
                val e = r.esito
                Text(
                    "${uno(e.pronuncia)}/100",
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = colore(e.pronuncia),
                )
                if (r.corta) Nota("⚠️ Risposta molto corta: il voto dice poco. Prova con almeno una frase intera.")
                RigaPunteggio("Accuratezza", e.accuratezza)
                RigaPunteggio("Fluidità", e.fluidita)
                e.ritmo?.let { RigaPunteggio("Ritmo e intonazione", it) }
                Text("${r.parole} parole" + (r.alMinuto?.let { " · $it al minuto (in una conversazione inglese sono circa 120-150)" } ?: ""))
                Text("Ho sentito: «${e.riconosciuto}»", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    e.parole.forEach { ParolaChip(it) }
                }
                val suoni = remember(r) { Parlato.suoni(e) }
                if (suoni.isNotEmpty()) {
                    Text("Suoni da curare:", fontWeight = FontWeight.Bold)
                    suoni.forEach { s ->
                        Text(
                            "• /${s.fonema}/ ${uno(s.media)}" +
                                (if (s.esempi.isEmpty()) "" else " in ${s.esempi.joinToString(", ")}") +
                                (Consigli.per(s.fonema)?.let { "\n   💡 $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
