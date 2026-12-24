package app.khutru.ui.settings

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.heightIn
import app.khutru.settings.SecuritySettings
import app.khutru.KhutruApp
import app.khutru.ui.components.KCard
import app.khutru.ui.components.cardRow
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.launch

private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** Whether the phone has a fingerprint/face or a screen lock that can unlock Khutru. */
fun canLock(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

/** Fingerprint/face only (no phone PIN), for unlocking alongside a Khutru PIN. */
fun canUseBiometric(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

fun authenticate(activity: FragmentActivity, title: String, biometricOnly: Boolean = false, onResult: (Boolean, String?) -> Unit) {
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true, null)
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false,
            errString.toString().takeUnless { errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON || errorCode == BiometricPrompt.ERROR_USER_CANCELED })
    })
    val info = BiometricPrompt.PromptInfo.Builder().setTitle(title)
    if (biometricOnly) info.setAllowedAuthenticators(BIOMETRIC_WEAK).setNegativeButtonText(t("Use PIN"))
    else info.setAllowedAuthenticators(AUTHENTICATORS)
    prompt.authenticate(info.build())
}

/** Full-screen cover shown while the app is locked: the phone's lock, or the Khutru PIN pad. */
@Composable
fun LockScreen(activity: FragmentActivity, security: SecuritySettings, onUnlocked: () -> Unit) {
    if (security.usesPin) { PinLockScreen(activity, security, onUnlocked); return }
    var error by remember { mutableStateOf<String?>(null) }
    val ask = { authenticate(activity, t("Unlock Khutru")) { ok, msg -> if (ok) onUnlocked() else error = msg } }
    LaunchedEffect(Unit) { ask() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(t("Khutru is locked"), style = MaterialTheme.typography.headlineSmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            Button(onClick = ask) { Text(t("Unlock")) }
        }
    }
}

