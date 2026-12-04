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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.settings.SecuritySettings
import app.khutru.KhutruApp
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
    if (biometricOnly) info.setAllowedAuthenticators(BIOMETRIC_WEAK).setNegativeButtonText("Use PIN")
    else info.setAllowedAuthenticators(AUTHENTICATORS)
    prompt.authenticate(info.build())
}

/** Full-screen cover shown while the app is locked: the phone's lock, or the Khutru PIN pad. */
@Composable
fun LockScreen(activity: FragmentActivity, security: SecuritySettings, onUnlocked: () -> Unit) {
    if (security.usesPin) { PinLockScreen(activity, security, onUnlocked); return }
    var error by remember { mutableStateOf<String?>(null) }
    val ask = { authenticate(activity, "Unlock Khutru") { ok, msg -> if (ok) onUnlocked() else error = msg } }
    LaunchedEffect(Unit) { ask() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Khutru is locked", style = MaterialTheme.typography.headlineSmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            Button(onClick = ask) { Text("Unlock") }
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
    val askBio = { authenticate(activity, "Unlock Khutru", biometricOnly = true) { ok, msg -> if (ok) onUnlocked() else msg?.let { message = it } } }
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
                else message = "Wrong PIN" + if (r.triesLeft in 1..2) ". ${r.triesLeft} ${if (r.triesLeft == 1) "try" else "tries"} before a pause." else ""
            }
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Enter your Khutru PIN", style = MaterialTheme.typography.titleLarge)
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(security.pinLength) { i ->
                    androidx.compose.foundation.layout.Box(Modifier.size(14.dp).pinDot(
                        if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
            Text(
                when {
                    waiting -> "Too many wrong tries. Try again in ${formatWait(waitUntil - now)}."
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
                                "bio" -> IconButton(onClick = askBio, modifier = mod) { Icon(Icons.Filled.Fingerprint, "Use fingerprint", Modifier.size(32.dp)) }
                                "del" -> IconButton(onClick = { pin = pin.dropLast(1) }, modifier = mod, enabled = pin.isNotEmpty()) {
                                    Icon(Icons.AutoMirrored.Filled.Backspace, "Delete")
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
            androidx.compose.material3.TextButton(onClick = { forgot = true }) { Text("Forgot PIN?") }
        }
    }
    if (forgot) androidx.compose.material3.AlertDialog(
        onDismissRequest = { forgot = false },
        title = { Text("Forgot your PIN?") },
        text = {
            Text("The PIN cannot be recovered, by design: not even the phone's own lock opens Khutru. " +
                "The only way in is to clear Khutru's data in Android settings (Apps → Khutru → Storage). " +
                "If you sync, sign in again afterwards and your entries come back; otherwise they are lost.")
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { forgot = false }) { Text("OK") } },
    )
}

private fun Modifier.pinDot(color: androidx.compose.ui.graphics.Color) =
    this.then(Modifier.background(color, androidx.compose.foundation.shape.CircleShape))

private fun formatWait(ms: Long): String {
    val s = ((ms + 999) / 1000).coerceAtLeast(1)
    return if (s < 60) "$s s" else "${(s + 59) / 60} min"
}

/** Two-step PIN entry (type, then repeat); [onSet] gets the new PIN. */
@Composable
fun SetPinDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val value = if (confirming) second else first
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirming) "Repeat the PIN" else "Choose a PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("4 to 6 digits. Asked when opening Khutru and after a minute away. It is separate from your phone's lock.",
                    style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    value, { v -> val d = v.filter(Char::isDigit).take(6); if (confirming) second = d else first = d; error = null },
                    singleLine = true, label = { Text("PIN") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                    isError = error != null, supportingText = { error?.let { Text(it) } },
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = value.length >= 4, onClick = {
                if (!confirming) { confirming = true; second = "" }
                else if (second == first) onSet(first)
                else { error = "The PINs do not match. Try again."; confirming = false; first = ""; second = "" }
            }) { Text(if (confirming) "Set PIN" else "Next") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Asks for the current Khutru PIN before a change; [onOk] runs when it is right. */
@Composable
fun CheckPinDialog(title: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = (LocalContext.current.applicationContext as KhutruApp).container
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.material3.OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(6); error = null }, singleLine = true,
                label = { Text("Current PIN") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                isError = error != null, supportingText = { error?.let { Text(it) } })
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = pin.length >= 4, onClick = {
                scope.launch {
                    val r = c.settings.checkPin(pin)
                    when {
                        r.ok -> onOk()
                        r.waitMs > 0 -> { error = "Too many wrong tries. Try again in ${formatWait(r.waitMs)}."; pin = "" }
                        else -> { error = "Wrong PIN"; pin = "" }
                    }
                }
            }) { Text("OK") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Security") })
    }) { inner ->
        Column(Modifier.padding(inner)) {
            ListItem(
                modifier = Modifier.toggleable(value = s.appLock, role = Role.Switch, onValueChange = { on ->
                    error = null
                    when {
                        on && available -> authenticate(activity, "Turn on app lock") { ok, msg ->
                            if (ok) scope.launch { c.settings.setAppLock(true) } else msg?.let { error = it } }
                        on -> settingPin = true // no phone lock: a Khutru PIN is the only way
                        else -> confirm("Turn off app lock") { scope.launch { c.settings.setAppLock(false); c.settings.clearPin() } }
                    }
                }),
                headlineContent = { Text("App lock") },
                supportingContent = { Text("Asked when opening Khutru, and after a minute away.") },
                trailingContent = {
                    Switch(s.appLock, null)
                },
            )
            if (s.appLock) {
                Text("Unlock with", Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                ListItem(
                    modifier = Modifier.selectable(selected = !s.usesPin, enabled = available && s.usesPin, role = Role.RadioButton) { confirm("Use phone lock") { scope.launch { c.settings.clearPin() } } },
                    leadingContent = { androidx.compose.material3.RadioButton(!s.usesPin, null, enabled = available) },
                    headlineContent = { Text("Phone lock") },
                    supportingContent = { Text(if (available) "Fingerprint, face or your phone's PIN" else "Your phone has no screen lock set") },
                )
                ListItem(
                    modifier = Modifier.selectable(selected = s.usesPin, enabled = !s.usesPin, role = Role.RadioButton) { settingPin = true },
                    leadingContent = { androidx.compose.material3.RadioButton(s.usesPin, null) },
                    headlineContent = { Text("Khutru PIN") },
                    supportingContent = { Text("A separate PIN, useful when family members know the phone's PIN") },
                )
                if (s.usesPin) {
                    ListItem(
                        modifier = Modifier.clickable { confirm("Change PIN") { settingPin = true } },
                        headlineContent = { Text("Change PIN") },
                    )
                    if (bioAvailable) ListItem(
                        modifier = Modifier.toggleable(value = s.pinBiometric, role = Role.Switch, onValueChange = { on -> scope.launch { c.settings.setPinBiometric(on) } }),
                        headlineContent = { Text("Fingerprint or face too") },
                        supportingContent = { Text("Unlock with a fingerprint or face; the PIN still works") },
                        trailingContent = { Switch(s.pinBiometric, null) },
                    )
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            ListItem(
                modifier = Modifier.toggleable(value = s.hideInRecents, role = Role.Switch, onValueChange = { on -> scope.launch { c.settings.setHideInRecents(on) } }),
                headlineContent = { Text("Hide in recent apps") },
                supportingContent = { Text("Blank preview in the app switcher. Also blocks screenshots.") },
                trailingContent = { Switch(s.hideInRecents, null) },
            )
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (settingPin) SetPinDialog(onDismiss = { settingPin = false }) { pin ->
        settingPin = false
        scope.launch { c.settings.setPin(pin); c.settings.setAppLock(true) }
    }
    pinThen?.let { (title, then) -> CheckPinDialog(title, onDismiss = { pinThen = null }) { pinThen = null; then() } }
}
