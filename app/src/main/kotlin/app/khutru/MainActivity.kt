package app.khutru

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.DisplaySettings
import app.khutru.settings.SecuritySettings
import app.khutru.ui.KhutruNav
import app.khutru.ui.components.Display
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.settings.LockScreen
import app.khutru.ui.theme.KhutruTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** FragmentActivity because BiometricPrompt needs one. */
class MainActivity : FragmentActivity() {
    /** Unlocked state survives rotation; a fresh process starts locked. */
    private var unlocked by mutableStateOf(false)
    private var backgroundedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        unlocked = savedInstanceState?.getBoolean(KEY_UNLOCKED) ?: false
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { backgroundedAt = SystemClock.elapsedRealtime() }
            override fun onStart(owner: LifecycleOwner) {
                if (backgroundedAt != 0L && SystemClock.elapsedRealtime() - backgroundedAt > RELOCK_AFTER_MS) unlocked = false
            }
        })
        val container = (application as KhutruApp).container
        setContent {
            val appearance by container.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            val displaySettings by container.settings.display.collectAsStateWithLifecycle(DisplaySettings())
            // Null until loaded, so nothing is shown before we know whether the lock is on.
            val security by remember { container.settings.security.map<SecuritySettings, SecuritySettings?> { it } }.collectAsStateWithLifecycle(null)
            val display = remember(displaySettings) { Display(displaySettings) }
            val scope = rememberCoroutineScope()
            LaunchedEffect(security?.hideInRecents) {
                if (security?.hideInRecents == true) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            KhutruTheme(appearance) {
                val sec = security ?: return@KhutruTheme
                if (sec.appLock && !unlocked) {
                    LockScreen(this@MainActivity) { unlocked = true }
                    return@KhutruTheme
                }
                CompositionLocalProvider(LocalDisplay provides display) {
                    KhutruNav(onTogglePrivacy = {
                        scope.launch { container.settings.setPrivacyMode(!displaySettings.privacyMode) }
                    })
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_UNLOCKED, unlocked)
    }

    private companion object {
        const val KEY_UNLOCKED = "unlocked"
        const val RELOCK_AFTER_MS = 60_000L
    }
}