@Composable
private fun PinLockScreen(activity: FragmentActivity, security: SecuritySettings, onUnlocked: () -> Unit) {
    val c = (activity.application as KhutruApp).container
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var waitUntil by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var checking by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    val bio = remember { security.pinBiometric && canUseBiometric(activity) }
    // Only the user's own fingerprint/face (if they turned it on) is accepted besides the PIN; the phone's PIN is not,
    // since the Khutru PIN exists for people who share the phone's PIN. It also leaves the wrong-try count alone.
    val askBio = { authenticate(activity, t("Unlock Khutru"), biometricOnly = true) { ok, msg -> if (ok) onUnlocked() else msg?.let { message = it } } }
    LaunchedEffect(Unit) { if (bio) askBio() }
    LaunchedEffect(waitUntil) { while (System.currentTimeMillis() < waitUntil) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) }; now = System.currentTimeMillis() }
    val waiting = waitUntil > now
    fun type(d: Char) {
        if (waiting || checking || pin.length >= security.pinLength) return
        pin += d
        if (pin.length == security.pinLength) {
            checking = true
            scope.launch {
                val r = c.settings.checkPin(pin)
                checking = false
                if (r.ok) { onUnlocked(); return@launch }
                pin = ""
                if (r.waitMs > 0) { waitUntil = System.currentTimeMillis() + r.waitMs; message = null }
                else message = if (r.triesLeft in 1..2) tCount(r.triesLeft, "Wrong PIN. {0} try before a pause.", "Wrong PIN. {0} tries before a pause.")
                    else t("Wrong PIN")
            }
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(t("Enter your Khutru PIN"), style = MaterialTheme.typography.titleLarge)
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(security.pinLength) { i ->
                    androidx.compose.foundation.layout.Box(Modifier.size(14.dp).pinDot(
                        if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
            Text(
                when {
                    waiting -> t("Too many wrong tries. Try again in {0}.", formatWait(waitUntil - now))
                    else -> message ?: " "
                },
                color = if (waiting || message != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", if (bio) "bio" else "", "0", "del")
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                keys.chunked(3).forEach { row ->
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        row.forEach { k ->
                            val mod = Modifier.size(72.dp)
                            when (k) {
                                "" -> androidx.compose.foundation.layout.Spacer(mod)
                                "bio" -> IconButton(onClick = askBio, modifier = mod) { Icon(Icons.Filled.Fingerprint, t("Use fingerprint"), Modifier.size(32.dp)) }
                                "del" -> IconButton(onClick = { pin = pin.dropLast(1) }, modifier = mod, enabled = pin.isNotEmpty()) {
                                    Icon(Icons.AutoMirrored.Filled.Backspace, t("Delete"))
                                }
                                else -> androidx.compose.material3.FilledTonalButton(onClick = { type(k[0]) }, modifier = mod, enabled = !waiting,
                                    shape = androidx.compose.foundation.shape.CircleShape, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                    Text(k, style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                        }
                    }
                }
            }
            androidx.compose.material3.TextButton(onClick = { forgot = true }) { Text(t("Forgot PIN?")) }
        }
    }
    if (forgot) app.khutru.ui.components.KSheet(t("Forgot your PIN?"), onDismiss = { forgot = false },
        primaryLabel = t("Got it"), onPrimary = { forgot = false }) {
        Text(t("The PIN cannot be recovered, by design: not even the phone's own lock opens Khutru. " +
            "The only way in is to clear Khutru's data in Android settings (Apps → Khutru → Storage). " +
            "If you sync, sign in again afterwards and your entries come back; otherwise they are lost."),
            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun Modifier.pinDot(color: androidx.compose.ui.graphics.Color) =
    this.then(Modifier.background(color, androidx.compose.foundation.shape.CircleShape))

private fun formatWait(ms: Long): String {
    val s = ((ms + 999) / 1000).coerceAtLeast(1)
    return if (s < 60) t("{0} s", s) else t("{0} min", (s + 59) / 60)
}

/** Two-step PIN entry (type, then repeat); [onSet] gets the new PIN. */
@Composable
fun SetPinDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val value = if (confirming) second else first
    // The sheet's button lets go of the field; take it back for the next step so the keypad stays up.
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(confirming, error) { if (confirming || error != null) focus.requestFocus() }
    app.khutru.ui.components.KSheet(
        title = if (confirming) t("Repeat the PIN") else t("Choose a PIN"),
        onDismiss = onDismiss,
        primaryLabel = if (confirming) t("Set PIN") else t("Next"),
        primaryEnabled = value.length >= 4,
        onPrimary = {
            if (!confirming) { confirming = true; second = "" }
            else if (second == first) onSet(first)
            else { error = t("The PINs do not match. Try again."); confirming = false; first = ""; second = "" }
        },
    ) {
        Text(t("4 to 6 digits, separate from your phone's lock."), Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.OutlinedTextField(
            value, { v -> val d = v.filter(Char::isDigit).take(6); if (confirming) second = d else first = d; error = null },
            Modifier.fillMaxWidth().focusRequester(focus),
            singleLine = true, label = { Text("PIN") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
            isError = error != null, supportingText = { error?.let { Text(it) } },
        )
    }
}

/** Asks for the current Khutru PIN before a change; [onOk] runs when it is right. */
@Composable
fun CheckPinDialog(title: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = (LocalContext.current.applicationContext as KhutruApp).container
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // The sheet's button lets go of the field; after a wrong PIN take it back so the keypad stays up.
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(error) { if (error != null) focus.requestFocus() }
    app.khutru.ui.components.KSheet(title, onDismiss = onDismiss, primaryLabel = t("Continue"), primaryEnabled = pin.length >= 4, onPrimary = {
        scope.launch {
            val r = c.settings.checkPin(pin)
            when {
                r.ok -> onOk()
                r.waitMs > 0 -> { error = t("Too many wrong tries. Try again in {0}.", formatWait(r.waitMs)); pin = "" }
                else -> { error = t("Wrong PIN"); pin = "" }
            }
        }
    }) {
        androidx.compose.material3.OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(6); error = null },
            Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
            label = { Text(t("Current PIN")) },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
            isError = error != null, supportingText = { error?.let { Text(it) } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityScreen(onBack: () -> Unit) {
    val activity = LocalContext.current as FragmentActivity
    val c = (activity.application as KhutruApp).container
    val s by c.settings.security.collectAsStateWithLifecycle(SecuritySettings())
    val scope = rememberCoroutineScope()
    val available = remember { canLock(activity) }
    val bioAvailable = remember { canUseBiometric(activity) }
    var error by remember { mutableStateOf<String?>(null) }
    var settingPin by remember { mutableStateOf(false) }
    /** What to do once the current PIN is confirmed. */
    var pinThen by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    /** Confirms the user can unlock with the current method, then runs [then]. */
    fun confirm(title: String, then: () -> Unit) {
        if (s.usesPin) pinThen = title to then
        else authenticate(activity, title) { ok, msg -> if (ok) then() else msg?.let { error = it } }
    }
    KPage(title = t("Security"), onBack = onBack) {
        item(key = "lock") {
            KCard {
                KToggleRow(t("App lock"), s.appLock, { on ->
                    error = null
                    when {
                        on && available -> authenticate(activity, t("Turn on app lock")) { ok, msg ->
                            if (ok) scope.launch { c.settings.setAppLock(true) } else msg?.let { error = it } }
                        on -> settingPin = true // no phone lock: a Khutru PIN is the only way
                        else -> confirm(t("Turn off app lock")) { scope.launch { c.settings.setAppLock(false); c.settings.clearPin() } }
                    }
                }, subtitle = t("Asked when opening Khutru, and after a minute away"))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (s.appLock) {
            item(key = "unlock-label") { KSectionLabel(t("Unlock with")) }
            item(key = "unlock") {
                KCard {
                    UnlockOption(t("Phone lock"), if (available) t("Fingerprint, face or your phone's PIN") else t("Your phone has no screen lock set"),
                        selected = !s.usesPin, enabled = available && s.usesPin, radioEnabled = available) {
                        confirm(t("Use phone lock")) { scope.launch { c.settings.clearPin() } }
                    }
                    KDivider()
                    UnlockOption(t("Khutru PIN"), t("A separate PIN, for when family know the phone's PIN"),
                        selected = s.usesPin, enabled = !s.usesPin) { settingPin = true }
                    if (s.usesPin) {
                        KDivider()
                        KNavRow(t("Change PIN")) { confirm(t("Change PIN")) { settingPin = true } }
                        if (bioAvailable) {
                            KDivider()
                            KToggleRow(t("Fingerprint or face too"), s.pinBiometric, { on -> scope.launch { c.settings.setPinBiometric(on) } },
                                subtitle = t("The PIN still works"))
                        }
                    }
                }
            }
        }
        item(key = "privacy-label") { KSectionLabel(t("Privacy")) }
        item(key = "privacy") {
            KCard {
                KToggleRow(t("Hide in recent apps"), s.hideInRecents, { on -> scope.launch { c.settings.setHideInRecents(on) } },
                    subtitle = t("Blank preview in the app switcher. Also blocks screenshots."))
            }
        }
    }
    if (settingPin) SetPinDialog(onDismiss = { settingPin = false }) { pin ->
        settingPin = false
        scope.launch { c.settings.setPin(pin); c.settings.setAppLock(true) }
    }
    pinThen?.let { (title, then) -> CheckPinDialog(title, onDismiss = { pinThen = null }) { pinThen = null; then() } }
}

/** One way to unlock, as a whole-row radio choice. */
@Composable
private fun UnlockOption(title: String, subtitle: String, selected: Boolean, enabled: Boolean, radioEnabled: Boolean = true, onClick: () -> Unit) {
    // A card row: the pressed area runs to the card's edges, the content stays aligned with the card.
    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 52.dp).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.RadioButton(selected, null, enabled = radioEnabled)
    }
}
