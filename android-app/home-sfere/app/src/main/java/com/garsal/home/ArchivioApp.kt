package com.garsal.home

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.os.UserManager
import android.util.AtomicFile
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * L'ultimo elenco delle app, icone comprese, pronto da mostrare.
 *
 * Android chiude spesso la Home mentre si usa altro, e chiedere al sistema nome
 * e icona di ogni app vuol dire aprire un pacchetto per volta: secondi, con
 * barra e preferite vuote. Qui è un file solo, e l'elenco vero arriva dopo.
 */
class ArchivioApp(context: Context) {

    private val file = AtomicFile(File(context.noBackupFilesDir, "app.bin"))
    private val utenti = context.getSystemService(UserManager::class.java)

    private class Grezza(val chiave: String, val nome: String, val disinstallabile: Boolean, val png: ByteArray)

    /** Vuoto se manca o non si legge: si riparte dal sistema, come la prima volta. */
    suspend fun leggi(): List<AppInstallata> = withContext(Dispatchers.Default) {
        try {
            if (!file.baseFile.exists()) return@withContext emptyList()
            val grezze = DataInputStream(file.readFully().inputStream()).use { d ->
                check(d.readInt() == FORMATO)
                List(d.readInt()) {
                    Grezza(d.readUTF(), d.readUTF(), d.readBoolean(), ByteArray(d.readInt()).also(d::readFully))
                }
            }
            grezze.chunked(grezze.size / 4 + 1)
                .map { parte -> async { parte.mapNotNull(::app) } }.awaitAll().flatten()
        } catch (e: Exception) {
            Log.w("HomeSfere", "archivio delle app illeggibile: ${e.message}")
            emptyList()
        }
    }

    private fun app(g: Grezza): AppInstallata? {
        val componente = ComponentName.unflattenFromString(g.chiave.substringBeforeLast('#')) ?: return null
        val profilo = utenti.getUserForSerialNumber(g.chiave.substringAfterLast('#').toLong()) ?: return null
        return AppInstallata(
            chiave = g.chiave,
            pacchetto = componente.packageName,
            nome = g.nome,
            nomeRicerca = normalizza(g.nome),
            icona = if (g.png.isEmpty()) null
            else BitmapFactory.decodeByteArray(g.png, 0, g.png.size)?.asImageBitmap(),
            componente = componente,
            profilo = profilo,
            disinstallabile = g.disinstallabile,
        )
    }

    fun scrivi(app: List<AppInstallata>) {
        val f = file.startWrite()
        try {
            val dati = ByteArrayOutputStream()
            DataOutputStream(dati).use { d ->
                d.writeInt(FORMATO)
                d.writeInt(app.size)
                app.forEach {
                    val png = it.icona?.let(::png) ?: ByteArray(0)
                    d.writeUTF(it.chiave)
                    d.writeUTF(it.nome)
                    d.writeBoolean(it.disinstallabile)
                    d.writeInt(png.size)
                    d.write(png)
                }
            }
            f.write(dati.toByteArray())
            file.finishWrite(f)
        } catch (e: Exception) {
            Log.w("HomeSfere", "archivio delle app non scritto: ${e.message}")
            file.failWrite(f)
        }
    }

    private fun png(i: ImageBitmap) = ByteArrayOutputStream()
        .also { i.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private companion object {
        const val FORMATO = 1
    }
}

/**
 * L'elenco appena riletto, tenendo le icone già a schermo dove sono rimaste
 * uguali: così quel che non è cambiato non si ridisegna.
 */
internal fun conIconeDi(vecchie: List<AppInstallata>, nuove: List<AppInstallata>): List<AppInstallata> {
    val prima = vecchie.associateBy { it.chiave }
    return nuove.map { n ->
        val v = prima[n.chiave]?.icona
        if (v != null && n.icona != null && simili(v, n.icona)) n.copy(icona = v) else n
    }
}

/** Il PNG può spostare di un'unità i colori dei pixel trasparenti: non è un'icona nuova. */
private fun simili(a: ImageBitmap, b: ImageBitmap): Boolean {
    if (a.width != b.width || a.height != b.height) return false
    val pa = IntArray(a.width * a.height).also { a.readPixels(it) }
    val pb = IntArray(pa.size).also { b.readPixels(it) }
    return pa.indices.all { i ->
        val x = pa[i]
        val y = pb[i]
        x == y || (0..24 step 8).all { s ->
            // Pesati per l'opacità: su un pixel quasi trasparente il colore non si vede.
            val ax = x ushr 24
            val d = (x ushr s and 255) - (y ushr s and 255)
            kotlin.math.abs(if (s == 24) d else d * ax / 255) <= 2
        }
    }
}
