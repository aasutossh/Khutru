package app.khutru.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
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
import app.khutru.ui.i18n.t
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
    private fun run(block: suspend () -> String?) = viewModelScope.launch {
        busy.value = true; message.value = null
        message.value = try { block() } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
        busy.value = false
    }

    fun connect(url: String, key: String) = run { c.sync.connect(url, key); t("Connected. Now sign in with your email.") }
    /** A pasted or scanned sign-in link (or invite): connects to its project, ready for the email. */
    fun readLink(text: String?) {
        val link = text?.let(app.khutru.data.ProjectLink::parse)
        if (link == null) { message.value = t("No Khutru sign-in link found. Copy the whole message first."); return }
        connect(link.url, link.key)
    }
    fun updateKey(key: String) = run { c.sync.updateKey(key); t("Key updated.") }
    fun sendCode(email: String) = run { c.sync.sendCode(email); codeSent.value = true; t("Code sent. Check your email.") }
    fun verify(code: String) = run { val r = c.sync.verifyCode(code); codeSent.value = false; t("Signed in. Sent {0}, received {1}.", r.pushed, r.pulled) }
    fun syncNow() = run { val r = c.sync.syncNow(); t("Sent {0}, received {1}.", r.pushed, r.pulled) }
    fun signOut() = run { c.sync.signOut(); t("Signed out. Your data stays on this phone.") }
    fun disconnect() = run { c.sync.disconnect(); t("Disconnected.") }
    fun addEmail(email: String) = run { c.sync.addEmail(email); t("Code sent. Check your email.") }
    fun confirmEmail(code: String) = run { c.sync.confirmEmail(code); t("Email added. You can now sign in on any phone with it.") }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { SyncViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(onBack: () -> Unit, onFamily: () -> Unit = {}, onJoin: () -> Unit = {}, vm: SyncViewModel = viewModel(factory = SyncViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val codeSent by vm.codeSent.collectAsStateWithLifecycle()
    var url by remember(s.url) { mutableStateOf(s.url) }
    var key by remember(s.anonKey) { mutableStateOf(s.anonKey) }
    var newKey by remember(s.anonKey) { mutableStateOf("") }
    var email by remember(s.email, s.pendingEmail) { mutableStateOf(s.pendingEmail ?: s.email.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var confirmSignOut by remember { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // Signed in with a family member link: that link is the sign-in, on any phone.
    val memberLink = s.memberLink?.let(app.khutru.data.MemberLink::parse)
    val linkAccount = app.khutru.data.MemberLink.isLinkAccount(s.email)
    if (showLink && s.configured) {
        if (memberLink != null) MemberLinkSheet(memberLink) { showLink = false }
        else SignInLinkSheet(app.khutru.data.ProjectLink(s.url, s.anonKey)) { showLink = false }
    }
    // A scanned or pasted member link signs straight in on the join page; anything else is a project link.
    val readAny: (String?) -> Unit = { text ->
        val m = text?.let(app.khutru.data.MemberLink::parse)
        if (m != null) { IncomingInvite.member = m; onJoin() } else vm.readLink(text)
    }
    val signBackIn: () -> Unit = { memberLink?.let { IncomingInvite.member = it; onJoin() } }
    if (confirmSignOut) app.khutru.ui.components.KConfirmSheet(
        title = t("Sign out without an email?"), confirmLabel = t("Sign out"),
        onConfirm = { confirmSignOut = false; vm.signOut() }, onDismiss = { confirmSignOut = false },
        body = t("This account has no email, so you can't sign back in to it. Entries stay on this phone, but they stop syncing. Add an email first to keep them."),
    )

    KPage(
        title = t("Sync"), onBack = onBack,
        subtitle = t("Through your own free Supabase project"),
        bottomBar = {
            when {
                !s.configured -> KBottomAction(t("Connect"), enabled = !busy && url.isNotBlank() && key.isNotBlank(), onClick = { vm.connect(url, key) })
                !s.signedIn && memberLink != null -> KBottomAction(t("Sign back in"), enabled = !busy, onClick = signBackIn)
                !s.signedIn && !codeSent -> KBottomAction(t("Email me a code"), enabled = !busy && email.contains('@'), onClick = { vm.sendCode(email) })
                !s.signedIn -> KBottomAction(t("Sign in"), enabled = !busy && code.length >= 6, onClick = { vm.verify(code) },
                    secondary = t("Send again") to { if (!busy && email.contains('@')) vm.sendCode(email) })
                else -> KBottomAction(t("Sync now"), enabled = !busy, onClick = vm::syncNow)
            }
        },
    ) {
        // One list item: the setup prompt in front changes this page as the connection moves on, and an M3 Surface in a
        // lazy item that changes while deactivated crashed Compose ("visitAncestors called on an unattached node").
        item(key = "form") { Column {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        msg?.let { m -> KCard { Text(m, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) } }
        when {
            // Two fields and Connect, right on the page: no step-by-step sheet for something this short.
            !s.configured -> {
                Text(t("Sync copies your entries to a free Supabase project, and whoever runs that project can read them."),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // A new phone of someone who already syncs: the link from their old phone fills in the project.
                KSectionLabel(t("Already use Khutru?"))
                KCard {
                    KNavRow(t("Scan the QR code"), t("On your old phone: More → Sync → Sign in on another phone"),
                        icon = Icons.Filled.QrCodeScanner) {
                        scanQr(context, readAny) { vm.message.value = it }
                    }
                    KDivider()
                    KNavRow(t("Paste sign-in link"), t("Or a family invite. Copy the whole message first"),
                        icon = Icons.Filled.ContentPaste) { readAny(clipboard.getText()?.text) }
                }
                KSectionLabel(t("New here?"))
                KCard {
                    KNavRow(t("Join my family"), t("Someone invited you: join with their invite"), onClick = onJoin)
                }
                KSectionLabel(t("Or your own project"))
                KCard { ProjectFields(url, { url = it }, key, { key = it }) }
            }
            !s.signedIn && memberLink != null -> {
                KCard { KCardTitle(t("Signed out"), t("Tap Sign back in: your family link signs you in again.")) }
                KCard { KNavRow(t("Use a different project"), onClick = vm::disconnect) }
            }
            !s.signedIn -> {
                KCard {
                    KCardTitle(t("Sign in"), s.url)
                    SignInFields(email, { email = it }, codeSent, code, { code = it.filter(Char::isDigit).take(10) })
                }
                KCard { KNavRow(t("Use a different project"), onClick = vm::disconnect) }
            }
            else -> {
                if (s.anonymous) KCard {
                    KCardTitle(t("Add your email to keep your data"),
                        t("You joined without an email. Add one, and you can sign in again on a new phone and keep everything."))
                    SignInFields(email, { email = it }, s.pendingEmail != null, code, { code = it.filter(Char::isDigit).take(10) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (s.pendingEmail == null) Button(enabled = !busy && email.contains('@'), onClick = { vm.addEmail(email) }) { Text(t("Email me a code")) }
                        else {
                            Button(enabled = !busy && code.length >= 6, onClick = { vm.confirmEmail(code) }) { Text(t("Add email")) }
                            TextButton(enabled = !busy && email.contains('@'), onClick = { vm.addEmail(email) }) { Text(t("Send again")) }
                        }
                    }
                }
                KCard {
                    KCardTitle(if (s.anonymous) t("Signed in without an email") else if (linkAccount) t("Signed in with your family link") else t("Signed in as {0}", s.email),
                        if (s.lastSyncAt > 0) t("Last sync {0}", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSyncAt))) else t("Not synced yet"))
                    s.lastError?.let { Text(t("Last error: {0}", it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
                if (s.legacyKey) KCard {
                    KCardTitle(t("Update your project key"),
                        t("Supabase turns off the old anon key in early 2027. Paste the publishable key from Project Settings → API Keys. Family members: open a new invite from the owner instead."))
                    KField(newKey, { newKey = it }, t("Publishable key"), placeholder = "sb_publishable_…")
                    Button(enabled = !busy && newKey.trim().startsWith("sb_publishable_"), onClick = { vm.updateKey(newKey) }) { Text(t("Save key")) }
                }
                KCard {
                    KNavRow(t("Family"), onClick = onFamily)
                    KDivider()
                    KNavRow(t("Sign in on another phone"), if (s.anonymous || (linkAccount && memberLink == null)) t("Add your email first") else t("QR code or link for your new phone")) {
                        if (s.anonymous || (linkAccount && memberLink == null)) vm.message.value = t("Add your email first: a new phone signs in with it.") else showLink = true
                    }
                    KDivider()
                    KNavRow(t("Sign out"), if (s.anonymous) t("Without an email you can't sign back in to this account") else t("Your data stays on this phone")) {
                        if (!busy) { if (s.anonymous) confirmSignOut = true else vm.signOut() }
                    }
                }
            }
        }
        } }
    }
}


/** The project's URL and publishable key, with the warning never to use the service_role key. */
@Composable
private fun ProjectFields(url: String, onUrl: (String) -> Unit, key: String, onKey: (String) -> Unit) {
    OutlinedTextField(url, onUrl, label = { Text(t("Project URL")) }, placeholder = { Text("https://….supabase.co") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    KField(key, onKey, t("Publishable key"), placeholder = "sb_publishable_…")
    Text(t("Use the publishable key. Never paste a secret or service_role key into an app."), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
    Text(t("Setup guide: see the source repository."), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Email, then (once sent) the code from the email. */
@Composable
internal fun SignInFields(email: String, onEmail: (String) -> Unit, codeSent: Boolean, code: String, onCode: (String) -> Unit,
                          enabled: Boolean = true) {
    OutlinedTextField(email, onEmail, label = { Text(t("Email")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = enabled,
        shape = MaterialTheme.shapes.small, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
    if (codeSent) OutlinedTextField(code, onCode, label = { Text(t("Code from the email")) }, enabled = enabled,
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}


/** A family member's own link, shown again on their phone: scanning or tapping it signs in on a new phone. */
@Composable
private fun MemberLinkSheet(link: app.khutru.data.MemberLink, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    app.khutru.ui.components.KSheet(t("Sign in on another phone"), onDismiss = onDismiss, primaryLabel = t("Send the link"),
        onPrimary = {
            context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link.message()), t("Sign in on another phone")))
        }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QrCode(link.link, Modifier.size(240.dp))
            Text(t("On the new phone: install Khutru, then scan this with the camera or tap the link."), style = MaterialTheme.typography.bodyMedium)
            Text(t("This link is your sign-in. Don't share it with anyone else."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** On a signed-in phone: the project as a QR code and a message, for signing in on a new phone with the same email. */
@Composable
private fun SignInLinkSheet(link: app.khutru.data.ProjectLink, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    app.khutru.ui.components.KSheet(t("Sign in on another phone"), onDismiss = onDismiss, primaryLabel = t("Send the link"),
        onPrimary = {
            context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link.message()), t("Sign in on another phone")))
        }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QrCode(link.line, Modifier.size(240.dp))
            Text(t("On the new phone: Khutru → I already use Khutru → Scan. Then sign in with your email."), style = MaterialTheme.typography.bodyMedium)
            Text(t("The link only says which server to use. Signing in still needs the code sent to your email."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
