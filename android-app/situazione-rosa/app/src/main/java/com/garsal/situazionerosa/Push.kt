package com.garsal.situazionerosa

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.PackageInfoCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Gli avvisi sui prestiti (Edge Function prestiti-promemoria → send-notifications → FCM).
 *
 * ⚠️ Il token di questo telefono lo scrive in `cm_push_devices` la PAGINA, non l'app: la sessione
 * con cui la RLS lo permette sta nel localStorage della WebView. L'app lo tiene nelle preferenze e
 * lo dà col ponte `window.AndroidPush`; un token rigenerato ad app chiusa vale dalla prossima
 * apertura.
 */
object Push {
    private const val TAG = "Push"
    private const val PREFS = "push"
    private const val CANALE = "prestiti"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun token(c: Context): String = prefs(c).getString("token", null).orEmpty()
    fun salva(c: Context, token: String) = prefs(c).edit().putString("token", token).apply()

    /** Chiede il token a Firebase; una mancanza (niente rete, niente Google Play) non ferma l'app. */
    fun aggiorna(c: Context, pronto: () -> Unit) {
        runCatching {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { t -> salva(c, t); pronto() }
                .addOnFailureListener { e -> Log.w(TAG, "token non ottenuto: ${e.message}") }
        }.onFailure { Log.w(TAG, "Firebase non disponibile: ${it.message}") }
    }

    fun creaCanale(c: Context) {
        val canale = NotificationChannel(CANALE, "Prestiti", NotificationManager.IMPORTANCE_HIGH)
            .apply { description = "Rate in scadenza, ricevute e in ritardo" }
        c.getSystemService(NotificationManager::class.java)?.createNotificationChannel(canale)
    }

    fun mostra(c: Context, id: Int, titolo: String, testo: String) {
        creaCanale(c)
        val apri = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(apri)
            .build()
        // Senza il permesso (Android 13+) notify può sollevare SecurityException.
        runCatching { NotificationManagerCompat.from(c).notify(id, n) }
    }
}

/** Esposto alla pagina come `window.AndroidPush`. */
class PushBridge(private val context: Context) {
    /** Il token FCM, o stringa vuota se non c'è ancora. */
    @JavascriptInterface fun token(): String = Push.token(context)
    @JavascriptInterface fun versione(): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    /** Per il confronto con releases/SituazioneRosa-latest.json, che fa la pagina. */
    @JavascriptInterface fun versioneCodice(): Int =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()

    /**
     * Apre il download dell'app nel browser: la WebView un file non lo scarica.
     * ⚠️ Riceve la versione e non un indirizzo, così la pagina non può far aprire altro.
     * @return false se non c'è un browser che lo apra
     */
    @JavascriptInterface fun aggiorna(versione: String): Boolean {
        if (!Regex("[0-9]+(\\.[0-9]+)*").matches(versione)) return false
        val url = Uri.parse("https://apk.garsal.men/SituazioneRosa-$versione.apk")
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
    }
    @JavascriptInterface fun dispositivo(): String = "${Build.MANUFACTURER} ${Build.MODEL}"
}

/** I messaggi sono di soli dati: la notifica la disegna l'app, anche da chiusa. */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Push.salva(this, token)

    override fun onMessageReceived(messaggio: RemoteMessage) {
        val d = messaggio.data
        val titolo = d["title"].orEmpty()
        if (titolo.isBlank()) return
        Push.mostra(this, d["queue_id"].orEmpty().hashCode(), titolo, d["body"].orEmpty())
    }
}
