package com.garsal.solstizio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.LocalDate

/**
 * La copia sul server delle carte raccolte (v1.1.7, tabella slz_raccolte). L'app non ha login: la
 * raccolta è di un CODICE segreto nato sul telefono, e chi lo scrive su un altro telefono ritrova
 * le sue carte. La prima copia resta quella sul telefono ([Archivio]): senza rete l'app va uguale.
 * ⚠️ Si aggiunge e basta, da tutt'e due le parti: una sincronizzazione non toglie mai una carta.
 */
object Raccolta {
    // Senza 0/O e 1/I, che a mano si confondono: gli stessi che accetta il database.
    private const val ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val lucchetto = Mutex()

    data class Esito(val carte: Int, val nuove: Boolean)

    /** Il codice di questa raccolta; nasce la prima volta che serve. */
    fun codice(ctx: Context): String {
        val p = Archivio.prefs(ctx)
        p.getString("raccolta_codice", null)?.let { return it }
        val r = SecureRandom()
        val c = (1..12).map { ALFABETO[r.nextInt(ALFABETO.length)] }.joinToString("")
        p.edit().putString("raccolta_codice", c).apply()
        return c
    }

    fun leggibile(codice: String) = codice.chunked(4).joinToString("-")

    /** Quel che si è scritto a mano, ripulito; `null` se non può essere un codice. */
    fun ripulisci(scritto: String): String? =
        scritto.uppercase().filter { it.isLetterOrDigit() }.takeIf { s -> s.length == 12 && s.all { it in ALFABETO } }

    /** Manda le carte di questo telefono e prende quelle che mancano. */
    suspend fun sincronizza(ctx: Context): Result<Esito> = withContext(Dispatchers.IO) {
        lucchetto.withLock {
            runCatching {
                val c = codice(ctx)
                val n = salva(ctx, c)
                Esito(n, Archivio.unisci(ctx, leggi(c)))
            }
        }
    }

    /** Aggancia questo telefono a una raccolta che esiste già, e ci unisce le carte che ha. */
    suspend fun recupera(ctx: Context, codice: String): Result<Esito> = withContext(Dispatchers.IO) {
        lucchetto.withLock {
            runCatching {
                val carte = leggi(codice)
                // ⚠️ Un codice sbagliato non deve prendere il posto di quello buono.
                if (carte.length() == 0) error("con questo codice non c'è nessuna raccolta")
                val nuove = Archivio.unisci(ctx, carte)
                Archivio.prefs(ctx).edit().putString("raccolta_codice", codice).apply()
                Esito(salva(ctx, codice), nuove)
            }
        }
    }

    private fun leggi(codice: String) = JSONArray(rpc("slz_raccolta_leggi", JSONObject().put("p_codice", codice)))

    private fun salva(ctx: Context, codice: String): Int {
        // A blocchi: la funzione ne prende al più mille per volta. L'ultima risposta è il totale.
        val blocchi = Archivio.scoperte(ctx).sorted().chunked(500).ifEmpty { listOf(emptyList()) }
        return blocchi.map { giorni ->
            val a = JSONArray()
            giorni.forEach { g ->
                a.put(JSONObject().put("giorno", g.toString()).put("stile", Archivio.stile(ctx, g).name)
                    .put("opera", Archivio.operaDi(ctx, g) ?: JSONObject.NULL)
                    .put("temperature", Archivio.temperatureDi(ctx, g)?.json() ?: JSONObject.NULL))
            }
            rpc("slz_raccolta_salva", JSONObject().put("p_codice", codice).put("p_carte", a)).trim().toInt()
        }.last()
    }

    private fun rpc(nome: String, corpo: JSONObject): String {
        val c = CarteBologna.apri("${CarteBologna.BASE}/rest/v1/rpc/$nome")
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(corpo.toString().toByteArray()) }
            if (c.responseCode != 200) error("il server ha risposto ${c.responseCode}")
            c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
}
