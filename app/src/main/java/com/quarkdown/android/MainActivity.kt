package com.quarkdown.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.quarkdown.android.ui.QuarkdownApp
import com.quarkdown.android.ui.theme.QuarkdownTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuarkdownTheme {
                QuarkdownApp()
            }
        }
    }
}
