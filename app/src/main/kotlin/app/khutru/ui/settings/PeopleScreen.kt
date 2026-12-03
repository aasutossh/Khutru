package app.khutru.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import app.khutru.data.db.PersonEntity
import app.khutru.ui.components.EmptyState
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
    var menuFor by remember { mutableStateOf<PersonEntity?>(null) }
    var assigning by remember { mutableStateOf<PersonEntity?>(null) }
    var linking by remember { mutableStateOf<PersonEntity?>(null) }
    var merging by remember { mutableStateOf<PersonEntity?>(null) }
    val me by vm.me.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("People") },
            actions = { IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, "Add person") } },
        )
    }) { inner ->
        if (people.isEmpty()) {
            EmptyState(Icons.Filled.Person, "No people yet",
                "Add family members to mark who spent each expense, then see spending per person in Reports.",
                Modifier.padding(inner)) { TextButton(onClick = { adding = true }) { Text("Add person") } }
        } else LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            message?.let { m -> item { Text(m, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary) } }
            items(people, key = { it.id }) { p ->
                val defaults = categories.filter { it.defaultSpentBy == p.id }
                ListItem(
                    modifier = Modifier.animateItem(),
                    leadingContent = { Icon(Icons.Filled.Person, null) },
                    headlineContent = { Text(p.name) },
                    supportingContent = {
                        Text(listOfNotNull(
                            when (p.userId) { null -> "Not linked"; me -> "This is you"; else -> "Linked to a family member" },
                            defaults.takeIf { it.isNotEmpty() }?.let { "Default for " + it.joinToString { c -> c.name } },
                        ).joinToString(" · "), maxLines = 2)
                    },
                    trailingContent = {
                        androidx.compose.foundation.layout.Box {
                            IconButton(onClick = { menuFor = p }) { Icon(Icons.Filled.MoreVert, "Actions") }
                            androidx.compose.material3.DropdownMenu(expanded = menuFor?.id == p.id, onDismissRequest = { menuFor = null }) {
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Assign categories…") }, onClick = { assigning = p; menuFor = null })
                                androidx.compose.material3.DropdownMenuItem(text = { Text(if (p.userId == null) "Link to a family member…" else "Change link…") },
                                    onClick = { linking = p; vm.loadMembers(); menuFor = null })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Rename") }, onClick = { editing = p; menuFor = null })
                                if (people.size > 1) androidx.compose.material3.DropdownMenuItem(text = { Text("Merge into…") }, onClick = { merging = p; menuFor = null })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Remove", color = MaterialTheme.colorScheme.error) }, onClick = { removing = p; menuFor = null })
                            }
                        }
                    },
                )
            }
            item {
                Text("Add people now, even if they don't use Khutru. When they join your family later, link them here: " +
                    "entries already marked with their name stay theirs, and their own new expenses start as spent by them.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    assigning?.let { p -> AssignDialog(p, categories.filter { it.type == app.khutru.data.db.CategoryType.EXPENSE && !it.archived },
        onDismiss = { assigning = null }) { ids, onlyUnset, asDefault -> vm.assign(p.id, ids, onlyUnset, asDefault); assigning = null } }
    linking?.let { p -> LinkDialog(p, me, vm, onDismiss = { linking = null }) }
    merging?.let { p ->
        AlertDialog(
            onDismissRequest = { merging = null },
            title = { Text("Merge ${p.name} into…") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("All of ${p.name}'s entries, category defaults and family link move to the person you pick; ${p.name} is then removed.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    people.filter { it.id != p.id }.forEach { o ->
                        TextButton(onClick = { vm.merge(p.id, o.id); merging = null }, modifier = Modifier.fillMaxWidth()) { Text(o.name, Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onClick = { merging = null }) { Text("Cancel") } },
        )
    }
    if (adding) NameDialog("Add person", "", onDismiss = { adding = false }) { vm.add(it); adding = false }
    editing?.let { p -> NameDialog("Rename", p.name, onDismiss = { editing = null }) { vm.rename(p.id, it); editing = null } }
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
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AssignDialog(p: PersonEntity, cats: List<app.khutru.data.db.CategoryEntity>, onDismiss: () -> Unit,
                         onAssign: (Set<String>, Boolean, Boolean) -> Unit) {
    var picked by remember { mutableStateOf(cats.filter { it.defaultSpentBy == p.id }.map { it.id }.toSet()) }
    var onlyUnset by remember { mutableStateOf(true) }
    var asDefault by remember { mutableStateOf(true) }
    val parents = cats.filter { it.parentId == null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign to ${p.name}") },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Expenses in these categories (and their subcategories) become spent by ${p.name}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                parents.forEach { c ->
                    CheckRow(c.name, c.id in picked) { on -> picked = if (on) picked + c.id else picked - c.id }
                    cats.filter { it.parentId == c.id }.forEach { sub ->
                        CheckRow("   " + sub.name, sub.id in picked || c.id in picked, enabled = c.id !in picked) { on -> picked = if (on) picked + sub.id else picked - sub.id }
                    }
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp))
                CheckRow("Only expenses with nobody set", onlyUnset) { onlyUnset = it }
                CheckRow("Also for new expenses in these categories", asDefault) { asDefault = it }
            }
        },
        confirmButton = { TextButton(enabled = picked.isNotEmpty(), onClick = { onAssign(picked, onlyUnset, asDefault) }) { Text("Assign") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, onValueChange = onChange),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun LinkDialog(p: PersonEntity, me: String, vm: PeopleViewModel, onDismiss: () -> Unit) {
    val members by vm.members.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who is ${p.name}?") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text("Linking makes ${p.name}'s own new expenses start as spent by ${p.name}, on their phone too.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { vm.link(p.id, me); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text("This is me", Modifier.fillMaxWidth()) }
                when (val m = members) {
                    null -> Text("Looking for family members…", style = MaterialTheme.typography.bodySmall)
                    else -> {
                        if (m.isEmpty()) Text("No family members found. Invite them from More → Sync & family; once they join, link them here.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        m.forEach { fm ->
                            TextButton(onClick = { vm.link(p.id, fm.userId); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text(fm.name, Modifier.fillMaxWidth()) }
                        }
                    }
                }
                if (p.userId != null) TextButton(onClick = { vm.link(p.id, null); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Unlink", Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
