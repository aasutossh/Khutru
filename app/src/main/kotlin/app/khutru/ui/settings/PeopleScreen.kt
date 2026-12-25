package app.khutru.ui.settings

import app.khutru.ui.components.cardRow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.PersonEntity
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KConfirmSheet
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.KSheetOption
import app.khutru.ui.components.KSheetOptions
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PeopleViewModel(private val c: AppContainer) : ViewModel() {
    // Real names here (yours too): this is where a name is changed.
    val people = c.people.named.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val me = kotlinx.coroutines.flow.MutableStateFlow("")
    val members = kotlinx.coroutines.flow.MutableStateFlow<List<app.khutru.sync.FamilyMember>?>(null)
    val message = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch { me.value = c.session.userId() }
        // People invited from here who have joined since: link them now.
        viewModelScope.launch { runCatching { c.family.takeInviteLinks(c.people) } }
    }

    fun add(name: String) = viewModelScope.launch { c.people.add(name) }
    fun rename(id: String, name: String) = viewModelScope.launch { c.people.rename(id, name) }
    fun remove(id: String) = viewModelScope.launch { c.people.remove(id) }
    fun link(id: String, userId: String?) = viewModelScope.launch { c.people.link(id, userId) }
    fun merge(from: String, into: String) = viewModelScope.launch { c.people.merge(from, into); message.value = t("Merged") }
    /** The person being invited and the family they join. */
    val inviting = kotlinx.coroutines.flow.MutableStateFlow<Pair<PersonEntity, app.khutru.data.Family>?>(null)
    fun startInvite(p: PersonEntity) = viewModelScope.launch {
        message.value = null
        try {
            val f = c.family.families().firstOrNull()
            if (f == null) message.value = t("Start a family first: More → Family sharing.") else inviting.value = p to f
        } catch (e: Exception) { message.value = e.message ?: t("Something went wrong") }
    }
    /** Invites the person; once they join, they are linked to their account so "spent by" follows them. */
    suspend fun invite(p: PersonEntity, f: app.khutru.data.Family, name: String, email: String): app.khutru.data.JoinLink {
        // The server links the invite to this person's row, so it must be there before they join.
        runCatching { c.sync.syncNow() }
        return c.family.createInvite(f, name, email, p.id)
    }
    fun loadMembers() = viewModelScope.launch {
        members.value = null
        members.value = runCatching { c.sync.familyMembers() }.getOrDefault(emptyList())
    }
    /** Assigns the chosen categories (with their subcategories) to [personId]. */
    fun assign(personId: String, categoryIds: Set<String>, onlyUnset: Boolean, asDefault: Boolean) = viewModelScope.launch {
        val all = categories.value
        val withChildren = categoryIds + all.filter { it.parentId in categoryIds }.map { it.id }
        val n = c.people.assignCategories(withChildren.toList(), personId, onlyUnset, asDefault)
        message.value = if (asDefault && personId == app.khutru.data.SpentBy.SHARED) tCount(n, "Updated {0} expense; new expenses in these categories start as Shared",
            "Updated {0} expenses; new expenses in these categories start as Shared")
            else if (asDefault) tCount(n, "Updated {0} expense; new expenses in these categories start with this person",
            "Updated {0} expenses; new expenses in these categories start with this person")
            else tCount(n, "Updated {0} expense", "Updated {0} expenses")
    }
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { PeopleViewModel(container()) } } }
}

