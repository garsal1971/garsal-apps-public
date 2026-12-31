package com.garsal.solstizio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime

/** Una carta di Bologna: nata di notte sul server (Edge Function solstizio-carta). */
data class CartaBologna(
    val giorno: LocalDate,
    val luogo: String,
    val didascalia: String,
    val min: Double?,
    val max: Double?,
    val percorso: String,
    /** Quando è nata, a Roma: di norma la notte stessa, dopo se il server ha dovuto riprovare. */
    val nata: LocalDate = giorno,
) {
    /**
     * L'ultimo giorno in cui si può raccogliere: il suo. Dopo mezzanotte è PERSA, per sempre.
     * ⚠️ Una carta nata in ritardo si raccoglie nel giorno in cui nasce: prima non c'era.
     */
    val scadenza: LocalDate get() = maxOf(giorno, nata)
    fun persa(oggi: LocalDate, scoperte: Set<LocalDate>) = giorno !in scoperte && oggi.isAfter(scadenza)
}

/**
 * Le carte di Bologna (dalla v1.1.0, dal 1° gennaio 2027): una al giorno, generata dal server
 * anche se l'app non si apre. L'elenco sta in slz_carte e le immagini nel bucket pubblico
 * solstizio-carte; qui si tiene una COPIA di tutt'e due, così l'album si sfoglia senza rete.
 * ⚠️ Nessun login: la chiave è quella anon, pubblica, e legge soltanto.
 */
object CarteBologna {
    val DAL: LocalDate = LocalDate.of(2027, 1, 1)

    internal const val BASE = "https://jajlmmdsjlvzgcxiiypk.supabase.co"
    private const val CHIAVE = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImphamxtbWRzamx2emdjeGlpeXBrIiwicm9sZSI6ImFub24iLCJpYXQiOjE3Njk5NTU0NjYsImV4cCI6MjA4NTUzMTQ2Nn0.ikaipwxOvIn43epayQ4mSZQkXtin3aaGEPouafwJFxU"

    private fun elenco(ctx: Context) = File(ctx.filesDir, "carte_bologna.json")
    private fun cartella(ctx: Context) = File(ctx.filesDir, "carte_bologna").apply { mkdirs() }

    internal fun apri(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("apikey", CHIAVE)
        setRequestProperty("Authorization", "Bearer $CHIAVE")
    }

    private fun leggiElenco(testo: String): Map<LocalDate, CartaBologna> {
        val a = JSONArray(testo)
        return (0 until a.length()).mapNotNull { i ->
            // Una riga storta si salta: non deve svuotare l'album.
            runCatching {
                val o = a.getJSONObject(i)
                val m = o.optJSONObject("meteo")
                fun n(k: String) = m?.takeIf { it.has(k) && !it.isNull(k) }?.getDouble(k)
                CartaBologna(LocalDate.parse(o.getString("giorno")), o.getString("luogo"),
                    o.getString("didascalia"), n("min"), n("max"), o.getString("percorso"),
                    // Le copie salvate prima della v1.1.6 non ce l'hanno.
                    runCatching { OffsetDateTime.parse(o.getString("creata_il")).atZoneSameInstant(Luogo.ZONA).toLocalDate() }
                        .getOrElse { LocalDate.parse(o.getString("giorno")) })
            }.getOrNull()
        }.associateBy { it.giorno }
    }

    /** L'ultima copia sul telefono. */
    fun inCopia(ctx: Context): Map<LocalDate, CartaBologna> =
        runCatching { leggiElenco(elenco(ctx).readText()) }.getOrDefault(emptyMap())

    /** Rilegge l'elenco dal server e aggiorna la copia. */
    suspend fun aggiorna(ctx: Context): Result<Map<LocalDate, CartaBologna>> = withContext(Dispatchers.IO) {
        runCatching {
            val carte = LinkedHashMap<LocalDate, CartaBologna>()
            val righe = JSONArray()
            // A pagine: PostgREST restituisce al massimo 1000 righe per volta.
            while (true) {
                val c = apri("$BASE/rest/v1/slz_carte?select=giorno,luogo,didascalia,meteo,percorso,creata_il&order=giorno.asc&limit=1000&offset=${righe.length()}")
                val testo = try {
                    if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                    c.inputStream.bufferedReader().readText()
                } finally { c.disconnect() }
                val pagina = JSONArray(testo)
                for (i in 0 until pagina.length()) righe.put(pagina.get(i))
                carte.putAll(leggiElenco(testo))
                if (pagina.length() < 1000) break
            }
            // ⚠️ Un elenco vuoto non cancella la copia buona: le carte non spariscono mai.
            if (carte.isNotEmpty()) {
                val tmp = File(ctx.filesDir, "carte_bologna.tmp")
                tmp.writeText(righe.toString())
                tmp.renameTo(elenco(ctx))
                carte
            } else inCopia(ctx)
        }
    }

    private val lucchetti = HashMap<String, Mutex>()

    /**
     * L'immagine di una carta: dal telefono se c'è già, altrimenti scaricata e tenuta.
     * [larghezza] in pixel: nell'album si decodifica in piccolo, o cento carte riempiono la memoria.
     */
    suspend fun immagine(ctx: Context, carta: CartaBologna, larghezza: Int): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(cartella(ctx), carta.percorso.substringAfterLast('/'))
            val lucchetto = synchronized(lucchetti) { lucchetti.getOrPut(f.name) { Mutex() } }
            lucchetto.withLock {
                if (!f.exists()) {
                    val c = apri("$BASE/storage/v1/object/public/solstizio-carte/${carta.percorso}")
                    try {
                        if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                        val tmp = File(cartella(ctx), f.name + ".part")
                        c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                        if (!tmp.renameTo(f)) error("immagine non salvata")
                    } finally { c.disconnect() }
                }
            }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var passo = 1
            while (o.outWidth / (passo * 2) >= larghezza) passo *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = passo })
                ?: run { f.delete(); error("immagine illeggibile") }
        }
    }
}
