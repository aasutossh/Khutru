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
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class SyncViewModel(private val c: AppContainer) : ViewModel() {
    val state = c.sync.state.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val codeSent = MutableStateFlow(false)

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

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Sync") })
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Khutru works fully offline. To use it on several phones or share accounts with family, connect your own free " +
                "Supabase project (see the setup guide in the source repository).", style = MaterialTheme.typography.bodyMedium)

            when {
                !s.configured -> Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Connect your project", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { vm.pasteInvite(clipboard.getText()?.text) { u, k -> url = u; key = k } }) { Text("Paste an invite") }
                        Text("Got an invite from family? Copy the whole message, then tap Paste an invite. Or enter your own project:",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(url, { url = it }, label = { Text("Project URL (https://….supabase.co)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(key, { key = it }, label = { Text("anon public key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Use the anon key only. Never paste the service_role key into an app.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                        Button(enabled = !busy && url.isNotBlank() && key.isNotBlank(), onClick = { vm.connect(url, key) }) { Text("Connect") }
                    }
                }
                !s.signedIn -> Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("2. Sign in", style = MaterialTheme.typography.titleMedium)
                        Text(s.url, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                        OutlinedButton(enabled = !busy && email.contains('@'), onClick = { vm.sendCode(email) }) { Text(if (codeSent) "Send again" else "Email me a code") }
                        if (codeSent) {
                            OutlinedTextField(code, { code = it.filter(Char::isDigit).take(10) }, label = { Text("Code from the email") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                            Button(enabled = !busy && code.length >= 6, onClick = { vm.verify(code) }) { Text("Sign in") }
                        }
                        TextButton(onClick = vm::disconnect) { Text("Use a different project") }
                    }
                }
                else -> Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Signed in as ${s.email}", style = MaterialTheme.typography.titleMedium)
                        Text(if (s.lastSyncAt > 0) "Last sync " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSyncAt)) else "Not synced yet")
                        s.lastError?.let { Text("Last error: $it", color = MaterialTheme.colorScheme.error) }
                        Text("Syncs every hour and shortly after you change something.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = vm::syncNow) { Text("Sync now") }
                            OutlinedButton(onClick = onFamily) { Text("Family") }
                            TextButton(enabled = !busy, onClick = vm::signOut) { Text("Sign out") }
                        }
                    }
                }
            }
            msg?.let { Text(it, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