/** People an expense can be "spent by". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(onBack: () -> Unit, vm: PeopleViewModel = viewModel(factory = PeopleViewModel.Factory)) {
    val people by vm.people.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<PersonEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PersonEntity?>(null) }
    var actionsFor by remember { mutableStateOf<PersonEntity?>(null) }
    var assigning by remember { mutableStateOf<PersonEntity?>(null) }
    var linking by remember { mutableStateOf<PersonEntity?>(null) }
    var merging by remember { mutableStateOf<PersonEntity?>(null) }
    val me by vm.me.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    fun status(p: PersonEntity) = when (p.userId) { null -> t("Not linked"); me -> t("This is you"); else -> t("Linked to a family member") }

    KPage(
        title = t("People"),
        onBack = onBack,
        floatingActionButton = {
            if (people.isNotEmpty()) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.PersonAdd, null) },
                text = { Text(t("Add person")) })
        },
    ) {
        if (people.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Person, t("No people yet"),
                        t("Add family members to mark who spent each expense.")) {
                        Button(onClick = { adding = true }, Modifier.heightIn(min = 48.dp)) { Text(t("Add person")) }
                    }
                }
            }
            return@KPage
        }
        message?.let { m ->
            item(key = "message") {
                Text(m, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        // Shared spending (kitchen, rent): which categories start as Shared. Only once there is someone to share with.
        if (people.size > 1) item(key = "shared") {
            val shared = remember { app.khutru.data.SpentBy.shared() }
            val defaults = usual(categories, shared.id)
            KCard {
                Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 56.dp).clickable { assigning = shared }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Filled.Groups, MaterialTheme.colorScheme.tertiary, size = 36.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(shared.name, style = MaterialTheme.typography.bodyLarge)
                        Text(defaults.takeIf { it.isNotEmpty() }?.let { t("Usually {0}", it.joinToString { c -> c.name }) }
                            ?: t("For everyone, like groceries and rent. Tap to pick categories."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
        }
        // You and members using the app first; people not in it yet below, each with Invite right on the row.
        val joined = people.filter { it.userId != null }.sortedBy { it.userId != me }
        val notYet = people.filter { it.userId == null }
        listOf("joined" to joined, "notyet" to notYet).forEach { (key, group) ->
        if (group.isEmpty()) return@forEach
        if (key == "notyet" && joined.isNotEmpty()) item(key = "notyet-label") { app.khutru.ui.components.KSectionLabel(t("Not in the app yet")) }
        item(key = "people-$key") {
            KCard {
                group.forEachIndexed { i, p ->
                    if (i > 0) KDivider()
                    val defaults = usual(categories, p.id)
                    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 56.dp).clickable { actionsFor = p }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Filled.Person, MaterialTheme.colorScheme.primary, size = 36.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(status(p), defaults.takeIf { it.isNotEmpty() }?.let { t("Usually {0}", it.joinToString { c -> c.name }) })
                                .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        if (p.userId == null) TextButton(onClick = { vm.startInvite(p) }) { Text(t("Invite")) }
                    }
                }
            }
        }
        }
    }

    actionsFor?.let { p ->
        KSheet(p.name, onDismiss = { actionsFor = null }) {
            Text(status(p), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                if (p.userId == null) KNavRow(t("Invite to the family"), t("A link they open and sign in with Google"), icon = Icons.Filled.PersonAdd) {
                    vm.startInvite(p); actionsFor = null
                }
                KNavRow(t("Assign categories"), icon = Icons.Filled.Category) { assigning = p; actionsFor = null }
                KNavRow(if (p.userId == null) t("Link to a family member") else t("Change link"), icon = Icons.Filled.Link) {
                    linking = p; vm.loadMembers(); actionsFor = null
                }
                KNavRow(if (p.userId == me) t("Change your name") else t("Rename"), icon = Icons.Filled.Edit) { editing = p; actionsFor = null }
                if (people.size > 1) KNavRow(t("Merge into someone else"), icon = Icons.AutoMirrored.Filled.MergeType) { merging = p; actionsFor = null }
                TextButton(onClick = { removing = p; actionsFor = null }, Modifier.heightIn(min = 48.dp)) {
                    Text(t("Remove {0}", p.name), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    assigning?.let { p -> AssignSheet(p, categories.filter { it.type.fits(CategoryType.EXPENSE) && !it.archived },
        onDismiss = { assigning = null }) { ids, onlyUnset, asDefault -> vm.assign(p.id, ids, onlyUnset, asDefault); assigning = null } }
    linking?.let { p -> LinkDialog(p, me, vm, onDismiss = { linking = null }) }
    val inviting by vm.inviting.collectAsStateWithLifecycle()
    inviting?.let { (p, f) ->
        // One person per sheet: the next invite would otherwise be linked to this same person.
        InviteSheet(f, { name, email, _ -> vm.invite(p, f, name, email) }, initialName = p.name, allowAnother = false) { vm.inviting.value = null }
    }
    merging?.let { p ->
        KSheet(t("Merge {0} into…", p.name), onDismiss = { merging = null }) {
            Text(t("{0}'s entries, usual categories and family link move to the person you pick; {0} is then removed.", p.name),
                Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KSheetOptions {
                people.filter { it.id != p.id }.forEach { o ->
                    KSheetOption(o.name, false, onClick = { vm.merge(p.id, o.id); merging = null }, icon = Icons.Filled.Person)
                }
            }
        }
    }
    if (adding) NameDialog(t("Add person"), "", t("Add"), onDismiss = { adding = false }) { vm.add(it); adding = false }
    editing?.let { p -> NameDialog(t("Rename"), p.name, t("Rename"), onDismiss = { editing = null }) { vm.rename(p.id, it); editing = null } }
    removing?.let { p ->
        KConfirmSheet(t("Remove {0}?", p.name), t("Remove"), onConfirm = { vm.remove(p.id); removing = null }, onDismiss = { removing = null },
            body = t("Their entries stay, but will no longer say who spent them."))
    }
}

/** Categories new expenses of [personId] start in; a subcategory is left out when its parent is listed. */
private fun usual(categories: List<CategoryEntity>, personId: String): List<CategoryEntity> {
    val mine = categories.filter { it.defaultSpentBy == personId }
    val ids = mine.map { it.id }.toSet()
    return mine.filter { it.parentId == null || it.parentId !in ids }
}

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    KSheet(title, onDismiss = onDismiss, primaryLabel = confirm, primaryEnabled = name.isNotBlank(), unsaved = name != initial,
        onPrimary = { onSave(name.trim()) }) {
        KField(name, { name = it }, t("Name"), placeholder = t("e.g. Aama"))
    }
}

