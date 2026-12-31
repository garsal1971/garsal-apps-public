package com.garsal.pronuncia

import com.microsoft.cognitiveservices.speech.CancellationDetails
import com.microsoft.cognitiveservices.speech.CancellationReason
import com.microsoft.cognitiveservices.speech.PronunciationAssessmentConfig
import com.microsoft.cognitiveservices.speech.PronunciationAssessmentGradingSystem
import com.microsoft.cognitiveservices.speech.PronunciationAssessmentGranularity
import com.microsoft.cognitiveservices.speech.PropertyId
import com.microsoft.cognitiveservices.speech.ResultReason
import com.microsoft.cognitiveservices.speech.SpeechConfig
import com.microsoft.cognitiveservices.speech.SpeechRecognizer
import com.microsoft.cognitiveservices.speech.audio.AudioConfig
import com.microsoft.cognitiveservices.speech.audio.AudioInputStream
import com.microsoft.cognitiveservices.speech.audio.AudioStreamFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

/** Una parola valutata. `errore` è il codice di Azure: None, Mispronunciation,
 *  Omission, Insertion (più altri che con questa configurazione non arrivano). */
data class Parola(val testo: String, val accuratezza: Double, val errore: String, val fonemi: List<Pair<String, Double>>)

data class Esito(
    val riconosciuto: String,
    val pronuncia: Double,
    val accuratezza: Double,
    val fluidita: Double,
    val completezza: Double,
    val parole: List<Parola>,
    /** Ritmo e intonazione (`ProsodyScore`); `null` = non chiesto o non
     *  restituito — per Microsoft c'è solo in inglese americano. */
    val ritmo: Double? = null,
) {
    /** Le parole peggiori fra quelle dette: un'omissione non si «ripronuncia
     *  meglio», si dice e basta, ma resta la cosa da far ripetere. Le inserite
     *  no — non sono nella frase. */
    fun peggiori(n: Int = 2): List<Parola> = parole
        .filter { it.errore != "Insertion" && (it.errore != "None" || it.accuratezza < 80) }
        .sortedBy { if (it.errore == "Omission") -1.0 else it.accuratezza }
        .take(n)
}

/** Nessuna voce sentita entro il silenzio iniziale: non è un tentativo fallito,
 *  è un tentativo che non c'è stato — dalla fase 3 non conterà fra i tre. */
class NessunaVoce : Exception("Non ho sentito niente: riprova parlando dopo il tocco.")

/**
 * Pronunciation Assessment di Azure su una frase, nell'accento scelto (en-GB o en-US): un riconoscimento solo, con
 * l'audio passato da [Ascolto] — che lo manda solo dall'inizio della voce a
 * poco dopo la fine, per non pagare i silenzi.
 *
 * ⚠️ `EnableMiscue = true`: le parole saltate tornano come `Omission` e quelle in
 * più come `Insertion`. Senza, una frase detta a metà prenderebbe un'accuratezza
 * alta sulle sole parole dette.
 *
 * ⚠️ I punteggi per parola si leggono dal **JSON** della risposta e non dalle
 * classi dell'SDK: lì ci sono anche i fonemi, ed è la stessa forma che restituisce
 * il servizio REST — un formato solo da conoscere.
 */
class Valutatore(private val azure: AzureToken) {

    /** La voce dell'ultimo tentativo, per «Riascoltami». Solo in memoria:
     *  il tentativo dopo la sostituisce, e non si salva da nessuna parte. */
    @Volatile var ultimaVoce: ByteArray? = null
        private set

