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
        // Traiter l'intent uniquement à la première création (pas à la rotation)
        // pour éviter de recharger le document et d'écraser les modifications.
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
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

    private fun handleIntent(intent: Intent) {
        val uri: Uri? = intent.data
        if (uri != null) {
            DocumentIntentBus.offer(uri.toString())
            return
        }
        // ACTION_SEND : texte brut partagé (pas d'URI).
        if (intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                DocumentIntentBus.offerSharedText(sharedText)
            }
        }
    }
}