/** Required: which categories. Optional (folded): whether to touch already-set expenses and future ones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignSheet(p: PersonEntity, cats: List<CategoryEntity>, onDismiss: () -> Unit, onAssign: (Set<String>, Boolean, Boolean) -> Unit) {
    val start = remember { cats.filter { it.defaultSpentBy == p.id }.map { it.id }.toSet() }
    var picked by remember { mutableStateOf(start) }
    var onlyUnset by remember { mutableStateOf(true) }
    var asDefault by remember { mutableStateOf(true) }
    val parents = cats.filter { it.parentId == null }
    val isShared = p.id == app.khutru.data.SpentBy.SHARED
    KSheet(if (isShared) t("Shared spending") else t("Spent by {0}", p.name), onDismiss = onDismiss, primaryLabel = t("Assign"), primaryEnabled = picked.isNotEmpty(),
        unsaved = picked != start || !onlyUnset || !asDefault, onPrimary = { onAssign(picked, onlyUnset, asDefault) }) {
            Text(if (isShared) t("Pick the categories spent for everyone, like groceries and rent.") else t("Pick the categories {0} usually spends in.", p.name), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            KCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                parents.forEach { c ->
                    CheckRow(c.name, c.id in picked) { on -> picked = if (on) picked + c.id else picked - c.id }
                    cats.filter { it.parentId == c.id }.forEach { sub ->
                        CheckRow(sub.name, sub.id in picked || c.id in picked, indent = true, enabled = c.id !in picked) { on ->
                            picked = if (on) picked + sub.id else picked - sub.id
                        }
                    }
                }
            }
            KMoreOptions(
                summary = listOf(
                    if (onlyUnset) t("Only expenses with nobody set") else t("All their expenses"),
                    if (asDefault) t("new ones too") else t("not new ones"),
                ).joinToString(" · "),
            ) {
                KToggleRow(t("Only expenses with nobody set"), onlyUnset, { onlyUnset = it }, subtitle = t("Off: also change expenses marked for someone else"))
                KToggleRow(t("Also for new expenses"), asDefault, { asDefault = it }, subtitle = if (isShared) t("New expenses in these categories start as Shared") else t("New expenses in these categories start as {0}'s", p.name))
            }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, indent: Boolean = false, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(start = if (indent) 32.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun LinkDialog(p: PersonEntity, me: String, vm: PeopleViewModel, onDismiss: () -> Unit) {
    val members by vm.members.collectAsStateWithLifecycle()
    KSheet(t("Who is {0}?", p.name), onDismiss = onDismiss,
        secondaryLabel = if (p.userId != null) t("Unlink") else null, onSecondary = { vm.link(p.id, null); onDismiss() }) {
        Text(t("Linking makes {0}'s own new expenses start as spent by {0}, on their phone too.", p.name),
            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        KSheetOptions {
            KSheetOption(t("This is me"), p.userId == me, onClick = { vm.link(p.id, me); onDismiss() }, icon = Icons.Filled.Person)
            (members ?: emptyList()).forEach { fm ->
                KSheetOption(fm.name, p.userId == fm.userId, onClick = { vm.link(p.id, fm.userId); onDismiss() }, icon = Icons.Filled.Link)
            }
        }
        when (val m = members) {
            null -> Text(t("Looking for family members…"), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall)
            else -> if (m.isEmpty()) Text(t("No family members found. Invite them from More → Family, then link them here."),
                Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
