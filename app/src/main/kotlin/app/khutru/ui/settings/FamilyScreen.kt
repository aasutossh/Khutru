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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.draw.clip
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
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

    /** Your own accounts (only these can be shared), archived ones too so their shares can be ended, with who can see each. */
    val shares = combine(c.accounts.accounts, c.db.shares().observeAll(), c.sync.state) { accs, sh, st ->
        val me = st.userId
        accs.filter { it.ownerId == me } to sh.groupBy { it.accountId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<AccountEntity>() to emptyMap())

    fun refresh() = viewModelScope.launch {
        if (!c.sync.state.first().signedIn) { ui.value = FamilyUi(loading = false); return@launch }
        ui.value = ui.value.copy(loading = true)
        try {
            val fams = c.family.families()
            ui.value = FamilyUi(false, fams, fams.associate { it.id to c.family.members(it.id) }, c.family.myName())
            // People invited from the People page who have joined since: link them to their accounts.
            runCatching { c.family.takeInviteLinks(c.people) }
            runCatching { c.people.ensureMe() }
            // Each member's own "Me" shows here under their family name (one person per human in Spent by).
            runCatching { c.people.nameMembers(ui.value.members.values.flatten().filter { it.name != t("Family member") }.associate { it.userId to it.name }) }
        } catch (e: Exception) {
            ui.value = ui.value.copy(loading = false); message.value = e.message
        }
    }

    private fun act(done: String? = null, block: suspend () -> Unit) = viewModelScope.launch {
        message.value = null
        try { block(); done?.let { message.value = it }; refresh() } catch (e: Exception) { message.value = e.message ?: t("Something went wrong") }
    }

    /** The family someone is being invited to (the sheet makes their personal link). */
    val inviting = MutableStateFlow<Family?>(null)
    fun create(name: String) = act(t("Family created. Invite the people who should join.")) { inviting.value = c.family.create(name) }
    fun remove(f: Family, m: Member) = act(if (m.userId == sync.value.userId) t("You left {0}.", f.name) else t("{0} removed.", m.name)) { c.family.removeMember(f.id, m.userId) }
    fun newCode(f: Family) = act(t("New code made; the old one no longer works.")) { c.family.newCode(f.id) }
    fun rename(f: Family, name: String) = act { c.family.rename(f.id, name) }
    fun setName(name: String) = act(t("Saved.")) { c.family.setMyName(name) }
    fun shareWith(userId: String, mine: Collection<String>, accountIds: Set<String>, role: ShareRole?) =
        viewModelScope.launch { c.family.shareWith(userId, mine, accountIds, role) }
    /** People who could be the one invited: not linked to anyone yet, so not Me either. */
    val invitable = c.people.people.map { l -> l.filter { !it.deleted && it.userId == null && !it.name.equals("Me", ignoreCase = true) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Makes the member's link, tied to a person so that once they join, Spent by has one person for them (no second
     * "Me"): the [personId] picked, else an existing unlinked person of that name, else a new one.
     */
    suspend fun invite(f: Family, name: String, email: String, personId: String?): app.khutru.data.JoinLink {
        val pid = personId ?: invitable.value.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.id ?: c.people.add(name)
        // The server links the invite to this person's row, so it must be there before they join.
        runCatching { c.sync.syncNow() }
        return c.family.createInvite(f, name, email, pid)
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { FamilyViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyScreen(onBack: () -> Unit, onSync: () -> Unit, onJoin: () -> Unit = {}, vm: FamilyViewModel = viewModel(factory = FamilyViewModel.Factory)) {
    val sync by vm.sync.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val inviting by vm.inviting.collectAsStateWithLifecycle()
    val (myAccounts, shares) = vm.shares.collectAsStateWithLifecycle().value
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sharing by remember { mutableStateOf<Member?>(null) }
    var editingName by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Family?>(null) }
    var confirm by remember { mutableStateOf<Pair<Family, Member>?>(null) }
    LaunchedEffect(sync.signedIn) { vm.refresh() }

    KPage(
        title = t("Family"), onBack = onBack,
        subtitle = t("Joining shares nothing until you pick accounts"),
        actions = { if (sync.signedIn) IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, t("Refresh")) } },
    ) {
        if (!sync.signedIn) {
            item(key = "signin") {
                KCard {
                    KNavRow(t("Join my family"), t("Someone invited you: join with their invite"), onClick = onJoin)
                    KDivider()
                    KNavRow(t("Start a family"), t("You run the server: sign in with your email first"), onClick = onSync)
                }
            }
            return@KPage
        }
        item(key = "no-email") { NoEmailWarning(onAddEmail = onSync) }
        if (ui.loading) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        msg?.let { m -> item(key = "msg") { KCard { Text(m, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) } } }

        if (!ui.loading || ui.myName.isNotBlank()) item(key = "me") {
            KCard { KNavRow(t("Your name in the family"), ui.myName.ifBlank { t("Not set: others see you as a family member") }) { editingName = true } }
        }

        ui.families.forEach { f ->
            item(key = "family-${f.id}") {
                val members = ui.members[f.id].orEmpty()
                val isOwner = f.ownerId == sync.userId
                KCard {
                    // The owner names the family: tap the name to change it.
                    if (isOwner) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { renaming = f },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Filled.Edit, t("Rename family"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else Text(f.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Each person gets their own link: they tap it and sign in with Google."), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { vm.inviting.value = f }) { Text(t("Invite")) }
                    }
                    members.forEach { m ->
                        KDivider()
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (m.userId == sync.userId) t("You") else m.name)
                                Text(if (m.role == "owner") t("Owner") else t("Member"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            when {
                                m.userId == sync.userId && !isOwner -> TextButton(onClick = { confirm = f to m }) { Text(t("Leave")) }
                                isOwner && m.userId != sync.userId -> TextButton(onClick = { confirm = f to m }) { Text(t("Remove")) }
                            }
                        }
                    }
                    if (isOwner) TextButton(onClick = { vm.newCode(f) }) { Text(t("Make a new code")) }
                }
            }
        }

        // While loading, families is still empty: showing Start/Join a family then would tell a member they have none.
        if (ui.families.isEmpty() && !sync.anonymous && !ui.loading) item(key = "create") { CreateCard(vm::create) }
        if (!ui.loading || ui.families.isNotEmpty()) item(key = "join") { KCard { KNavRow(if (ui.families.isEmpty()) t("Join my family") else t("Join another family"), t("With their invite"), onClick = onJoin) } }

        if (ui.families.isNotEmpty()) {
            item(key = "share-label") { KSectionLabel(t("Share your accounts")) }
            item(key = "share") {
                val people = ui.members.values.flatten().filter { it.userId != sync.userId }.distinctBy { it.userId }
                KCard {
                    Text(t("Private by default. View: sees its entries. Edit: can also add them."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (people.isEmpty()) Text(t("No one else is in your family yet. Send them the invite first."),
                        style = MaterialTheme.typography.bodyMedium)
                    people.forEach { p ->
                        val theirs = myAccounts.mapNotNull { a -> shares[a.id].orEmpty().firstOrNull { !it.deleted && it.userId == p.userId } }
                        val roles = theirs.map { it.role }.toSet()
                        KDivider()
                        KNavRow(p.name, when {
                            theirs.isEmpty() -> t("Nothing shared")
                            roles == setOf(ShareRole.EDITOR) -> t("{0} of {1} accounts · can edit", theirs.size, myAccounts.size)
                            roles == setOf(ShareRole.VIEWER) -> t("{0} of {1} accounts · can view", theirs.size, myAccounts.size)
                            else -> t("{0} of {1} accounts", theirs.size, myAccounts.size)
                        }) { sharing = p }
                    }
                    Text(t("Changes reach the others at the next sync."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    val invitable by vm.invitable.collectAsStateWithLifecycle()
    inviting?.let { f -> InviteSheet(f, { name, email, person -> vm.invite(f, name, email, person) }, people = invitable) { vm.inviting.value = null } }
    sharing?.let { p ->
        // One person: tick any or all of your accounts, and whether they can view or also edit them.
        val start = remember(p.userId) {
            val theirs = myAccounts.mapNotNull { a -> shares[a.id].orEmpty().firstOrNull { !it.deleted && it.userId == p.userId } }
            // One role for all when they agree; mixed roles start unpicked, so each account keeps its own unless one is chosen.
            val roles = theirs.map { it.role }.toSet()
            theirs.map { it.accountId }.toSet() to (if (roles.isEmpty()) ShareRole.VIEWER else roles.singleOrNull())
        }
        var picked by remember(p.userId) { mutableStateOf(start.first) }
        var role by remember(p.userId) { mutableStateOf<ShareRole?>(start.second) }
        val ids = myAccounts.map { it.id }
        app.khutru.ui.components.KSheet(t("Share with {0}", p.name), onDismiss = { sharing = null }, primaryLabel = t("Save"),
            unsaved = (picked to role) != start && !(picked.isEmpty() && start.first.isEmpty()),
            onPrimary = { vm.shareWith(p.userId, ids, picked, role); sharing = null }) {
            KChoiceChips(listOf(ShareRole.VIEWER to t("Can view"), ShareRole.EDITOR to t("Can edit")), role, { role = it })
            if (role == null) Text(t("Some can view and some can edit: each keeps its own. Pick one to set all ticked accounts."),
                Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            app.khutru.ui.components.KSheetOptions {
                val all = ids.isNotEmpty() && picked.containsAll(ids)
                app.khutru.ui.components.KSheetOption(t("All accounts"), all, { picked = if (all) emptySet() else ids.toSet() })
                myAccounts.forEach { a ->
                    app.khutru.ui.components.KSheetOption(a.name, a.id in picked, { picked = if (a.id in picked) picked - a.id else picked + a.id },
                        detail = if (a.archived) t("Archived") else null)
                }
            }
            Text(t("Changes reach them at the next sync."), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    renaming?.let { f ->
        val start = remember(f.id) { f.name }
        var name by remember(f.id) { mutableStateOf(start) }
        app.khutru.ui.components.KSheet(t("Family name"), onDismiss = { renaming = null }, primaryLabel = t("Save"),
            primaryEnabled = name.isNotBlank() && name.trim() != start, unsaved = name != start,
            onPrimary = { vm.rename(f, name.trim()); renaming = null }) {
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words))
            Text(t("Everyone in the family sees this name."), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (editingName) {
        val start = remember { ui.myName }
        var name by remember { mutableStateOf(start) }
        app.khutru.ui.components.KSheet(t("Your name in the family"), onDismiss = { editingName = false }, primaryLabel = t("Save"),
            primaryEnabled = name.isNotBlank(), unsaved = name != start, onPrimary = { vm.setName(name); editingName = false }) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(t("e.g. Aama, Ram")) })
        }
    }
    confirm?.let { (f, m) ->
        val leaving = m.userId == sync.userId
        app.khutru.ui.components.KConfirmSheet(
            title = if (leaving) t("Leave {0}?", f.name) else t("Remove {0}?", m.name),
            confirmLabel = if (leaving) t("Leave") else t("Remove"),
            onConfirm = { vm.remove(f, m); confirm = null }, onDismiss = { confirm = null },
            body = if (leaving) t("You can join again with a new invite. Accounts you shared stay shared until you change them below.")
                else t("{0} can no longer find this family. Unshare any accounts you shared with them under \"Share your accounts\".", m.name),
        )
    }
}

@Composable
internal fun CreateCard(onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    KCard {
        KCardTitle(t("Start a family"), t("Then invite them: they scan a QR code or open your message"))
        KField(name, { name = it }, t("Family name"), placeholder = t("Sharma family"))
        Button(enabled = name.isNotBlank(), onClick = { onCreate(name) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(t("Create and invite")) }
    }
}
