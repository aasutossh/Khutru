package app.khutru

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.DisplaySettings
import app.khutru.ui.KhutruNav
import app.khutru.ui.components.Display
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.theme.KhutruTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as KhutruApp).container
        setContent {
            val appearance by container.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            val displaySettings by container.settings.display.collectAsStateWithLifecycle(DisplaySettings())
            val display = remember(displaySettings) { Display(displaySettings) }
            val scope = rememberCoroutineScope()
            KhutruTheme(appearance) {
                CompositionLocalProvider(LocalDisplay provides display) {
                    KhutruNav(onTogglePrivacy = {
                        scope.launch { container.settings.setPrivacyMode(!displaySettings.privacyMode) }
                    })
                }
            }
        }
    }
}
