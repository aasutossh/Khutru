package app.khutru.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.data.Family
import app.khutru.data.Invite
import app.khutru.data.Member
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.ShareRole
import app.khutru.sync.SyncState
import androidx.compose.foundation.layout.heightIn
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FamilyUi(
    val loading: Boolean = true,
    val families: List<Family> = emptyList(),
    val members: Map<String, List<Member>> = emptyMap(),
    val myName: String = "",
)

class FamilyViewModel(private val c: AppContainer) : ViewModel() {
    val sync = c.sync.state.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())
    val ui = MutableStateFlow(FamilyUi())
    val message = MutableStateFlow<String?>(null)
    val pendingCode = c.settings.pendingInvite.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Your own accounts (only these can be shared) with who can see each. */
    val shares = combine(c.accounts.accounts, c.db.shares().observeAll(), c.sync.state) { accs, sh, st ->
        val me = st.userId
        accs.filter { !it.archived && it.ownerId == me } to sh.groupBy { it.accountId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<AccountEntity>() to emptyMap())

    fun refresh() = viewModelScope.launch {
        if (!c.sync.state.first().signedIn) { ui.value = FamilyUi(loading = false); return@launch }
        ui.value = ui.value.copy(loading = true)
        try {
            val fams = c.family.families()
            ui.value = FamilyUi(false, fams, fams.associate { it.id to c.family.members(it.id) }, c.family.myName())
        } catch (e: Exception) {
            ui.value = ui.value.copy(loading = false); message.value = e.message
        }
    }

    private fun act(done: String? = null, block: suspend () -> Unit) = viewModelScope.launch {
        message.value = null
        try { block(); done?.let { message.value = it }; refresh() } catch (e: Exception) { message.value = e.message ?: "Something went wrong" }
    }

    fun create(name: String) = act("Family created. Share the invite with the people who should join.") { c.family.create(name) }
    fun join(text: String) = act("Joined. Nothing of yours is shared until you choose an account below.") {
        val code = Invite.codeOf(text) ?: throw app.khutru.data.FamilyException("Paste the invite message or type its code")
        c.family.join(code); c.settings.setPendingInvite(null)
    }
    fun remove(f: Family, m: Member) = act(if (m.name == "You") "You left ${f.name}." else "${m.name} removed.") { c.family.removeMember(f.id, m.userId) }
    fun newCode(f: Family) = act("New code made; the old one no longer works.") { c.family.newCode(f.id) }
    fun rename(f: Family, name: String) = act { c.family.rename(f.id, name) }
    fun setName(name: String) = act("Saved.") { c.family.setMyName(name) }
    fun share(accountId: String, userId: String, role: ShareRole?) = viewModelScope.launch { c.family.share(accountId, userId, role) }
    suspend fun invite(f: Family) = c.family.invite(f)

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { FamilyViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyScreen(onBack: () -> Unit, onSync: () -> Unit, vm: FamilyViewModel = viewModel(factory = FamilyViewModel.Factory)) {
    val sync by vm.sync.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val pending by vm.pendingCode.collectAsStateWithLifecycle()
    val (myAccounts, shares) = vm.shares.collectAsStateWithLifecycle().value
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sharing by remember { mutableStateOf<AccountEntity?>(null) }
    var editingName by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<Family, Member>?>(null) }
    LaunchedEffect(sync.signedIn) { vm.refresh() }

    KPage(
        title = "Family", onBack = onBack,
        subtitle = "Joining shares nothing: each person picks which of their accounts others can see",
        actions = { if (sync.signedIn) IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "Refresh") } },
        bottomBar = { if (!sync.signedIn) KBottomAction(if (sync.configured) "Sign in" else "Set up sync step by step", onClick = onSync) },
    ) {
        if (!sync.signedIn) {
            item(key = "signin") {
                KCard {
                    KCardTitle("Sign in first", "Family sharing works through sync")
                    Text("A few short steps: what sync does, connect a project (or paste an invite), sign in with your email, then create or join a family." +
                        (if (pending != null) " An invite is waiting: you can join right after signing in." else ""),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            return@KPage
        }
        if (ui.loading) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        msg?.let { m -> item(key = "msg") { KCard { Text(m, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) } } }

        item(key = "me") {
            KCard { KNavRow("Your name in the family", ui.myName.ifBlank { "Not set: family members see your email" }) { editingName = true } }
        }

        ui.families.forEach { f ->
            item(key = "family-${f.id}") {
                val members = ui.members[f.id].orEmpty()
                val isOwner = f.ownerId == sync.userId
                KCard {
                    Text(f.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Invite code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(f.inviteCode, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                        }
                        Button(onClick = {
                            scope.launch {
                                val text = vm.invite(f).message(f.name)
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invite to ${f.name}"))
                            }
                        }) { Text("Invite") }
                    }
                    Text("The invite lets them connect and join in two taps.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    members.forEach { m ->
                        KDivider()
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name)
                                Text(if (m.role == "owner") "Owner" else "Member", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            when {
                                m.userId == sync.userId && !isOwner -> TextButton(onClick = { confirm = f to m }) { Text("Leave") }
                                isOwner && m.userId != sync.userId -> TextButton(onClick = { confirm = f to m }) { Text("Remove") }
                            }
                        }
                    }
                    if (isOwner) TextButton(onClick = { vm.newCode(f) }) { Text("Make a new code") }
                }
            }
        }

        if (ui.families.isEmpty() || pending != null) item(key = "join") { JoinCard(pending, vm::join) }
        if (ui.families.isEmpty()) item(key = "create") { CreateCard(vm::create) }

        if (ui.families.isNotEmpty()) {
            item(key = "share-label") { KSectionLabel("Share your accounts") }
            item(key = "share") {
                val names = ui.members.values.flatten().associate { it.userId to it.name }
                KCard {
                    Text("Private by default. View: sees the account and its entries. Edit: can also add entries.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    myAccounts.forEach { a ->
                        val with = shares[a.id].orEmpty().filter { !it.deleted }
                        KDivider()
                        KNavRow(a.name, if (with.isEmpty()) "Private" else with.joinToString(", ") {
                            (names[it.userId] ?: "Family member") + if (it.role == ShareRole.EDITOR) " (edit)" else " (view)"
                        }) { sharing = a }
                    }
                    Text("Changes reach the others at the next sync.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    sharing?.let { a ->
        val people = ui.members.values.flatten().filter { it.userId != sync.userId }.distinctBy { it.userId }
        val current = shares[a.id].orEmpty().filter { !it.deleted }.associate { it.userId to it.role }
        AlertDialog(
            onDismissRequest = { sharing = null },
            title = { Text("Share ${a.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (people.isEmpty()) Text("No one else is in your family yet. Send them the invite first.")
                    people.forEach { p ->
                        Column {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(current[p.userId] == null, { vm.share(a.id, p.userId, null) }, label = { Text("Private") })
                                FilterChip(current[p.userId] == ShareRole.VIEWER, { vm.share(a.id, p.userId, ShareRole.VIEWER) }, label = { Text("View") })
                                FilterChip(current[p.userId] == ShareRole.EDITOR, { vm.share(a.id, p.userId, ShareRole.EDITOR) }, label = { Text("Edit") })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sharing = null }) { Text("Done") } },
        )
    }
    if (editingName) {
        var name by remember { mutableStateOf(ui.myName) }
        AlertDialog(onDismissRequest = { editingName = false }, title = { Text("Your name in the family") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("e.g. Aama, Ram") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.setName(name); editingName = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editingName = false }) { Text("Cancel") } })
    }
    confirm?.let { (f, m) ->
        val leaving = m.userId == sync.userId
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (leaving) "Leave ${f.name}?" else "Remove ${m.name}?") },
            text = { Text(if (leaving) "You can join again with a new invite. Accounts you shared stay shared until you change them below."
                else "${m.name} can no longer find this family. Unshare any accounts you shared with them under \"Share your accounts\".") },
            confirmButton = { TextButton(onClick = { vm.remove(f, m); confirm = null }) { Text(if (leaving) "Leave" else "Remove") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun JoinCard(pending: String?, onJoin: (String) -> Unit) {
    var text by remember(pending) { mutableStateOf(pending.orEmpty()) }
    KCard {
        KCardTitle("Join a family")
        KField(text, { text = it }, "Invite code or the whole message", singleLine = false)
        Button(enabled = Invite.codeOf(text) != null, onClick = { onJoin(text) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Join") }
    }
}

@Composable
internal fun CreateCard(onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    KCard {
        KCardTitle("Or start a family")
        KField(name, { name = it }, "Family name", placeholder = "Sharma family")
        OutlinedButton(enabled = name.isNotBlank(), onClick = { onCreate(name) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Create") }
    }
}