    /** [ritmo] chiede ad Azure anche ritmo e intonazione (vedi `Giudizio`). */
    /** [comandi]: la voce si confronta anche coi comandi registrati
     *  (`ComandiVoce`: v1.30.0 registrazioni, dalla v1.38.0 Vosk). Solo a mani libere: nell'esercizio non ci sono comandi. */
    suspend fun valuta(riferimento: String, accento: Accento, ritmo: Boolean, comandi: Boolean = false): Esito = withContext(Dispatchers.IO) {
        // Il token prima della voce: se va rinnovato, il ritardo cade qui
        // e non mentre si sta parlando.
        val t = azure.prendi()
        // Il bip dice «parla adesso» (v1.18.0). ⚠️ Suona PRIMA di aprire il
        // microfono: aperto prima, il bip finirebbe nella registrazione e il
        // rilevatore lo prenderebbe per l'inizio della voce.
        Bip.suona(Servizi.tts.comunicazione)
        Ascolto(Servizi.tts.comunicazione).use { mic ->
            // ⚠️ Un silenzio intero non apre nemmeno il riconoscimento: è il
            // punto di Ascolto, che i secondi di Azure li conta sull'audio inviato.
            ultimaVoce = null
            val inizio = mic.aspettaVoce() ?: throw NessunaVoce()
            // ⚠️ v1.34.0: la voce va ad Azure MENTRE arriva, anche con dei
            // comandi registrati, e il confronto coi comandi si fa a voce
            // finita, mentre Azure sta già valutando. Dalla v1.30.0 alla
            // v1.33.2 si teneva tutta sul telefono e partiva solo dopo il
            // confronto: mezzo secondo in più su ogni voto. Il prezzo: anche
            // un comando consuma i suoi secondi di Azure.
            SpeechConfig.fromAuthorizationToken(t.valore, t.regione).use { cfg ->
                cfg.speechRecognitionLanguage = accento.lingua
                // L'audio arriva già dall'inizio della voce: tre secondi di
                // silenzio iniziale sono una rete, non un'attesa.
                cfg.setProperty(PropertyId.SpeechServiceConnection_InitialSilenceTimeoutMs, "3000")
                // ⚠️ La fine la decide Ascolto chiudendo lo stream. Una
                // segmentazione più corta taglierebbe la frase alla prima
                // virgola, e il resto conterebbe come parole saltate.
                // 700 dalla v1.34.0 (era 1000), sopra i 450 di Ascolto.FINE_MS.
                cfg.setProperty(PropertyId.Speech_SegmentationSilenceTimeoutMs, "700")
                val push = AudioInputStream.createPushStream(AudioStreamFormat.getWaveFormatPCM(Ascolto.HZ.toLong(), 16, 1))
                var chiuso = false
                try {
                    AudioConfig.fromStreamInput(push).use { audio ->
                        SpeechRecognizer(cfg, audio).use { rec ->
                            PronunciationAssessmentConfig(
                                riferimento,
                                PronunciationAssessmentGradingSystem.HundredMark,
                                PronunciationAssessmentGranularity.Phoneme,
                                true,
                            ).use { pa ->
                                pa.setPhonemeAlphabet("IPA")
                                if (ritmo) pa.enableProsodyAssessment()
                                pa.applyTo(rec)
                                val futuro = rec.recognizeOnceAsync()
                                inizio.forEach { mic.invia(push, it) }
                                mic.inviaFinoAlSilenzio(push) { futuro.isDone }
                                val voce = mic.registrazione()
                                ultimaVoce = voce
                                // Fine dello stream = fine della frase per Azure.
                                push.close(); chiuso = true
                                // Il comando si cerca adesso, in locale, mentre
                                // Azure lavora. ⚠️ Se lo è, la risposta di Azure
                                // si aspetta lo stesso e si butta: chiudere il
                                // riconoscimento con una richiesta in volo non è
                                // garantito che torni.
                                if (comandi && Servizi.comandi.pronti()) {
                                    Servizi.comandi.riconosci(voce, Servizi.prefs.sicurezzaComandi)?.let { c ->
                                        runCatching { runInterruptible { futuro.get() }.close() }
                                            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                                        return@withContext Esito(Comando.frase(c), 0.0, 0.0, 0.0, 0.0, emptyList())
                                    }
                                }
                                // ⚠️ Interrompibile: una pausa (chiamata, tasto delle
                                // cuffie) annulla la coroutine — `get()` da solo non
                                // si annulla.
                                runInterruptible { futuro.get() }.use { r ->
                                    when (r.reason) {
                                        ResultReason.RecognizedSpeech -> {
                                            val json = r.properties.getProperty(PropertyId.SpeechServiceResponse_JsonResult)
                                            leggi(json, r.text)
                                        }
                                        ResultReason.NoMatch -> throw NessunaVoce()
                                        ResultReason.Canceled -> {
                                            val d = CancellationDetails.fromResult(r)
                                            throw IllegalStateException("Valutazione annullata: ${d.reason} — ${d.errorDetails}")
                                        }
                                        else -> throw IllegalStateException("Risposta inattesa: ${r.reason}")
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    if (!chiuso) runCatching { push.close() }
                }
            }
        }
    }

    /**
     * Parlato libero (v1.40.0): nessun testo di riferimento, quindi niente
     * parole saltate o in più, e una risposta lunga anche con pause in mezzo.
     *
     * ⚠️ Riconoscimento CONTINUO: `recognizeOnce` si ferma alla prima pausa, e
     * qui le pause per cercare le parole sono normali. Azure restituisce un
     * esito per frase, li riunisce [Parlato.unisci].
     * Finisce quando [finito] torna vero («Ho finito»), dopo
     * [LIBERO_PAUSA_MS] di silenzio, o al tetto di [LIBERO_MAX_MS] — che è
     * anche il tetto dei secondi di Azure per una risposta.
     */
    suspend fun libero(accento: Accento, finito: () -> Boolean): Risposta = withContext(Dispatchers.IO) {
        val t = azure.prendi()
        Bip.suona(Servizi.tts.comunicazione)
        Ascolto(Servizi.tts.comunicazione).use { mic ->
            ultimaVoce = null
            val inizio = mic.aspettaVoce(LIBERO_ATTESA_MS) ?: throw NessunaVoce()
            SpeechConfig.fromAuthorizationToken(t.valore, t.regione).use { cfg ->
                cfg.speechRecognitionLanguage = accento.lingua
                val push = AudioInputStream.createPushStream(AudioStreamFormat.getWaveFormatPCM(Ascolto.HZ.toLong(), 16, 1))
                var chiuso = false
                try {
                    AudioConfig.fromStreamInput(push).use { audio ->
                        SpeechRecognizer(cfg, audio).use { rec ->
                            PronunciationAssessmentConfig(
                                "",
                                PronunciationAssessmentGradingSystem.HundredMark,
                                PronunciationAssessmentGranularity.Phoneme,
                                false,
                            ).use { pa ->
                                pa.setPhonemeAlphabet("IPA")
                                pa.enableProsodyAssessment()
                                pa.applyTo(rec)
                                val parti = ConcurrentLinkedQueue<Parte>()
                                // Il messaggio dell'errore, o null se è finita bene.
                                val fine = CompletableDeferred<String?>()
                                rec.recognized.addEventListener { _, e ->
                                    if (e.result.reason == ResultReason.RecognizedSpeech && !e.result.text.isNullOrBlank()) runCatching {
                                        val json = e.result.properties.getProperty(PropertyId.SpeechServiceResponse_JsonResult)
                                        val o = JSONObject(json)
                                        // Tempi di Azure in tick da 100 ns.
                                        val da = o.optLong("Offset") / 1e7
                                        parti += Parte(leggi(json, e.result.text), da, da + o.optLong("Duration") / 1e7)
                                    }
                                }
                                rec.canceled.addEventListener { _, e ->
                                    fine.complete(if (e.reason == CancellationReason.Error) "Valutazione annullata: ${e.errorDetails}" else null)
                                }
                                rec.sessionStopped.addEventListener { _, _ -> fine.complete(null) }
                                try {
                                    runInterruptible { rec.startContinuousRecognitionAsync().get() }
                                    inizio.forEach { mic.invia(push, it) }
                                    mic.inviaFinoAlSilenzio(push, LIBERO_PAUSA_MS, LIBERO_MAX_MS) { finito() || fine.isCompleted }
                                    ultimaVoce = mic.registrazione()
                                    push.close(); chiuso = true
                                    val errore = withTimeoutOrNull(LIBERO_RISPOSTA_MS) { fine.await() to Unit }
                                    errore?.first?.let { throw IllegalStateException(it) }
                                    if (errore == null && parti.isEmpty()) throw IllegalStateException("Azure non ha risposto: riprova.")
                                } finally {
                                    runCatching { rec.stopContinuousRecognitionAsync().get() }
                                }
                                Parlato.unisci(parti.toList()) ?: throw NessunaVoce()
                            }
                        }
                    }
                } finally {
                    if (!chiuso) runCatching { push.close() }
                }
            }
        }
    }

    companion object {
        /** Il tempo per pensare prima di cominciare: in locale, quindi gratis. */
        const val LIBERO_ATTESA_MS = 15_000
        const val LIBERO_PAUSA_MS = 3_000
        const val LIBERO_MAX_MS = 45_000
        private const val LIBERO_RISPOSTA_MS = 20_000L
    }

    private fun leggi(json: String, testo: String): Esito {
        val best = JSONObject(json).getJSONArray("NBest").getJSONObject(0)
        val pa = best.optJSONObject("PronunciationAssessment") ?: JSONObject()
        val parole = best.optJSONArray("Words")
        val elenco = (0 until (parole?.length() ?: 0)).map { i ->
            val w = parole!!.getJSONObject(i)
            val wpa = w.optJSONObject("PronunciationAssessment") ?: JSONObject()
            val fonemi = w.optJSONArray("Phonemes")
            Parola(
                testo = w.optString("Word"),
                accuratezza = wpa.optDouble("AccuracyScore", 0.0),
                errore = wpa.optString("ErrorType", "None"),
                fonemi = (0 until (fonemi?.length() ?: 0)).map { j ->
                    val f = fonemi!!.getJSONObject(j)
                    f.optString("Phoneme") to (f.optJSONObject("PronunciationAssessment")?.optDouble("AccuracyScore", 0.0) ?: 0.0)
                },
            )
        }
        // ⚠️ Su una parola sola Azure a volte azzera fluidità e completezza
        // pur avendo riconosciuto la parola (v1.23.0: 57 tentativi su 132), e il
        // PronScore — che le pesa — esce un quinto dell'accuratezza: 55 → 11.
        // Lì il voto è l'accuratezza della parola. Una parola saltata no: quella
        // vale davvero zero.
        val pron = pa.optDouble("PronScore", 0.0)
        val dette = elenco.filter { it.errore != "Insertion" }
        val azzerato = pa.optDouble("FluencyScore", 0.0) == 0.0 && pa.optDouble("CompletenessScore", 0.0) == 0.0
        val voto = if (azzerato && dette.size == 1 && dette[0].errore != "Omission")
            maxOf(pron, dette[0].accuratezza) else pron
        return Esito(
            riconosciuto = testo,
            pronuncia = voto,
            accuratezza = pa.optDouble("AccuracyScore", 0.0),
            fluidita = pa.optDouble("FluencyScore", 0.0),
            completezza = pa.optDouble("CompletenessScore", 0.0),
            parole = elenco,
            ritmo = if (pa.has("ProsodyScore")) pa.optDouble("ProsodyScore") else null,
        )
    }
}
