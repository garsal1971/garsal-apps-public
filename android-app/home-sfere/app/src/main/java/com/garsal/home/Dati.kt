package com.garsal.home

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.database.ContentObserver
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "HomeSfere"

/** Un'app del telefono pronta da mostrare. */
data class AppInstallata(
    /** Componente + profilo: le «app clonate» di Xiaomi hanno lo stesso componente. */
    val chiave: String,
    val pacchetto: String,
    val nome: String,
    val nomeRicerca: String,
    val icona: ImageBitmap?,
    val componente: ComponentName?,
    val profilo: UserHandle?,
    val disinstallabile: Boolean,
)

/** Una sfera di AppSphere. */
data class Sfera(
    val file: String,
    val nome: String,
    val punteggio: Int,
    val mostraPunteggio: Boolean,
    val colore: String,
    val route: String,
)

/** Le app installate, come le vede il sistema. */
class AppDelTelefono(private val context: Context) {

    val launcherApps: LauncherApps = context.getSystemService(LauncherApps::class.java)
    private val utenti = context.getSystemService(UserManager::class.java)

    fun elenco(latoIcona: Int): List<AppInstallata> = launcherApps.profiles.flatMap { profilo ->
        val attivita = try {
            launcherApps.getActivityList(null, profilo)
        } catch (e: Exception) {
            // Un profilo bloccato non deve far sparire tutte le altre app.
            Log.w(TAG, "profilo $profilo non leggibile: ${e.message}")
            emptyList()
        }
        attivita.filter { it.componentName.packageName != context.packageName }.map { a ->
            val nome = a.label?.toString()?.takeIf { it.isNotBlank() } ?: a.componentName.packageName
            AppInstallata(
                chiave = "${a.componentName.flattenToShortString()}#${utenti.getSerialNumberForUser(profilo)}",
                pacchetto = a.componentName.packageName,
                nome = nome,
                nomeRicerca = normalizza(nome),
                icona = try {
                    a.getBadgedIcon(0)?.toBitmap(latoIcona, latoIcona)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                },
                componente = a.componentName,
                profilo = profilo,
                disinstallabile = profilo == Process.myUserHandle() &&
                    a.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0,
            )
        }
    }

    fun apri(app: AppInstallata): Boolean = try {
        launcherApps.startMainActivity(app.componente, app.profilo, null, null)
        true
    } catch (e: Exception) {
        Log.w(TAG, "${app.nome} non si apre", e)
        false
    }

    fun apriScheda(app: AppInstallata) {
        try {
            launcherApps.startAppDetailsActivity(app.componente, app.profilo, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "scheda di ${app.nome} non disponibile", e)
        }
    }

    fun accessoUtilizzo(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val modo = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        )
        return modo == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Le aperture degli ultimi sette giorni: più indietro Android i singoli
     * eventi non li conserva. Vuota senza il permesso.
     */
    fun aperture(): Map<String, Int> {
        if (!accessoUtilizzo()) return emptyMap()
        return try {
            val ora = System.currentTimeMillis()
            val eventi = context.getSystemService(UsageStatsManager::class.java)
                .queryEvents(ora - 7 * 86_400_000L, ora) ?: return emptyMap()
            contaAperture(sequence {
                val e = UsageEvents.Event()
                while (eventi.getNextEvent(e)) {
                    // Stesso valore di ACTIVITY_RESUMED, che però è di Android 10.
                    @Suppress("DEPRECATION")
                    if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) yield(e.packageName)
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "dati di utilizzo non leggibili: ${e.message}")
            emptyMap()
        }
    }
}

/**
 * Le sfere arrivano da AppSphere nativa, che le tiene in cache per la sua home
 * e le espone con `SfereProvider`. Questa app non parla col database: niente
 * login, niente rete, e un solo posto dove si decide quali sfere esistono.
 *
 * ⚠️ Il prezzo è che i punteggi sono quelli dell'ultima apertura di AppSphere.
 */
class SfereDiAppSphere(private val context: Context) {

    /** `null` se AppSphere manca, è vecchia o non ha ancora caricato niente. */
    fun leggi(): List<Sfera>? = try {
        context.contentResolver.query(INDIRIZZO, null, null, null, null)?.use { c ->
            val file = c.getColumnIndexOrThrow("html_file")
            val nome = c.getColumnIndexOrThrow("nome")
            val punti = c.getColumnIndexOrThrow("punteggio")
            val mostra = c.getColumnIndexOrThrow("mostra_punteggio")
            val colore = c.getColumnIndexOrThrow("colore")
            val route = c.getColumnIndexOrThrow("route")
            buildList {
                while (c.moveToNext()) add(
                    Sfera(
                        c.getString(file), c.getString(nome), c.getInt(punti),
                        c.getInt(mostra) == 1, c.getString(colore), c.getString(route),
                    )
                )
            }
        }?.takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        Log.w(TAG, "sfere non disponibili: ${e.message}")
        null
    }

    /** Il totale del riquadro rosso di AppSphere; `null` se manca o è di prima che lo dicesse. */
    fun leggiTotale(): Int? = try {
        context.contentResolver.query(Uri.withAppendedPath(RADICE, "totale"), null, null, null, null)?.use { c ->
            val colonna = c.getColumnIndex("totale")
            if (colonna >= 0 && c.moveToFirst()) c.getInt(colonna) else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "totale non disponibile: ${e.message}")
        null
    }

