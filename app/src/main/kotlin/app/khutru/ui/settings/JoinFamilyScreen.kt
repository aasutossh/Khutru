package app.khutru.ui.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.KhutruApp
import app.khutru.data.Invite
import app.khutru.sync.SyncState
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** An invite shared to Khutru from another app, held in memory until the join page takes it. */
object IncomingInvite { @Volatile var line: String? = null; @Volatile var member: app.khutru.data.MemberLink? = null }

class JoinFamilyViewModel(private val c: AppContainer) : ViewModel() {
    val sync = c.sync.state.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())
    val invite = MutableStateFlow<Invite?>(null)
    /** A member's personal link: signs in and joins with no typing. */
    val member = MutableStateFlow<app.khutru.data.MemberLink?>(null)
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    /** The family's name once joined. */
    val joined = MutableStateFlow<String?>(null)

    /** Accounts on this phone that joining would upload to the invite's server (none when already signed in there). */
    val localAccounts = MutableStateFlow(0)

    init {
        IncomingInvite.line?.let(Invite::parse)?.let { invite.value = it }
        IncomingInvite.line = null
        IncomingInvite.member?.let { member.value = it }
        IncomingInvite.member = null
        viewModelScope.launch {
            val s = c.sync.state.first()
            localAccounts.value = if (s.signedIn) 0 else c.db.accounts().observeAll().first().count { !it.deleted && app.khutru.sync.SyncEngine.isUuid(it.id) }
            // One tap: the link was the tap. Only entries already on this phone wait for an explicit Join.
            if (member.value != null && localAccounts.value == 0) joinLink()
        }
    }

    fun joinLink() {
        val link = member.value ?: return
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true; message.value = null
            try {
                val family = c.family.joinWithLink(link)
                c.settings.setOnboarded()
                joined.value = family
            } catch (e: Exception) {
                message.value = e.message ?: t("Something went wrong")
            }
            busy.value = false
        }
    }

    fun read(text: String?) {
        text?.let(app.khutru.data.MemberLink::parse)?.let { link ->
            message.value = null; member.value = link
            if (localAccounts.value == 0) joinLink()
            return
        }
        val inv = text?.let(Invite::parse)
        if (inv == null) { message.value = t("No Khutru invite found. Copy the whole invite message first."); return }
        message.value = null; invite.value = inv
    }

    fun clear() { invite.value = null; member.value = null; message.value = null; codeSent.value = false }

    /** The email the sign-in code went to; joining asks for it unless this phone is already signed in to the invite's project. */
    val codeSent = MutableStateFlow(false)

    fun needsEmail(inv: Invite, s: SyncState) = !s.signedIn || s.url != inv.url

    fun sendCode(email: String) {
        val inv = invite.value ?: return
        viewModelScope.launch {
            busy.value = true; message.value = null
            try {
                val s = c.sync.state.first()
                if (s.signedIn && s.url != inv.url) throw app.khutru.sync.SyncException(t("This phone already syncs with another project. Sign out in More → Sync first."))
                if (!s.configured || s.url != inv.url || s.anonKey != inv.anonKey) c.sync.connect(inv.url, inv.anonKey)
                c.sync.sendCode(email)
                codeSent.value = true
            } catch (e: Exception) {
                message.value = e.message ?: t("Something went wrong")
            }
            busy.value = false
        }
    }

    fun join(name: String, code: String) {
        val inv = invite.value ?: return
        viewModelScope.launch {
            busy.value = true; message.value = null
            try {
                // Signing in with the emailed code first: the account then has that email, so it can sign in again anywhere.
                if (needsEmail(inv, c.sync.state.first())) { c.sync.verifyCode(code); codeSent.value = false }
                val family = c.family.joinWithInvite(inv, name)
                c.settings.setOnboarded()
                joined.value = family
            } catch (e: Exception) {
                message.value = e.message ?: t("Something went wrong")
            }
            busy.value = false
        }
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { JoinFamilyViewModel(container()) } } }
}

/** Opens Play services' QR scanner (no camera permission needed) and hands back what it read. */
fun scanQr(context: Context, onText: (String) -> Unit, onFail: (String) -> Unit) {
    val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
    com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { code -> code.rawValue?.let(onText) }
        .addOnFailureListener { onFail(t("Google Play is still getting the scanner ready. Try again in a minute, or paste the invite message.")) }
}

