package com.garsal.appsphere.home

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Process
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Le bolle della home, in sola lettura, per l'app «Home Sfere».
 *
 * Sono quelle in cache, cioè dell'ultima volta che questa home si è caricata:
 * qui non si parla col database, perché la Home del telefono si apre di
 * continuo e deve rispondere subito, anche senza rete. Le riservate in cache
 * non ci sono mai (`salvaCache`), e si scartano comunque. Quelle nel 🗄️
 * cassetto invece ci sono: Home Sfere ha un cassetto suo, separato.
 *
 * ⚠️ **Risponde solo a chi ha la nostra stessa firma.** Il controllo è qui e
 * non in un permesso del manifest: un permesso `signature` dipende da quale
 * delle due app è stata installata per prima.
 */
class SfereProvider : ContentProvider() {

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val ctx = requireNotNull(context)
        val firma = ctx.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid())
        if (firma != PackageManager.SIGNATURE_MATCH) throw SecurityException("firma diversa")

        val prefs = ctx.getSharedPreferences(CacheBolle.PREFS, Context.MODE_PRIVATE)
        if (uri.lastPathSegment == "totale") return totale(prefs)

        val righe = MatrixCursor(COLONNE)
        val grezzo = prefs.getString(CacheBolle.CHIAVE, null) ?: return righe
        try {
            Json.parseToJsonElement(grezzo).jsonArray.map { it.jsonObject }.forEach { b ->
                val file = b.getValue("htmlFile").jsonPrimitive.content
                val portata = PortedApps.perHtmlFile[file] ?: return@forEach
                if (b["riservata"]?.jsonPrimitive?.boolean == true) return@forEach
                righe.addRow(
                    arrayOf<Any>(
                        file,
                        b.getValue("nome").jsonPrimitive.content,
                        b.getValue("punteggio").jsonPrimitive.int,
                        if (b["contaPunti"]?.jsonPrimitive?.boolean == true) 1 else 0,
                        b.getValue("colore").jsonPrimitive.content,
                        portata.route,
                    )
                )
            }
        } catch (e: Exception) {
            Log.w("AppSphereHome", "cache bolle illeggibile per Home Sfere: ${e.message}")
        }
        return righe
    }

    /**
     * Il numero del riquadro rosso della home (`HomeState.totaleNetto`), o
     * nessuna riga se non è mai stato letto: uno zero sarebbe un punteggio.
     * Quello delle app nascoste non esce di qui.
     */
    private fun totale(prefs: SharedPreferences) = MatrixCursor(arrayOf("totale")).apply {
        if (prefs.contains(CacheBolle.LORDO)) addRow(
            arrayOf<Any>(prefs.getInt(CacheBolle.LORDO, 0) - prefs.getInt(CacheBolle.SPESI, 0))
        )
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.garsal.sfera"

    // Sola lettura.
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        /** Dice a «Home Sfere» che i numeri sono cambiati, anche se è già a schermo. */
        fun avvisa(context: Context) = context.contentResolver
            .notifyChange(Uri.parse("content://${context.packageName}.sfere"), null)

        private val COLONNE = arrayOf("html_file", "nome", "punteggio", "mostra_punteggio", "colore", "route")
    }
}
