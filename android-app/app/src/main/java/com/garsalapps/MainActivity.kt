package com.garsalapps

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.Calendar
import java.util.concurrent.TimeUnit
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val APP_URL             = "https://garsal.men/"
    private val OAUTH_CALLBACK_SCHEME = "garsalapps"
    private val OAUTH_CALLBACK_HOST   = "oauth"
    private val PREFS_OAUTH           = "oauth_pending"

    // ── Health Connect permissions ────────────────────────────────────────────
    // Usa il contratto ufficiale PermissionController: è l'unico modo per cui
    // HC Service riceva la notifica del grant e sblocchi le chiamate readRecords().
    // Con startActivity manuale il grant appare concesso ma HC rimane in attesa
    // della conferma ufficiale → readRecords() si blocca indefinitamente.
    //
    // ⚠️ Il permesso sullo storico non è un di più: senza, Health Connect
    // lascia leggere solo i dati **scritti nei 30 giorni prima della
    // concessione**, e la finestra di 90 giorni che chiediamo torna tagliata
    // senza nessun errore — è la ragione per cui la stessa bilancia rendeva
    // 290 pesate qui e 37 nell'app nativa (concessa da poco). Su un
    // dispositivo dove non esiste resta semplicemente non concesso.
    private val HC_PERMISSIONS = setOf(
        HealthPermission.getReadPermission(WeightRecord::class),
        // Il grasso corporeo, per la massa grassa di «Ti pisasti?».
        HealthPermission.getReadPermission(BodyFatRecord::class),
        HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    )

    private lateinit var requestHcPermissions: ActivityResultLauncher<Set<String>>

    // File chooser per input[type=file] nel WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageUri: Uri? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        fileChooserCallback?.onReceiveValue(uris.toTypedArray())
        fileChooserCallback = null
    }

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraImageUri
        if (success && uri != null) {
            fileChooserCallback?.onReceiveValue(arrayOf(uri))
        } else {
            fileChooserCallback?.onReceiveValue(null)
        }
        fileChooserCallback = null
        cameraImageUri = null
    }

    // Posizione chiesta da una pagina (Scorte Amazon: dove si è visto un prezzo).
    // La WebView non la chiede da sé: tiene il callback finché Android risponde
    // al permesso, e solo allora la concede o la nega alla pagina.
    private var geoOrigine: String? = null
    private var geoCallback: GeolocationPermissions.Callback? = null

    private val geoPermesso = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { esiti ->
        val ok = esiti.values.any { it }
        geoCallback?.invoke(geoOrigine, ok, false)
        geoCallback = null
        geoOrigine = null
    }

    // Flag nativo: true se l'utente ha aperto Renpho e deve tornare
    @Volatile
    private var renphoLaunched = false

    // OCR da condivisione screenshot
    private var pendingOcrText: String? = null
    private var pendingOcrImageBase64: String = ""
    private var pendingOcrImageMime: String = "image/jpeg"

    // Le 24 parole appena riaperte dal Keystore, in attesa che il JavaScript
    // se le prenda. ⚠️ NON viaggiano in un `evaluateJavascript`: là finirebbero
    // dentro una stringa di codice sorgente, cioè nel posto peggiore in cui
    // mettere un segreto. Il JS riceve solo «è andata», poi chiama
    // `forzierePrendiParole()`, che le restituisce e **le cancella**: è lo
    // stesso giro di `getPendingImageBase64` + `clearPendingImage`.
    private var forziereParole: String = ""
    private var openMemoAfterAuth: Boolean = false  // apri memo.html invece del launcher dopo biometrica
    /** Il nostro sito: l'unico da cui un link verso fuori si apre nel browser. */
    private fun sitoNostro(host: String): Boolean =
        host == "garsal.men" || host.endsWith(".garsal.men") ||
        host == "garsal-apps.pages.dev" || host.endsWith(".garsal-apps.pages.dev")

    /** I siti che restano dentro la WebView: il nostro, Supabase e Enable Banking. */
    private fun hostNostro(host: String): Boolean =
        sitoNostro(host) || host.endsWith(".supabase.co") ||
        host == "enablebanking.com" || host.endsWith(".enablebanking.com")

    private val MEMO_URL = "https://garsal.men/memo.html"

    // La seconda icona nel cassetto, «Prezzi Amazon» (activity-alias .PrezziAmazon):
    // apre la pagina dei prezzi invece del launcher, dopo la stessa biometria.
    private val SCORTE_URL = "https://garsal.men/scorte-amazon.html"
    private var urlDopoAuth: String? = null
    // Aperta dall'icona «Prezzi Amazon»: l'indietro sulla pagina dei prezzi chiude l'app
    // invece di tornare al launcher che sta sotto nella cronologia della WebView.
    private var aperturaDiretta = false

    /**
     * La pagina da aprire se l'intent arriva dall'icona «Prezzi Amazon», o null.
     * Si riconosce dal nome del componente e non dall'azione: dal cassetto l'azione è
     * MAIN come per l'icona normale. ⚠️ L'intent si consuma riscrivendo il componente,
     * o ogni ricreazione dell'Activity riaprirebbe i prezzi; e riaprendo dalle Recenti
     * Android ripresenta l'intent di partenza, quindi quello si ignora.
     */
    private fun destinazioneDa(i: Intent?): String? {
        if (i == null) return null
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        if (i.component?.className?.endsWith(".PrezziAmazon") != true) return null
        i.component = ComponentName(this, MainActivity::class.java)
        aperturaDiretta = true
        return SCORTE_URL
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Disabilita edge-to-edge: impedisce al WebView di espandersi sotto la status bar
        WindowCompat.setDecorFitsSystemWindows(window, true)

        // Registra il launcher PRIMA di setContentView (requisito ActivityResult API)
        requestHcPermissions = registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            Log.d("MainActivity", "HC permissions result: granted=$granted")
            // Il callback conferma ad HC Service che i permessi sono stati concessi.
            // Nessuna azione aggiuntiva necessaria: la prossima readRecords() funzionerà.
        }

        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        setupWebView()
        scheduleNotifications()

        // Caso: app uccisa da Android mentre Chrome Custom Tabs era aperto.
        // Il deep link torna via onCreate invece di onNewIntent.
        intent?.data?.oauthFragment()?.let { saveTokensToPending(it) }

        // Icona «Prezzi Amazon»: solo a un avvio vero, non a una ricreazione del sistema
        if (savedInstanceState == null) urlDopoAuth = destinazioneDa(intent)

        // Condivisione screenshot → OCR → memo
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            openMemoAfterAuth = true
            handleSharedImage(intent)
        }

        showBiometricPrompt()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val suiPrezzi = webView.url?.substringBefore('?')?.substringBefore('#')
                    ?.endsWith("/scorte-amazon.html") == true
                if (aperturaDiretta && suiPrezzi) finish()
                else if (webView.canGoBack()) webView.goBack()
                else finish()
            }
        })
    }

    /**
     * Caso normale: app in background, Chrome Custom Tabs completa l'OAuth.
     * Android chiama onNewIntent con garsalapps://oauth#access_token=...
     */
    override fun onResume() {
        super.onResume()
        if (renphoLaunched) {
            renphoLaunched = false
            Log.d("MainActivity", "onResume: ritorno da Renpho — chiamo onAndroidResume()")
            webView.evaluateJavascript("try{onAndroidResume();}catch(e){console.warn('onAndroidResume:'+e);}", null)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        // Icona «Prezzi Amazon» con l'app già aperta: se la biometria è passata si va
        // subito ai prezzi, altrimenti ci si va appena passa.
        destinazioneDa(intent)?.let { url ->
            if (webView.visibility == View.VISIBLE) webView.loadUrl(url) else urlDopoAuth = url
            return
        }

        // Condivisione screenshot con app già aperta
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            openMemoAfterAuth = true
            handleSharedImage(intent)
            return
        }

        val fragment = intent.data?.oauthFragment() ?: return
        saveTokensToPending(fragment)
        webView.loadUrl(APP_URL)
    }

    /**
     * Riceve un'immagine condivisa (es. screenshot WhatsApp), esegue OCR con ML Kit,
     * salva l'immagine come base64 e apre Memorandum con testo e immagine pre-compilati.
     */
    private fun handleSharedImage(intent: Intent) {
        @Suppress("DEPRECATION")
        val imageUri: Uri = intent.getParcelableExtra(Intent.EXTRA_STREAM) ?: run {
            Log.w("MainActivity", "handleSharedImage: nessun URI nell'intent")
            return
        }

        Log.d("MainActivity", "Condivisione immagine ricevuta: $imageUri")

        // Legge i byte dell'immagine e li salva come base64 per il JS
        try {
            val mime = contentResolver.getType(imageUri) ?: "image/jpeg"
            val bytes = contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
            if (bytes != null) {
                pendingOcrImageBase64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                pendingOcrImageMime = mime
                Log.d("MainActivity", "Immagine letta: ${bytes.size} byte, mime=$mime")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Lettura immagine fallita: $e")
        }

        val image = try {
            InputImage.fromFilePath(this, imageUri)
        } catch (e: Exception) {
            Log.e("MainActivity", "InputImage.fromFilePath fallito: $e")
            pendingOcrText = ""
            runOnUiThread { webView.loadUrl(MEMO_URL) }
            return
        }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val text = result.text.trim()
                Log.d("MainActivity", "OCR completato: ${text.length} caratteri")
                pendingOcrText = text
                openMemoAfterAuth = false
                runOnUiThread { webView.loadUrl(MEMO_URL) }
            }
            .addOnFailureListener { e ->
                Log.e("MainActivity", "OCR fallito: $e")
                pendingOcrText = ""
                openMemoAfterAuth = false
                runOnUiThread { webView.loadUrl(MEMO_URL) }
            }
    }

    /**
     * Salva i token OAuth in SharedPreferences (storage nativo Android).
     * Vengono iniettati nel WebView in onPageFinished dopo il prossimo caricamento.
     */
    private fun saveTokensToPending(fragment: String) {
        val params = fragment.split("&").associate { kv ->
            val eq = kv.indexOf('=')
            if (eq > 0) kv.substring(0, eq) to Uri.decode(kv.substring(eq + 1)) else kv to ""
        }
        val at = params["access_token"] ?: return  // se non c'è l'access token ignora
        val rt = params["refresh_token"] ?: ""
        val gt = params["provider_token"] ?: ""

        getSharedPreferences(PREFS_OAUTH, MODE_PRIVATE).edit()
            .putString("access_token", at)
            .putString("refresh_token", rt)
            .putString("provider_token", gt)
            .apply()
    }

    /**
     * Interfaccia JavaScript esposta al WebView come window.AndroidBridge.
     * Permette al JS di rilevare in modo affidabile che sta girando nell'app Android.
     */
    inner class AndroidBridge {
        @android.webkit.JavascriptInterface
        fun isNativeApp(): Boolean = true

        /**
         * «Che versione ho?» — `1.0.36 (37)`. La legge dal pacchetto, non da una
         * costante: è la versione davvero installata, non quella che il codice
         * credeva di essere quando è stato compilato.
         */
        @android.webkit.JavascriptInterface
        fun appVersion(): String {
            val (nome, codice) = versioneInstallata(this@MainActivity)
            return "$nome ($codice)"
        }

        /**
         * Il controllo aggiornamenti, come il ⚙️ dell'app nativa: dice se c'è una
         * build più nuova e apre il download nel browser. Il dialogo è nativo
         * perché è l'unica cosa che deve funzionare anche quando la pagina non
         * si carica — ed è la ragione per cui questo pulsante esiste.
         */
        @android.webkit.JavascriptInterface
        fun checkUpdate() {
            runOnUiThread { mostraDialogoAggiornamento(this@MainActivity) }
        }

        @android.webkit.JavascriptInterface
        fun openApp(packageName: String) {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                Log.d("MainActivity", "openApp: avvio $packageName")
                renphoLaunched = true
                runOnUiThread { startActivity(intent) }
            } else {
                Log.w("MainActivity", "openApp: pacchetto non trovato — $packageName")
            }
        }

        // Restituisce l'immagine condivisa come base64 — chiamato da memo.html dopo openMemoFromOcr()
        @android.webkit.JavascriptInterface
        fun getPendingImageBase64(): String = pendingOcrImageBase64

        @android.webkit.JavascriptInterface
        fun getPendingImageMime(): String = pendingOcrImageMime

        // JS chiama questo dopo aver consumato l'immagine
        @android.webkit.JavascriptInterface
        fun clearPendingImage() {
            pendingOcrImageBase64 = ""
            pendingOcrImageMime = "image/jpeg"
        }

        // OCR su immagine base64 — chiamato dal popup immagini di memo.html
        // Quando finisce chiama ocrCallback(callbackId, testo) nel WebView
        @android.webkit.JavascriptInterface
        fun performOcr(base64: String, mime: String, callbackId: String) {
            try {
                val bytes  = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: run {
                        runOnUiThread { webView.evaluateJavascript("ocrCallback('$callbackId','');", null) }
                        return
                    }
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    .process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { result ->
                        val textJson = JSONObject.quote(result.text.trim())
                        val idJson   = JSONObject.quote(callbackId)
                        runOnUiThread { webView.evaluateJavascript("ocrCallback($idJson,$textJson);", null) }
                    }
                    .addOnFailureListener { e ->
                        Log.e("MainActivity", "OCR failure: $e")
                        val idJson = JSONObject.quote(callbackId)
                        runOnUiThread { webView.evaluateJavascript("ocrCallback($idJson,'');", null) }
                    }
            } catch (e: Exception) {
                Log.e("MainActivity", "performOcr: $e")
                runOnUiThread { webView.evaluateJavascript("ocrCallback('$callbackId','');", null) }
            }
        }

        // ---- Forziere: le 24 parole avvolte nel Keystore (vedi ForziereKeystore) ----
        // ⚠️ `forziere.html` cerca il METODO e non solo il ponte: negli APK
        // precedenti a questo `window.AndroidBridge` c'è lo stesso, e chiedergli
        // uno sblocco che non conosce darebbe un errore invece di un ripiego
        // sulla passphrase. È la stessa regola di `checkUpdate` nel launcher.
        @android.webkit.JavascriptInterface
        fun forziereDisponibile(): Boolean = ForziereKeystore.disponibile(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun forziereRegistrato(): Boolean = ForziereKeystore.registrato(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun forziereDimentica() { ForziereKeystore.dimentica(this@MainActivity) }

        @android.webkit.JavascriptInterface
        fun forziereRegistra(parole: String, callbackId: String) {
            val ctx = this@MainActivity
            runOnUiThread {
                val cifratore = try { ForziereKeystore.cifratore() } catch (e: Exception) {
                    Log.e("MainActivity", "forziereRegistra: $e")
                    return@runOnUiThread rispondiForziere(callbackId, ForziereKeystore.ERRORE)
                }
                promptForziere("Ricorda su questo telefono", cifratore, { c ->
                    try {
                        ForziereKeystore.avvolgi(ctx, c, parole)
                        rispondiForziere(callbackId, ForziereKeystore.OK)
                    } catch (e: Exception) {
                        Log.e("MainActivity", "avvolgi: $e")
                        ForziereKeystore.dimentica(ctx)
                        rispondiForziere(callbackId, ForziereKeystore.ERRORE)
                    }
                }, { esito -> rispondiForziere(callbackId, esito) })
            }
        }

        @android.webkit.JavascriptInterface
        fun forziereApri(callbackId: String) {
            val ctx = this@MainActivity
            runOnUiThread {
                val decifratore = ForziereKeystore.decifratore(ctx)
                    ?: return@runOnUiThread rispondiForziere(callbackId, ForziereKeystore.SCADUTA)
                promptForziere("Apri il forziere", decifratore, { c ->
                    try {
                        forziereParole = ForziereKeystore.svolgi(ctx, c)
                        rispondiForziere(callbackId, ForziereKeystore.OK)
                    } catch (e: Exception) {
                        Log.e("MainActivity", "svolgi: $e")
                        rispondiForziere(callbackId, ForziereKeystore.ERRORE)
                    }
                }, { esito -> rispondiForziere(callbackId, esito) })
            }
        }

        /** Una lettura sola: chi arriva dopo trova la stringa vuota. */
        @android.webkit.JavascriptInterface
        fun forzierePrendiParole(): String {
            val p = forziereParole
            forziereParole = ""
            return p
        }

        // ---- ClasseViva: la lettura la fa il telefono (vedi ClasseViva.kt) ----
        // ⚠️ La pagina cerca il METODO, come col Forziere: negli APK vecchi il
        // ponte c'è ma non lo conosce, e il bottone resta nascosto.
        @android.webkit.JavascriptInterface
        fun classevivaRegistrato(): Boolean = ClasseViva.registrato(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun classevivaUtente(): String = ClasseViva.utente(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun classevivaSalva(uid: String, pass: String): Boolean = try {
            ClasseViva.salva(this@MainActivity, uid, pass); true
        } catch (e: Exception) { Log.e("MainActivity", "classevivaSalva: $e"); false }

        @android.webkit.JavascriptInterface
        fun classevivaDimentica() { ClasseViva.dimentica(this@MainActivity) }

        /** Legge in un thread e poi chiama `classevivaCallback(id)`; i dati si
         *  prendono con `classevivaPrendi()`, che li restituisce e li cancella. */
        @android.webkit.JavascriptInterface
        fun classevivaSincronizza(opzioni: String, callbackId: String) {
            Thread {
                classevivaRisultato = ClasseViva.sincronizza(this@MainActivity, opzioni)
                val id = org.json.JSONObject.quote(callbackId)
                runOnUiThread { webView.evaluateJavascript("try{classevivaCallback($id);}catch(e){}", null) }
            }.start()
        }

        @android.webkit.JavascriptInterface
        fun classevivaPrendi(): String {
            val r = classevivaRisultato
            classevivaRisultato = ""
            return r
        }
    }

    @Volatile private var classevivaRisultato: String = ""

    private fun rispondiForziere(callbackId: String, esito: String) {
        val id = org.json.JSONObject.quote(callbackId)
        val es = org.json.JSONObject.quote(esito)
        runOnUiThread { webView.evaluateJavascript("forziereCallback($id,$es);", null) }
    }

    /**
     * Il prompt legato alla chiave, che è la differenza fra questo e
     * `showBiometricPrompt()` in fondo al file: là si chiede un'identità e poi
     * si apre l'app — un ramo di codice che decide — qui invece si consegna il
     * `Cipher` al prompt, e se l'impronta non passa quel `Cipher` non produce un
     * byte. Non c'è niente da scavalcare perché non c'è nessuna decisione.
     *
     * ⚠️ Niente `DEVICE_CREDENTIAL`, quindi il pulsante negativo è obbligatorio:
     * senza, `authenticate` solleva e lo sblocco non comparirebbe mai.
     */
    private fun promptForziere(
        titolo: String,
        cifratore: javax.crypto.Cipher,
        onFatto: (javax.crypto.Cipher) -> Unit,
        onNo: (String) -> Unit,
    ) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val c = result.cryptoObject?.cipher
                    if (c == null) onNo(ForziereKeystore.ERRORE) else onFatto(c)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onNo(ForziereKeystore.RINUNCIA)
                }
            }
        )
        try {
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Forziere")
                    .setSubtitle(titolo)
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .setNegativeButtonText("Annulla")
                    .build(),
                BiometricPrompt.CryptoObject(cifratore)
            )
        } catch (e: Exception) {
            Log.e("MainActivity", "promptForziere: $e")
            onNo(ForziereKeystore.ERRORE)
        }
    }

    /**
     * Richiede i permessi Health Connect tramite ActivityResultLauncher ufficiale.
     * Questo è l'UNICO modo corretto: il contratto PermissionController notifica
     * HC Service del grant, sbloccando le successive chiamate readRecords().
     */
    fun requestHealthConnectPermissions() {
        Log.d("MainActivity", "Richiesta permessi HC via ActivityResultLauncher")
        requestHcPermissions.launch(HC_PERMISSIONS)
    }

    private fun setupWebView() {
        webView.visibility = View.GONE
        webView.apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false  // nasconde pulsanti +/- overlay
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = 100  // ignora dimensione font di sistema
                setGeolocationEnabled(true)
            }
            // Espone window.AndroidBridge al JavaScript della pagina
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            // Espone window.HealthConnectBridge per la sync dati peso da Health Connect
            addJavascriptInterface(HealthConnectBridge(this@MainActivity, this), "HealthConnectBridge")

            webViewClient = object : WebViewClient() {

                /**
                 * Quando la pagina è completamente caricata, controlla se ci sono
                 * token OAuth in attesa in SharedPreferences e li inietta nel localStorage.
                 */
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // Rimuove user-scalable=no dal viewport per abilitare pinch-to-zoom
                    view?.evaluateJavascript("""
                        (function(){
                            var m=document.querySelector('meta[name="viewport"]');
                            if(m){m.setAttribute('content',m.content
                                .replace(/user-scalable\s*=\s*(no|0)/gi,'user-scalable=yes')
                                .replace(/maximum-scale\s*=\s*[0-9.]+/gi,'maximum-scale=5.0'));}
                        })();
                    """.trimIndent(), null)
                    if (url?.contains("garsal.men") != true) return

                    // Inietta testo OCR in memo.html se disponibile
                    val ocrText = pendingOcrText
                    if (ocrText != null && url?.contains("memo.html") == true) {
                        pendingOcrText = null
                        val textJson = JSONObject.quote(ocrText)
                        view?.evaluateJavascript(
                            "setTimeout(function(){ if(typeof openMemoFromOcr==='function') openMemoFromOcr($textJson); }, 800);",
                            null
                        )
                    }

                    val prefs = getSharedPreferences(PREFS_OAUTH, MODE_PRIVATE)
                    val at = prefs.getString("access_token", "") ?: ""
                    if (at.isEmpty()) return

                    val rt = prefs.getString("refresh_token", "") ?: ""
                    val gt = prefs.getString("provider_token", "") ?: ""

                    // Cancella i token pending PRIMA di iniettarli (evita loop)
                    prefs.edit().clear().apply()

                    val js = buildString {
                        append("localStorage.setItem('sb_token','${at.jsEscape()}');")
                        if (rt.isNotEmpty())
                            append("localStorage.setItem('refresh_token','${rt.jsEscape()}');")
                        if (gt.isNotEmpty())
                            append("localStorage.setItem('google_token','${gt.jsEscape()}');")
                        // Chiama init() per aggiornare l'UI senza un altro reload
                        append("if(typeof init==='function')init();")
                    }
                    view?.evaluateJavascript(js, null)
                }

                /**
                 * Intercetta la navigazione verso l'endpoint OAuth di Supabase
                 * e la apre in Chrome Custom Tabs.
                 * Il redirect_to=garsalapps://oauth è già impostato dal JS
                 * tramite window.AndroidBridge.isNativeApp().
                 */
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val url = uri.toString()

                    if (url.contains("supabase.co/auth/v1/authorize") &&
                        url.contains("provider=google")
                    ) {
                        // Apri il login Google nel BROWSER COMPLETO, non in Custom Tab:
                        // dalla Custom Tab (aperta dall'app) il deep link garsalapps://
                        // della pagina-ponte NON rilancia l'app; dal browser completo sì.
                        try {
                            val ext = Intent(Intent.ACTION_VIEW, uri)
                            ext.addCategory(Intent.CATEGORY_BROWSABLE)
                            ext.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            startActivity(ext)
                        } catch (e: Exception) {
                            Log.w("MainActivity", "ACTION_VIEW browser fallito, fallback Custom Tab: $e")
                            CustomTabsIntent.Builder()
                                .setShowTitle(true)
                                .build()
                                .launchUrl(this@MainActivity, uri)
                        }
                        return true
                    }

                    // Il WebView non gestisce intent:// e market:// — li passiamo al sistema.
                    // L'intent letto dall'URL si spoglia di componente e selettore e si marca
                    // BROWSABLE: così una pagina non può puntare un'Activity interna di
                    // un'altra app (o di questa) che non sia fatta per essere aperta da un link.
                    if (uri.scheme == "intent" || uri.scheme == "market") {
                        try {
                            val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                            intent.addCategory(Intent.CATEGORY_BROWSABLE)
                            intent.component = null
                            intent.selector = null
                            startActivity(intent)
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Intent.parseUri fallito: $e")
                            // Fallback: estrai package name e lancia direttamente
                            val pkg = url.substringAfter("package=").substringBefore(";").trim()
                            if (pkg.isNotEmpty()) {
                                val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                                if (launchIntent != null) startActivity(launchIntent)
                                else Log.w("MainActivity", "Pacchetto non trovato: $pkg")
                            }
                        }
                        return true
                    }

                    // Una pagina che non è nostra non deve girare dentro questa WebView: qui
                    // dentro trova AndroidBridge (Forziere, credenziali, file) come se fosse
                    // garsal.men. Un link verso un altro sito si apre quindi nel browser di
                    // sistema. Restano dentro Supabase, Enable Banking e i redirect. ⚠️ Si
                    // guarda anche DA DOVE si parte: il consenso bancario passa da Enable
                    // Banking alle pagine della banca e ci si muove dentro, e quel giro
                    // aperto a metà nel browser non tornerebbe più qui. Una pagina esterna
                    // ci si arriva solo da Supabase, Enable Banking o un redirect.
                    val host = uri.host?.lowercase() ?: ""
                    val daQui = view?.url?.let { Uri.parse(it).host?.lowercase() } ?: ""
                    if ((uri.scheme == "http" || uri.scheme == "https") &&
                        request?.isForMainFrame == true && request?.isRedirect != true &&
                        !hostNostro(host) && (daQui.isEmpty() || sitoNostro(daQui))
                    ) {
                        try {
                            val ext = Intent(Intent.ACTION_VIEW, uri)
                            ext.addCategory(Intent.CATEGORY_BROWSABLE)
                            ext.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            startActivity(ext)
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Nessun browser per $host: $e")
                        }
                        return true
                    }

                    return false
                }
            }

            // Gestisce alert() / confirm() dal JavaScript — senza questo vengono ignorati
            webChromeClient = object : WebChromeClient() {
                // ⚠️ Senza questo override navigator.geolocation viene negata in silenzio:
                // la pagina riceve un errore e nessuno chiede niente. Solo le nostre pagine;
                // il permesso Android si chiede la prima volta e poi lo ricorda il sistema.
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?, callback: GeolocationPermissions.Callback?
                ) {
                    val host = origin?.let { Uri.parse(it).host } ?: ""
                    val nostra = host == "garsal.men" || host.endsWith(".garsal.men") ||
                        host.endsWith(".pages.dev") || host == "localhost"
                    if (!nostra) { callback?.invoke(origin, false, false); return }
                    val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
                    val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
                    val concesso = ContextCompat.checkSelfPermission(this@MainActivity, fine) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(this@MainActivity, coarse) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (concesso) { callback?.invoke(origin, true, false); return }
                    geoCallback?.invoke(geoOrigine, false, false)
                    geoOrigine = origin
                    geoCallback = callback
                    geoPermesso.launch(arrayOf(fine, coarse))
                }

                override fun onJsAlert(
                    view: WebView?, url: String?, message: String?, result: JsResult?
                ): Boolean {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setMessage(message)
                        .setPositiveButton("OK") { _, _ -> result?.confirm() }
                        .setOnCancelListener { result?.cancel() }
                        .show()
                    return true
                }

                // Senza questo override input[type=file] è silenziosamente ignorato nel WebView
                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = callback

                    if (params?.isCaptureEnabled == true) {
                        // capture="environment" — apre direttamente la fotocamera
                        try {
                            val imgFile = File.createTempFile("cam_", ".jpg",
                                getExternalFilesDir(Environment.DIRECTORY_PICTURES))
                            val uri = FileProvider.getUriForFile(
                                this@MainActivity,
                                "${packageName}.fileprovider",
                                imgFile
                            )
                            cameraImageUri = uri
                            cameraLauncher.launch(uri)
                        } catch (e: Exception) {
                            Log.e("MainActivity", "Camera launch fallita: $e")
                            fileChooserCallback?.onReceiveValue(null)
                            fileChooserCallback = null
                        }
                    } else {
                        val accept = params?.acceptTypes?.firstOrNull() ?: "image/*"
                        fileChooserLauncher.launch(accept.ifEmpty { "image/*" })
                    }
                    return true
                }
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
            flush()
        }
    }

    /** Ritorna il fragment OAuth dalla Uri se schema e host corrispondono, altrimenti null. */
    private fun Uri.oauthFragment(): String? {
        if (scheme != OAUTH_CALLBACK_SCHEME || host != OAUTH_CALLBACK_HOST) return null
        val frag = fragment ?: toString().substringAfter('#', "")
        return frag.ifEmpty { null }
    }

    /** Escapa backslash e single quote per uso sicuro in stringa JS. */
    private fun String.jsEscape() = replace("\\", "\\\\").replace("'", "\\'")

    private fun showBiometricPrompt() {
        val biometricManager = BiometricManager.from(this)

        // BIOMETRIC_STRONG | DEVICE_CREDENTIAL lancia IllegalArgumentException su API < 30
        // (Android 9 e 10). Usiamo solo BIOMETRIC_STRONG sulle versioni precedenti.
        val authenticators = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_STRONG
        }

        if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            showApp()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                showApp()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                finish()
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
            }
        }

        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("AppSfera Web")
            .setSubtitle("Sblocca con impronta digitale o PIN")
            .setAllowedAuthenticators(authenticators)

        // Su API < 30, senza DEVICE_CREDENTIAL è obbligatorio impostare un pulsante negativo
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
            promptInfoBuilder.setNegativeButtonText("Annulla")
        }

        BiometricPrompt(this, executor, callback).authenticate(promptInfoBuilder.build())
    }

    private fun showApp() {
        webView.visibility = View.VISIBLE
        if (openMemoAfterAuth) {
            // Non resettare il flag qui — handleSharedImage chiamerà loadUrl(MEMO_URL)
            // quando l'OCR sarà pronto. Se l'OCR è già terminato, carichiamo subito.
            if (pendingOcrText != null) {
                openMemoAfterAuth = false
                webView.loadUrl(MEMO_URL)
            }
            // altrimenti il loadUrl(MEMO_URL) arriva dal callback OCR.
        } else {
            webView.loadUrl(urlDopoAuth ?: APP_URL)
            urlDopoAuth = null
        }
    }

    private fun scheduleNotifications() {
        val wm = WorkManager.getInstance(this)

        val habitWork = PeriodicWorkRequestBuilder<NotificationWorker>(24, TimeUnit.HOURS)
            .setInputData(workDataOf(
                "type" to "habit",
                "title" to "Habit Stack",
                "message" to "Hai completato le tue abitudini oggi? 💪"
            ))
            .setInitialDelay(delayUntil(hour = 20, minute = 0), TimeUnit.MILLISECONDS)
            .build()

        val taskWork = PeriodicWorkRequestBuilder<NotificationWorker>(24, TimeUnit.HOURS)
            .setInputData(workDataOf(
                "type" to "task",
                "title" to "Tasks",
                "message" to "Controlla i tuoi task di oggi 📋"
            ))
            .setInitialDelay(delayUntil(hour = 9, minute = 0), TimeUnit.MILLISECONDS)
            .build()

        val weightWork = PeriodicWorkRequestBuilder<NotificationWorker>(7, TimeUnit.DAYS)
            .setInputData(workDataOf(
                "type" to "weight",
                "title" to "Weight Quest",
                "message" to "Ricordati di registrare il tuo peso! ⚖️"
            ))
            .setInitialDelay(delayUntil(hour = 8, minute = 0), TimeUnit.MILLISECONDS)
            .build()

        wm.enqueueUniquePeriodicWork("habit_reminder", ExistingPeriodicWorkPolicy.KEEP, habitWork)
        wm.enqueueUniquePeriodicWork("task_reminder", ExistingPeriodicWorkPolicy.KEEP, taskWork)
        wm.enqueueUniquePeriodicWork("weight_reminder", ExistingPeriodicWorkPolicy.KEEP, weightWork)
    }

    private fun delayUntil(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.before(now)) target.add(Calendar.DAY_OF_MONTH, 1)
        return target.timeInMillis - now.timeInMillis
    }
}