/**
 * The invited person's whole setup on one page: get the invite (scan, paste or shared from a chat app), type a
 * name and email, type the emailed code, tap Join. The account has the email from the start, so the person can sign
 * in again on any phone.
 */
@Composable
fun JoinFamilyScreen(onBack: () -> Unit, onJoined: () -> Unit, vm: JoinFamilyViewModel = viewModel(factory = JoinFamilyViewModel.Factory)) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val invite by vm.invite.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val joined by vm.joined.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val localAccounts by vm.localAccounts.collectAsStateWithLifecycle()
    val codeSent by vm.codeSent.collectAsStateWithLifecycle()
    val member by vm.member.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(joined) { if (joined != null) onJoined() }
    val needsEmail = invite?.let { vm.needsEmail(it, sync) } == true

    KPage(
        title = t("Join my family"), onBack = onBack,
        subtitle = t("With the link they sent you"),
        bottomBar = {
            when {
                member != null -> if (!busy) KBottomAction(if (msg != null) t("Try again") else t("Join"), onClick = vm::joinLink)
                invite == null -> {}
                needsEmail && !codeSent -> KBottomAction(t("Email me a code"),
                    enabled = !busy && name.isNotBlank() && email.contains('@'), onClick = { vm.sendCode(email) })
                else -> KBottomAction(if (busy) t("Joining…") else t("Join"),
                    enabled = !busy && name.isNotBlank() && (!needsEmail || code.length >= 6), onClick = { vm.join(name, code) },
                    secondary = if (needsEmail) t("Send again") to { if (!busy) vm.sendCode(email) } else null)
            }
        },
    ) {
        item(key = "join") { Column {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            msg?.let { m -> KCard { Text(m, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error) } }
            val inv = invite
            val link = member
            if (link != null) {
                KCard {
                    KCardTitle(if (link.familyName.isNotBlank()) t("Join {0}", link.familyName) else t("Join the family"),
                        if (link.name.isNotBlank()) t("As {0}", link.name) else link.host)
                    if (busy) Text(t("Signing you in…"), style = MaterialTheme.typography.bodyMedium)
                    if (localAccounts > 0) Text(
                        if (localAccounts == 1) t("Your account on this phone, with all its entries, will be copied to {0}. Only join if that is fine.", link.host)
                        else t("Your {0} accounts on this phone, with all their entries, will be copied to {1}. Only join if that is fine.", localAccounts, link.host),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                }
                if (!busy) KCard { KNavRow(t("Use a different invite")) { vm.clear() } }
            } else if (inv == null) {
                Text(t("Ask the family member who set up Khutru for their invite: a QR code on their phone, or a message."),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                KCard {
                    KNavRow(t("Scan their QR code"), t("On their phone: More → Family → Invite"), icon = Icons.Filled.QrCodeScanner) {
                        scanQr(context, vm::read) { vm.message.value = it }
                    }
                    KDivider()
                    KNavRow(t("Paste the invite message"), t("Copy the whole message first"), icon = Icons.Filled.ContentPaste) {
                        vm.read(clipboard.getText()?.text)
                    }
                }
            } else {
                KCard {
                    KCardTitle(if (inv.familyName.isNotBlank()) t("Join {0}", inv.familyName) else t("Join the family"), inv.host)
                    Text(t("Whoever runs this server can see what you sync. Only join if you trust them."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(t("Joining shares nothing of yours. They choose which of their accounts you see."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (localAccounts > 0) Text(
                        if (localAccounts == 1) t("Your account on this phone, with all its entries, will be copied to {0}. Only join if that is fine.", inv.host)
                        else t("Your {0} accounts on this phone, with all their entries, will be copied to {1}. Only join if that is fine.", localAccounts, inv.host),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                }
                KCard {
                    OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                        label = { Text(t("Your name")) }, placeholder = { Text(t("e.g. Aama, Ram")) },
                        shape = MaterialTheme.shapes.small,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                    Text(t("Family members see this name."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (needsEmail) {
                        SignInFields(email, { email = it.trim(); vm.codeSent.value = false }, codeSent, code, { code = it.filter(Char::isDigit).take(10) },
                            enabled = !busy)
                        Text(if (codeSent) t("We sent a code to {0}. Type it above, then tap Join.", email)
                            else t("You sign in with this email: on a new phone, or if you get signed out."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (!sync.anonymous) Text(t("You stay signed in as {0}.", sync.email.orEmpty()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                KCard { KNavRow(t("Use a different invite")) { if (!busy) vm.clear() } }
            }
        } }
    }
}

/** A QR code for [text], drawn crisp at any size. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val bitmap = remember(text) {
        val hints = mapOf(com.google.zxing.EncodeHintType.MARGIN to 1, com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, hints)
        val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Image(bitmap, t("Invite QR code"), modifier.background(Color.White), filterQuality = FilterQuality.None)
}

/** The inviter's sheet: a QR code to scan in person, and the message to send. */
@Composable
fun InviteSheet(family: app.khutru.data.Family, makeLink: suspend (name: String, email: String) -> app.khutru.data.MemberInvite,
                initialName: String = "", allowAnother: Boolean = true, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(initialName) }
    var email by rememberSaveable { mutableStateOf("") }
    var link by remember { mutableStateOf<app.khutru.data.MemberLink?>(null) }
    var existing by remember { mutableStateOf<Invite?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val made = link
    val known = existing
    if (known != null) {
        // Their email already has an account: they accept the family invite themselves.
        app.khutru.ui.components.KSheet(t("Invite to {0}", family.name), onDismiss = onDismiss, primaryLabel = t("Send the invite"),
            onPrimary = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, known.message()),
                    t("Invite to {0}", family.name)))
            },
            secondaryLabel = t("Invite someone else").takeIf { allowAnother }, onSecondary = { existing = null; name = ""; email = "" }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrCode(known.line, Modifier.size(240.dp))
                Text(t("{0} already has a Khutru account. Send them the family invite: they open it in Khutru and tap Join.", name),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    } else if (made == null) {
        app.khutru.ui.components.KSheet(t("Invite to {0}", family.name), onDismiss = onDismiss,
            primaryLabel = if (busy) t("Making their link…") else t("Make their link"),
            primaryEnabled = !busy && name.isNotBlank() && (email.isBlank() || email.contains('@')),
            onPrimary = {
                busy = true; error = null
                scope.launch {
                    try { val r = makeLink(name, email); link = r.link; existing = r.invite } catch (e: Exception) { error = e.message ?: t("Something went wrong") }
                    busy = false
                }
            }) {
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                label = { Text(t("Their name")) }, placeholder = { Text(t("e.g. Aama, Ram")) }, shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            OutlinedTextField(email, { email = it.trim().take(254) }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                label = { Text(t("Their email")) }, shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email))
            Text(t("With an email they can also sign in with a code from their email. No email is sent now."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(t("They tap the link, or scan its QR code, and they're in."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
        }
    } else {
        app.khutru.ui.components.KSheet(t("{0}'s link", made.name), onDismiss = onDismiss, primaryLabel = t("Send the link"),
            onPrimary = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, made.message()),
                    t("Invite to {0}", family.name)))
            },
            secondaryLabel = t("Invite someone else").takeIf { allowAnother }, onSecondary = { link = null; existing = null; name = ""; email = "" }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrCode(made.link, Modifier.size(240.dp))
                Text(t("In person: they scan this with their phone's camera."), style = MaterialTheme.typography.bodyMedium)
                Text(t("Far away: send the link. They tap it and they're in, once Khutru is installed."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t("The link is {0}'s sign-in, also on a new phone. Send it only to them.", made.name),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Shown while signed in without an email: losing this phone would lose the way back into the account. */
@Composable
fun NoEmailWarning(onAddEmail: () -> Unit) {
    val context = LocalContext.current
    val c = remember { (context.applicationContext as KhutruApp).container }
    val s by c.sync.state.collectAsStateWithLifecycle(SyncState())
    if (!s.signedIn || !s.anonymous) return
    KCard(onClick = onAddEmail) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
            Column(Modifier.weight(1f)) {
                Text(t("Add your email to keep your data"), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                Text(t("You joined without an email. If you lose this phone or uninstall Khutru, entries in your own accounts can't be recovered."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = onAddEmail, modifier = Modifier.padding(top = 4.dp)) { Text(t("Add email")) }
    }
}
