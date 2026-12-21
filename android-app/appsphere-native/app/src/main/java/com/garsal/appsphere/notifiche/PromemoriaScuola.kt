package com.garsal.appsphere.notifiche

import android.util.Log
import com.garsal.appsphere.core.Supabase
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 🔕 Le notifiche delle fasce di studio di Ada («📚 Inizio studio», «⏰ Fine fascia»),
 * spente per il SOLO Salvatore: `cm_settings.sc_promemoria_salvatore = {"spento": true}`,
 * letta da `sc-promemoria`, che allora lo toglie dai destinatari. Ada continua a riceverle.
 *
 * ⚠️ Chiave assente o illeggibile = accese. Si riaccendono dal ☰ della home.
 */
object PromemoriaScuola {
    const val CHIAVE = "sc_promemoria_salvatore"
    private const val TAG = "PromemoriaScuola"
    private val db get() = Supabase.client().postgrest

    /** null finché non si è letto; la voce del ☰ compare solo con `true`. */
    private val _spento = MutableStateFlow<Boolean?>(null)
    val spento: StateFlow<Boolean?> = _spento

    /** Una notifica della scuola: dal campo `app`, o dal titolo per quelle arrivate prima. */
    fun eDellaScuola(voce: Notifiche.Archiviata): Boolean =
        voce.app == "scuola" ||
            voce.titolo.startsWith("📚 Inizio studio") || voce.titolo.startsWith("⏰ Fine fascia")

    suspend fun leggi(): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            val riga = db.from("cm_settings").select(Columns.raw("value")) {
                filter { eq("key", CHIAVE) }
                limit(1)
            }.decodeList<JsonObject>().firstOrNull() ?: return@runCatching false
            val v = riga["value"]
            val o = (v as? JsonObject)
                ?: (v as? JsonPrimitive)?.content?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            (o?.get("spento") as? JsonPrimitive)?.content == "true"
        }.onFailure { Log.w(TAG, "non letta: ${it.message}") }
            .getOrNull()
            .also { if (it != null) _spento.value = it }
    }

    /** Scrive la scelta; lancia se il database rifiuta, così chi chiama lo dice. */
    suspend fun imposta(spegni: Boolean) = withContext(Dispatchers.IO) {
        db.from("cm_settings").upsert(
            buildJsonObject {
                put("key", CHIAVE)
                put("value", buildJsonObject { put("spento", spegni) }.toString())
            }
        ) { onConflict = "key" }
        _spento.value = spegni
    }
}
