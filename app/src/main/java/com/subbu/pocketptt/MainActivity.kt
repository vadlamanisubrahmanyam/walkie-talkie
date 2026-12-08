package com.subbu.pocketptt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.subbu.pocketptt.ui.ChannelScreen
import com.subbu.pocketptt.ui.HomeScreen
import com.subbu.pocketptt.ui.NameScreen

val Accent = Color(0xFFFF8A3D)
val Bg = Color(0xFF14212B)
val Panel = Color(0xFF1E2E3A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    onPrimary = Color.Black,
                    background = Bg,
                    surface = Bg,
                    surfaceVariant = Panel,
                    surfaceContainer = Panel,
                    surfaceContainerHigh = Panel,
                ),
            ) {
                var name by remember { mutableStateOf(prefs.userName) }
                // Re-open the live channel when coming back from the notification.
                var open by remember { mutableStateOf(Radio.state.value.channel) }
                when {
                    name.isBlank() -> NameScreen(initial = "") { prefs.userName = it; name = prefs.userName }
                    open != null -> ChannelScreen(open!!, prefs, onBack = { open = null })
                    else -> HomeScreen(prefs, name, onRename = { prefs.userName = it; name = prefs.userName }, onOpen = { open = it })
                }
            }
        }
    }
}
