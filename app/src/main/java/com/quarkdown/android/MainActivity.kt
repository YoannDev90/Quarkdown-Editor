package com.quarkdown.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.quarkdown.android.document.DocumentIntentBus
import com.quarkdown.android.ui.QuarkdownApp
import com.quarkdown.android.ui.theme.QuarkdownTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            QuarkdownTheme {
                QuarkdownApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * Extrait l'URI d'un intent VIEW/EDIT/SEND et la transmet au ViewModel
     * via [DocumentIntentBus] (canal asynchrone, gère les intents répétés
     * et le cold start grâce au replay).
     */
    private fun handleIntent(intent: Intent) {
        val uri: Uri? = intent.data
        if (uri != null) {
            DocumentIntentBus.offer(uri.toString())
        }
        // ACTION_SEND (text/plain) : le texte partagé est disponible via
        // EXTRA_TEXT. La prise en charge du contenu partagé (non-URI) est
        // laissée pour une itération ultérieure.
    }
}
