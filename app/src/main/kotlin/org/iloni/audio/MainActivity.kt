package org.iloni.audio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.iloni.audio.ui.PlaceholderScreen
import org.iloni.audio.ui.theme.AudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as AudioApplication).container
        setContent {
            AudioTheme {
                PlaceholderScreen(container.appInfo)
            }
        }
    }
}