    /** `false` se AppSphere non c'è (ancora): si riprova al prossimo ritorno. */
    fun osserva(osservatore: ContentObserver): Boolean = try {
        context.contentResolver.registerContentObserver(RADICE, true, osservatore)
        true
    } catch (e: Exception) {
        Log.w(TAG, "AppSphere non si può osservare: ${e.message}")
        false
    }

    /** Apre AppSphere, su una schermata precisa se `route` c'è. */
    fun apri(route: String?): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACCHETTO) ?: return false
        if (route != null) intent.putExtra("route", route)
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w(TAG, "AppSphere non si apre", e)
            false
        }
    }

    companion object {
        const val PACCHETTO = "com.garsal.appsphere"
        const val PREMI = "premi"
        private val RADICE = Uri.parse("content://$PACCHETTO.sfere")
        private val INDIRIZZO = Uri.withAppendedPath(RADICE, "sfere")
    }
}

/** Preferite, conteggi, posizioni e ultima copia delle sfere. */
class Memoria(context: Context) {

    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    /** Una scrittura illeggibile vale come assente: una Home non può non partire. */
    private fun <T> leggi(chiave: String, vuoto: T, come: (String) -> T): T {
        val grezzo = prefs.getString(chiave, null) ?: return vuoto
        return try {
            come(grezzo)
        } catch (e: Exception) {
            Log.w(TAG, "«$chiave» illeggibile, riparto da vuoto: ${e.message}")
            vuoto
        }
    }

    /** Due voci distinte: `preferite` è quella di prima delle cartelle. */
    var preferite: Preferite
        get() = Preferite(
            ordine = leggi("preferite", emptyList()) { JSONArray(it).stringhe() },
            cartelle = leggi("cartelle", emptyList()) { s ->
                val a = JSONArray(s)
                List(a.length()) { i ->
                    val o = a.getJSONObject(i)
                    Cartella(o.getString("id"), o.getString("nome"), o.getJSONArray("app").stringhe())
                }
            },
        ).sistemate()
        set(v) {
            val a = JSONArray()
            v.cartelle.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("nome", it.nome)
                        .put("app", JSONArray(it.app))
                )
            }
            prefs.edit().putString("preferite", JSONArray(v.ordine).toString())
                .putString("cartelle", a.toString()).apply()
        }

    private fun JSONArray.stringhe() = List(length()) { getString(it) }

    /** Le app della barra fissa, una chiave per posto; stringa vuota = posto libero. */
    var barra: List<String>
        get() = leggi("barra", List(POSTI_BARRA) { "" }) { s ->
            val a = JSONArray(s)
            List(POSTI_BARRA) { a.optString(it) }
        }
        set(v) = prefs.edit().putString("barra", JSONArray(v).toString()).apply()

    /** I `file` delle sfere messe nel cassetto di questa Home. */
    var cassetto: List<String>
        get() = leggi("cassetto", emptyList()) { s ->
            val a = JSONArray(s)
            List(a.length()) { a.getString(it) }
        }
        set(v) = prefs.edit().putString("cassetto", JSONArray(v).toString()).apply()

    var usi: Map<String, Uso>
        get() = leggi("usi", emptyMap()) { s ->
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { k ->
                val a = o.getJSONArray(k)
                Uso(a.getDouble(0), a.getLong(1))
            }
        }
        set(v) {
            val o = JSONObject()
            v.forEach { (k, u) -> o.put(k, JSONArray().put(u.punti).put(u.al)) }
            prefs.edit().putString("usi", o.toString()).apply()
        }

    /** L'ultimo conteggio del sistema: al riavvio l'ordine è già quello giusto. */
    var aperture: Map<String, Int>
        get() = leggi("aperture", emptyMap()) { s ->
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { o.getInt(it) }
        }
        set(v) = prefs.edit().putString("aperture", JSONObject(v).toString()).apply()

    /** Centro di ogni sfera spostata a mano, in frazioni dell'area (0–1). */
    var posizioni: Map<String, Pair<Float, Float>>
        get() = leggi("posizioni", emptyMap()) { s ->
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { k ->
                val a = o.getJSONArray(k)
                a.getDouble(0).toFloat() to a.getDouble(1).toFloat()
            }
        }
        set(v) {
            val o = JSONObject()
            v.forEach { (k, p) ->
                o.put(k, JSONArray().put(p.first.toDouble()).put(p.second.toDouble()))
            }
            prefs.edit().putString("posizioni", o.toString()).apply()
        }

    /** L'ultimo totale letto; assente finché AppSphere non ne ha detto uno. */
    var totale: Int?
        get() = if (prefs.contains("totale")) prefs.getInt("totale", 0) else null
        set(v) = prefs.edit().apply { if (v == null) remove("totale") else putInt("totale", v) }.apply()

    var sfere: List<Sfera>
        get() = leggi("sfere", emptyList()) { s ->
            val a = JSONArray(s)
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                Sfera(
                    o.getString("file"), o.getString("nome"), o.getInt("punteggio"),
                    o.getBoolean("mostra"), o.getString("colore"), o.getString("route"),
                )
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach {
                a.put(
                    JSONObject().put("file", it.file).put("nome", it.nome)
                        .put("punteggio", it.punteggio).put("mostra", it.mostraPunteggio)
                        .put("colore", it.colore).put("route", it.route)
                )
            }
            prefs.edit().putString("sfere", a.toString()).apply()
        }
}
