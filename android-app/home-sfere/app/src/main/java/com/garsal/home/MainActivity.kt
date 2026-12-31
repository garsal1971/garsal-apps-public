package com.garsal.home

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val vm: HomeViewModel by viewModels()

    /** Cresce a ogni pressione del tasto Home: la pagina torna sulle sfere. */
    private var tornaAlCentro by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        val barre = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = barre, navigationBarStyle = barre)
        super.onCreate(savedInstanceState)
        Log.i("HomeSfere", "Home Sfere v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")

        setContent {
            // Solo tema chiaro, come tutte le app della suite.
            MaterialTheme(colorScheme = lightColorScheme(primary = Colori.blu)) {
                val stato by vm.stato.collectAsStateWithLifecycle()
                HomeScreen(
                    stato = stato,
                    tornaAlCentro = tornaAlCentro,
                    azioni = Azioni(
                        apri = vm::apri,
                        apriSfera = vm::apriSfera,
                        apriAppSphere = vm::apriAppSphere,
                        apriScheda = vm::apriScheda,
                        cambiaPreferite = vm::cambiaPreferite,
                        salvaPosizioni = vm::salvaPosizioni,
                        scegliPerBarra = vm::scegliPerBarra,
                        mettiNelCassetto = vm::mettiNelCassetto,
                        apriPremi = vm::apriPremi,
                    ),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.alRitorno()
    }

    // Col tasto Home la Home è già aperta (singleTask) e l'intent arriva qui.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tornaAlCentro++
    }
}
