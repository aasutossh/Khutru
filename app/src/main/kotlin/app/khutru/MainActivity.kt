package app.khutru

import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.viewModels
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.capture.CaptureNotifier
import app.khutru.settings.AppearanceSettings
import app.khutru.settings.DisplaySettings
import app.khutru.settings.SecuritySettings
import app.khutru.ui.KhutruNav
import app.khutru.ui.components.Display
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.settings.LockScreen
import app.khutru.ui.theme.KhutruTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Unlock state lives in a ViewModel: kept across rotation, never across process death (no saved-state restore). */
class LockState : ViewModel() {
    var unlocked by mutableStateOf(false)
    var backgroundedAt = 0L
}

/** FragmentActivity because BiometricPrompt needs one. */
class MainActivity : FragmentActivity() {
    private val lock: LockState by viewModels()
    /** Route asked for by a notification; consumed by the nav host once shown. */
    private var openRoute by mutableStateOf<String?>(null)
    /** A family invite was shared to the app: show the join page even before first-run setup. */
    private var inviteArrived by mutableStateOf(false)
    /** The screen setup sent the user to (Join, Cashew, Sign in), while setup is not finished yet. */
    private var setupDetour by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openRoute = sharedInvite(intent) ?: intent.getStringExtra(CaptureNotifier.EXTRA_OPEN)
    }

    /**
     * A family invite shared to Khutru from a chat app: kept for the join page, which opens even on first run.
     * Other shared text is ignored.
     */
    private fun sharedInvite(intent: android.content.Intent?): String? {
        val text = when (intent?.action) {
            android.content.Intent.ACTION_SEND -> intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
            android.content.Intent.ACTION_VIEW -> intent.dataString // a join link tapped in a chat app or scanned by the camera
            else -> null
        } ?: return null
        // A join link: the join page opens on it, ready to sign in.
        app.khutru.data.JoinLink.parse(text)?.let { link ->
            app.khutru.ui.settings.IncomingInvite.link = link
            inviteArrived = true
            return app.khutru.ui.Routes.JOIN
        }
        if (intent?.action == android.content.Intent.ACTION_VIEW) {
            android.widget.Toast.makeText(this, app.khutru.ui.i18n.t("That link is incomplete. Ask for a new one."), android.widget.Toast.LENGTH_LONG).show()
            return null
        }
        val invite = app.khutru.data.Invite.parse(text)
        if (invite == null) {
            android.widget.Toast.makeText(this, app.khutru.ui.i18n.t("No Khutru invite found in that message."), android.widget.Toast.LENGTH_LONG).show()
            return null
        }
        // Kept in memory only: nothing is saved, and setup is marked done, only once the person taps Join.
        app.khutru.ui.settings.IncomingInvite.line = invite.line
        inviteArrived = true
        return app.khutru.ui.Routes.JOIN
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        startupMark("activity onCreate")
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRoute = sharedInvite(intent) ?: intent?.getStringExtra(CaptureNotifier.EXTRA_OPEN)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { if (!isChangingConfigurations) lock.backgroundedAt = SystemClock.elapsedRealtime() }
            override fun onStart(owner: LifecycleOwner) {
                if (lock.backgroundedAt != 0L && SystemClock.elapsedRealtime() - lock.backgroundedAt > RELOCK_AFTER_MS) lock.unlocked = false
                lock.backgroundedAt = 0L
            }
        })
        val container = (application as KhutruApp).container
        setContent {
            val appearance by container.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
            val displaySettings by container.settings.display.collectAsStateWithLifecycle(DisplaySettings())
            // Null until loaded, so nothing is shown before we know whether the lock is on.
            val security by remember { container.settings.security.map<SecuritySettings, SecuritySettings?> { it } }.collectAsStateWithLifecycle(null)
            val display = remember(displaySettings) { Display(displaySettings) }
            // The app's language: set before anything below reads a phrase, and the screen is rebuilt when it changes.
            app.khutru.ui.i18n.Lang.nepali = displaySettings.nepaliLanguage
            app.khutru.ui.i18n.Lang.devanagari = displaySettings.devanagariDigits
            // Launcher shortcuts in the app's language. Waits out start-up (and the default settings before the real
            // ones are read), then runs off the main thread.
            LaunchedEffect(displaySettings.nepaliLanguage) {
                kotlinx.coroutines.delay(1_500)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AppShortcuts.publish(this@MainActivity) }
            }
            val scope = rememberCoroutineScope()
            // A newer Khutru on GitHub: checked quietly each time the app is opened or comes back to the front (after
            // start-up settles, at most every 10 minutes); Home then offers it.
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
                if (container.updater.enabled) scope.launch {
                    kotlinx.coroutines.delay(3_000)
                    container.updater.check(everyMs = 10 * 60_000L)
                }
            }
            // While Khutru is on screen: every 2 minutes, a quiet look at what a sync would send and fetch; Home offers it.
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            LaunchedEffect(lifecycle) {
                lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                    kotlinx.coroutines.delay(5_000)
                    while (true) { container.sync.checkPending(); kotlinx.coroutines.delay(2 * 60_000L) }
                }
            }
            LaunchedEffect(security?.hideInRecents) {
                if (security?.hideInRecents == true) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            KhutruTheme(appearance, nepali = displaySettings.nepaliLanguage) {
                val sec = security ?: return@KhutruTheme
                androidx.compose.runtime.SideEffect { startupMark("settings read") }
                // Kept above the lock, so unlocking after a minute away returns to the same screen.
                val nav = androidx.navigation.compose.rememberNavController()
                // With the lock off the app counts as unlocked, so turning the lock on does not lock the user out at once.
                androidx.compose.runtime.SideEffect { if (!sec.appLock) lock.unlocked = true }
                // First run: setup, unless this phone already has accounts (an update, a restore or a sync).
                val onboarded by remember { container.settings.onboarded.map<Boolean, Boolean?> { it } }.collectAsStateWithLifecycle(null)
                var needsSetup by remember { mutableStateOf<Boolean?>(null) }
                LaunchedEffect(onboarded) {
                    val done = onboarded ?: return@LaunchedEffect
                    needsSetup = if (done) false else {
                        val hasAccounts = container.db.accounts().observeAll().first().any { !it.deleted }
                        if (hasAccounts) container.settings.setOnboarded()
                        !hasAccounts
                    }
                }
                if (needsSetup == null) return@KhutruTheme
                // Join, Cashew or Sign in picked during setup: setup is done once it brought accounts or a sign-in; going
                // Back to Home without either returns to the setup screen instead of an empty Home.
                setupDetour?.let { route ->
                    LaunchedEffect(route) {
                        var reached = false
                        nav.currentBackStackEntryFlow.collect { e ->
                            val r = e.destination.route
                            if (r == route) reached = true
                            else if (reached && r == app.khutru.ui.Routes.HOME) {
                                val hasAccounts = container.db.accounts().observeAll().first().any { !it.deleted }
                                if (hasAccounts || container.sync.state.first().signedIn) container.settings.setOnboarded() else needsSetup = true
                                setupDetour = null
                            }
                        }
                    }
                }
                if (sec.appLock && !lock.unlocked) {
                    LockScreen(this@MainActivity, sec) { lock.unlocked = true }
                    return@KhutruTheme
                }
                // Setup comes after the lock, so a locked app never shows it. A page picked in setup (Cashew, Join, Sign in)
                // opens under the setup screen, which stays on top until that page is fully in front: no blank or Home
                // frame shows between them.
                val showSetup = needsSetup == true && !inviteArrived
                var setupCover by remember { mutableStateOf(false) }
                if (setupCover) LaunchedEffect(Unit) {
                    val target = setupDetour
                    // The picked page itself on screen, alone: before the first navigation the list can lack Home too.
                    kotlinx.coroutines.withTimeoutOrNull(3_000) {
                        nav.visibleEntries.first { es -> es.any { it.destination.route == target } && es.none { it.destination.route == app.khutru.ui.Routes.HOME } }
                        // The page is drawn a frame after it counts as shown: let it reach the screen first.
                        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                    }
                    setupCover = false
                }
                val features by container.settings.features.collectAsStateWithLifecycle(app.khutru.settings.Features())
                val signedIn by remember { container.sync.state.map { it.signedIn }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
                // Pull down on a tab: send and fetch changes now, then say what happened.
                val refresh: (suspend () -> Unit)? = if (!signedIn) null else remember {
                    {
                        runCatching { container.sync.syncNow() }
                            .onSuccess { r -> app.khutru.ui.components.Notices.post(app.khutru.ui.i18n.t("Sent {0}, received {1}.", r.pushed, r.pulled)) }
                            .onFailure { e -> app.khutru.ui.components.Notices.post(e.message ?: app.khutru.ui.i18n.t("Something went wrong")) }
                        runCatching { container.people.ensureMe() }
                        container.updater.check(everyMs = 0)
                    }
                }
                // Which bills paid for others are paid back: every entry list marks them (see TxnRow).
                val owedBook by remember { container.owed.book }.collectAsStateWithLifecycle(app.khutru.data.OwedBook.EMPTY)
                // A phone set to very large text or display size blows every screen up past what fits. Keep at least
                // 360 dp of width (what the layouts are made for) and text at most 1.15× its size.
                val sysDensity = androidx.compose.ui.platform.LocalDensity.current
                val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
                val density = remember(sysDensity, widthDp) {
                    val shrink = if (widthDp in 1 until 360) widthDp / 360f else 1f
                    androidx.compose.ui.unit.Density(sysDensity.density * shrink, sysDensity.fontScale.coerceAtMost(1.15f))
                }
                CompositionLocalProvider(LocalDisplay provides display, app.khutru.settings.LocalFeatures provides features,
                    app.khutru.ui.components.LocalRefresh provides refresh, app.khutru.ui.txn.LocalOwedBook provides owedBook,
                    androidx.compose.ui.platform.LocalDensity provides density) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                        if (!showSetup) {
                            androidx.compose.runtime.SideEffect { startupMark("gates passed, nav composing") }
                            androidx.compose.runtime.key(displaySettings.nepaliLanguage, displaySettings.devanagariDigits) {
                                KhutruNav(
                                    onTogglePrivacy = { scope.launch { container.settings.setPrivacyMode(!displaySettings.privacyMode) } },
                                    openRoute = openRoute, onRouteOpened = { openRoute = null },
                                    nav = nav,
                                )
                            }
                        }
                        if (showSetup || setupCover) {
                            // While covering, it takes every touch so nothing reaches the page underneath.
                            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().then(
                                if (setupCover) androidx.compose.ui.Modifier.pointerInput(Unit) {
                                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                                } else androidx.compose.ui.Modifier)) {
                                app.khutru.ui.OnboardingScreen { end ->
                                    val route = when (end) {
                                        app.khutru.ui.SetupEnd.CASHEW -> app.khutru.ui.Routes.CASHEW
                                        app.khutru.ui.SetupEnd.JOIN -> app.khutru.ui.Routes.JOIN
                                        app.khutru.ui.SetupEnd.SIGN_IN -> app.khutru.ui.Routes.SYNC
                                        app.khutru.ui.SetupEnd.HOME -> null
                                    }
                                    if (route != null) { setupDetour = route; openRoute = route; setupCover = true }
                                    needsSetup = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val RELOCK_AFTER_MS = 60_000L
    }
}
