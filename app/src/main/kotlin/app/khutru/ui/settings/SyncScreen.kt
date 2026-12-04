package app.khutru.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.sync.SyncState
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KPromptSheet
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class SyncViewModel(private val c: AppContainer) : ViewModel() {
    val state = c.sync.state.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val codeSent = MutableStateFlow(false)
    /** Step-by-step setup: on when this screen opens with no project connected yet; null until known. */
    val guide = MutableStateFlow<Boolean?>(null)

    init { viewModelScope.launch { guide.value = !c.sync.state.first().configured } }

    private fun run(block: suspend () -> String?) = viewModelScope.launch {
        busy.value = true; message.value = null
        message.value = try { block() } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
        busy.value = false
    }

    fun connect(url: String, key: String) = run { c.sync.connect(url, key); "Connected. Now sign in with your email." }
    fun sendCode(email: String) = run { c.sync.sendCode(email); codeSent.value = true; "Code sent. Check your email." }
    fun verify(code: String) = run { val r = c.sync.verifyCode(code); codeSent.value = false; "Signed in. Sent ${r.pushed}, received ${r.pulled}." }
    fun syncNow() = run { val r = c.sync.syncNow(); "Sent ${r.pushed}, received ${r.pulled}." }
    fun signOut() = run { c.sync.signOut(); "Signed out. Your data stays on this phone." }
    fun disconnect() = run { c.sync.disconnect(); "Disconnected." }
    /** Fills the project from a pasted family invite and remembers its code for after sign-in. */
    fun pasteInvite(text: String?, fill: (String, String) -> Unit) = run {
        val inv = text?.let(app.khutru.data.Invite::parse) ?: return@run "No Khutru invite found. Copy the whole invite message first."
        fill(inv.url, inv.anonKey)
        c.settings.setPendingInvite(inv.code)
        "This invite connects to ${inv.host}. Whoever runs that project can read everything you sync there, so only " +
            "tap Connect if you trust them. Then sign in; you can join the family after that."
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { SyncViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(onBack: () -> Unit, onFamily: () -> Unit = {}, vm: SyncViewModel = viewModel(factory = SyncViewModel.Factory)) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val s by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val codeSent by vm.codeSent.collectAsStateWithLifecycle()
    var url by remember(s.url) { mutableStateOf(s.url) }
    var key by remember(s.anonKey) { mutableStateOf(s.anonKey) }
    var email by remember(s.email) { mutableStateOf(s.email.orEmpty()) }
    var code by remember { mutableStateOf("") }
    val guide by vm.guide.collectAsStateWithLifecycle()
    if (guide == null) return

    KPage(
        title = "Sync", onBack = onBack,
        subtitle = "Use Khutru on several phones or share with family, through your own free Supabase project",
        bottomBar = {
            when {
                !s.configured -> KBottomAction("Connect", enabled = !busy && url.isNotBlank() && key.isNotBlank(), onClick = { vm.connect(url, key) })
                !s.signedIn && !codeSent -> KBottomAction("Email me a code", enabled = !busy && email.contains('@'), onClick = { vm.sendCode(email) })
                !s.signedIn -> KBottomAction("Sign in", enabled = !busy && code.length >= 6, onClick = { vm.verify(code) },
                    secondary = "Send again" to { if (!busy && email.contains('@')) vm.sendCode(email) })
                else -> KBottomAction("Sync now", enabled = !busy, onClick = vm::syncNow)
            }
        },
    ) {
        // One list item: the setup prompt in front changes this page as the connection moves on, and an M3 Surface in a
        // lazy item that changes while deactivated crashed Compose ("visitAncestors called on an unattached node").
        item(key = "form") { Column {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        msg?.let { m -> KCard { Text(m, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) } }
        when {
            !s.configured -> {
                KCard {
                    KNavRow("Paste an invite", "Got one from family? Copy the whole message first.") {
                        vm.pasteInvite(clipboard.getText()?.text) { u, k -> url = u; key = k }
                    }
                }
                KSectionLabel("Or your own project")
                KCard { ProjectFields(url, { url = it }, key, { key = it }) }
                KCard { KNavRow("Set up step by step", "What sync does, then connect, sign in and family") { vm.guide.value = true } }
            }
            !s.signedIn -> {
                KCard {
                    KCardTitle("Sign in", s.url)
                    SignInFields(email, { email = it }, codeSent, code, { code = it.filter(Char::isDigit).take(10) })
                }
                KCard { KNavRow("Use a different project", onClick = vm::disconnect) }
            }
            else -> {
                KCard {
                    KCardTitle("Signed in as ${s.email}",
                        if (s.lastSyncAt > 0) "Last sync " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSyncAt)) else "Not synced yet")
                    s.lastError?.let { Text("Last error: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Text("Syncs every hour and shortly after you change something.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                KCard {
                    KNavRow("Family", "Share chosen accounts with family", onClick = onFamily)
                    KDivider()
                    KNavRow("Sign out", "Your data stays on this phone") { if (!busy) vm.signOut() }
                }
            }
        }
        } }
    }
    if (guide != true) return

    // The setup, one question at a time in front of the page. The question follows the connection (connect, then sign
    // in, then family); only the intro is kept here. The fields are the page's own, so closing keeps what was typed.
    var intro by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val step = when { !s.configured -> if (intro) 0 else 1; !s.signedIn -> 2; else -> 3 }
    val fam: FamilyViewModel? = if (step == 3) viewModel(factory = FamilyViewModel.Factory) else null
    val famUi = fam?.ui?.collectAsStateWithLifecycle()?.value
    val famMsg = fam?.message?.collectAsStateWithLifecycle()?.value
    val pending = fam?.pendingCode?.collectAsStateWithLifecycle()?.value
    if (fam != null) androidx.compose.runtime.LaunchedEffect(Unit) { fam.refresh() }
    val inFamily = famUi?.families.orEmpty()
    KPromptSheet(
        question = when (step) {
            0 -> "About sync"
            1 -> "Connect your project"
            2 -> if (codeSent) "Enter the code" else "Sign in"
            else -> "Share with family"
        },
        primaryLabel = when (step) {
            0 -> "Connect your project"
            1 -> "Connect"
            2 -> if (codeSent) "Sign in" else "Email me a code"
            else -> if (inFamily.isNotEmpty()) "Choose what to share" else "Just me for now"
        },
        onPrimary = {
            when (step) {
                0 -> intro = false
                1 -> vm.connect(url, key)
                2 -> if (codeSent) vm.verify(code) else vm.sendCode(email)
                else -> { vm.guide.value = false; if (inFamily.isNotEmpty()) onFamily() }
            }
        },
        onDismiss = { vm.guide.value = false },
        primaryEnabled = when (step) {
            1 -> !busy && url.isNotBlank() && key.isNotBlank()
            2 -> !busy && if (codeSent) code.length >= 6 else email.contains('@')
            else -> true
        },
    ) {
        if (busy || famUi?.loading == true) LinearProgressIndicator(Modifier.fillMaxWidth())
        (famMsg ?: msg)?.let { m -> Text(m, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
        when (step) {
            0 -> Text("Sync copies your entries to a free Supabase project, and whoever runs that project can read them.",
                style = MaterialTheme.typography.bodyLarge)
            1 -> {
                KNavRow("Paste an invite", "Got one from family? Copy the whole message first.") {
                    vm.pasteInvite(clipboard.getText()?.text) { u, k -> url = u; key = k }
                }
                ProjectFields(url, { url = it }, key, { key = it })
            }
            2 -> {
                Text(s.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SignInFields(email, { email = it }, codeSent, code, { code = it.filter(Char::isDigit).take(10) })
                if (codeSent) TextButton(onClick = { if (!busy && email.contains('@')) vm.sendCode(email) }) { Text("Send the code again") }
            }
            else -> if (fam != null && famUi != null && !famUi.loading) {
                if (inFamily.isNotEmpty()) Text("You're in " + inFamily.joinToString { it.name } +
                    ". Nothing of yours is shared yet: next, pick which accounts they can see.", style = MaterialTheme.typography.bodyMedium)
                else {
                    JoinCard(pending, fam::join)
                    CreateCard(fam::create)
                }
            }
        }
    }
}

/** The project's URL and anon key, with the warning never to use the service_role key. */
@Composable
private fun ProjectFields(url: String, onUrl: (String) -> Unit, key: String, onKey: (String) -> Unit) {
    OutlinedTextField(url, onUrl, label = { Text("Project URL") }, placeholder = { Text("https://….supabase.co") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    KField(key, onKey, "anon public key")
    Text("Use the anon key only. Never paste the service_role key into an app.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
    Text("Setup guide: see the source repository.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Email, then (once sent) the code from the email. */
@Composable
private fun SignInFields(email: String, onEmail: (String) -> Unit, codeSent: Boolean, code: String, onCode: (String) -> Unit) {
    OutlinedTextField(email, onEmail, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
    if (codeSent) OutlinedTextField(code, onCode, label = { Text("Code from the email") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}
