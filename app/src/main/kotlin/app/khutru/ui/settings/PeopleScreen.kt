package app.khutru.ui.settings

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
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PeopleViewModel(private val c: AppContainer) : ViewModel() {
    val people = c.people.people.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val me = kotlinx.coroutines.flow.MutableStateFlow("")
    val members = kotlinx.coroutines.flow.MutableStateFlow<List<app.khutru.sync.FamilyMember>?>(null)
    val message = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    init { viewModelScope.launch { me.value = c.session.userId() } }

    fun add(name: String) = viewModelScope.launch { c.people.add(name) }
    fun rename(id: String, name: String) = viewModelScope.launch { c.people.rename(id, name) }
    fun remove(id: String) = viewModelScope.launch { c.people.remove(id) }
    fun link(id: String, userId: String?) = viewModelScope.launch { c.people.link(id, userId) }
    fun merge(from: String, into: String) = viewModelScope.launch { c.people.merge(from, into); message.value = "Merged" }
    fun loadMembers() = viewModelScope.launch {
        members.value = null
        members.value = runCatching { c.sync.familyMembers() }.getOrDefault(emptyList())
    }
    /** Assigns the chosen categories (with their subcategories) to [personId]. */
    fun assign(personId: String, categoryIds: Set<String>, onlyUnset: Boolean, asDefault: Boolean) = viewModelScope.launch {
        val all = categories.value
        val withChildren = categoryIds + all.filter { it.parentId in categoryIds }.map { it.id }
        val n = c.people.assignCategories(withChildren.toList(), personId, onlyUnset, asDefault)
        message.value = "Updated $n ${if (n == 1) "expense" else "expenses"}" + (if (asDefault) "; new expenses in these categories start with this person" else "")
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

    fun status(p: PersonEntity) = when (p.userId) { null -> "Not linked"; me -> "This is you"; else -> "Linked to a family member" }

    KPage(
        title = "People",
        onBack = onBack,
        subtitle = "Who spent each expense.",
        floatingActionButton = {
            if (people.isNotEmpty()) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.PersonAdd, null) },
                text = { Text("Add person") })
        },
    ) {
        if (people.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Person, "No people yet",
                        "Add family members to mark who spent each expense, then see spending per person in Reports.") {
                        Button(onClick = { adding = true }, Modifier.heightIn(min = 48.dp)) { Text("Add person") }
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
        item(key = "people") {
            KCard {
                people.forEachIndexed { i, p ->
                    if (i > 0) KDivider()
                    val defaults = categories.filter { it.defaultSpentBy == p.id }
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { actionsFor = p }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Filled.Person, MaterialTheme.colorScheme.primary, size = 36.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(status(p), defaults.takeIf { it.isNotEmpty() }?.let { "Usually " + it.joinToString { c -> c.name } })
                                .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
            }
        }
        item(key = "help") {
            Text("Add people even if they don't use Khutru. Link them once they join your family; their entries stay theirs.",
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    actionsFor?.let { p ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { actionsFor = null }, sheetState = sheet) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Text(p.name, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
                Text(status(p), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                KNavRow("Assign categories", "Mark their usual expenses as spent by them", Icons.Filled.Category) { assigning = p; actionsFor = null }
                KNavRow(if (p.userId == null) "Link to a family member" else "Change link", "So their own new expenses start as theirs", Icons.Filled.Link) {
                    linking = p; vm.loadMembers(); actionsFor = null
                }
                KNavRow("Rename", icon = Icons.Filled.Edit) { editing = p; actionsFor = null }
                if (people.size > 1) KNavRow("Merge into someone else", icon = Icons.AutoMirrored.Filled.MergeType) { merging = p; actionsFor = null }
                TextButton(onClick = { removing = p; actionsFor = null }, Modifier.heightIn(min = 48.dp)) {
                    Text("Remove ${p.name}", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    assigning?.let { p -> AssignSheet(p, categories.filter { it.type == CategoryType.EXPENSE && !it.archived },
        onDismiss = { assigning = null }) { ids, onlyUnset, asDefault -> vm.assign(p.id, ids, onlyUnset, asDefault); assigning = null } }
    linking?.let { p -> LinkDialog(p, me, vm, onDismiss = { linking = null }) }
    merging?.let { p ->
        AlertDialog(
            onDismissRequest = { merging = null },
            title = { Text("Merge ${p.name} into…") },
            text = {
                Column {
                    Text("${p.name}'s entries, usual categories and family link move to the person you pick; ${p.name} is then removed.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    people.filter { it.id != p.id }.forEach { o ->
                        TextButton(onClick = { vm.merge(p.id, o.id); merging = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(o.name, Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onClick = { merging = null }) { Text("Cancel") } },
        )
    }
    if (adding) NameDialog("Add person", "", "Add", onDismiss = { adding = false }) { vm.add(it); adding = false }
    editing?.let { p -> NameDialog("Rename", p.name, "Save", onDismiss = { editing = null }) { vm.rename(p.id, it); editing = null } }
    removing?.let { p ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${p.name}?") },
            text = { Text("Their entries stay, but will no longer say who spent them.") },
            confirmButton = { TextButton(onClick = { vm.remove(p.id); removing = null }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { KField(name, { name = it }, "Name", placeholder = "e.g. Aama") },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Required: which categories. Optional (folded): whether to touch already-set expenses and future ones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignSheet(p: PersonEntity, cats: List<CategoryEntity>, onDismiss: () -> Unit, onAssign: (Set<String>, Boolean, Boolean) -> Unit) {
    var picked by remember { mutableStateOf(cats.filter { it.defaultSpentBy == p.id }.map { it.id }.toSet()) }
    var onlyUnset by remember { mutableStateOf(true) }
    var asDefault by remember { mutableStateOf(true) }
    val parents = cats.filter { it.parentId == null }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text("Spent by ${p.name}", style = MaterialTheme.typography.titleLarge)
                Text("Pick the categories ${p.name} usually spends in.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
                    if (onlyUnset) "Only expenses with nobody set" else "All their expenses",
                    if (asDefault) "new ones too" else "not new ones",
                ).joinToString(" · "),
            ) {
                KToggleRow("Only expenses with nobody set", onlyUnset, { onlyUnset = it }, subtitle = "Off: also change expenses marked for someone else")
                KToggleRow("Also for new expenses", asDefault, { asDefault = it }, subtitle = "New expenses in these categories start as ${p.name}'s")
            }
            Button(onClick = { onAssign(picked, onlyUnset, asDefault) }, enabled = picked.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 52.dp)) {
                Text("Assign", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, indent: Boolean = false, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who is ${p.name}?") },
        text = {
            Column {
                Text("Linking makes ${p.name}'s own new expenses start as spent by ${p.name}, on their phone too.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinkOption("This is me") { vm.link(p.id, me); onDismiss() }
                when (val m = members) {
                    null -> Text("Looking for family members…", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall)
                    else -> {
                        if (m.isEmpty()) Text("No family members found. Invite them from More → Family, then link them here.",
                            Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        m.forEach { fm -> LinkOption(fm.name) { vm.link(p.id, fm.userId); onDismiss() } }
                    }
                }
                if (p.userId != null) TextButton(onClick = { vm.link(p.id, null); onDismiss() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Unlink", Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LinkOption(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label, Modifier.fillMaxWidth()) }
}
