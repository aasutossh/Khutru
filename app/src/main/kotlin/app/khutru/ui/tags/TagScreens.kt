package app.khutru.ui.tags

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TagSummary
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class TagsViewModel(private val c: AppContainer) : ViewModel() {
    val summaries = c.tags.summaries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val active = c.tags.activeTagId.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun create(name: String, makeActive: Boolean) = viewModelScope.launch {
        val id = c.tags.findOrCreate(name)
        if (makeActive) c.tags.setActive(id)
    }
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { TagsViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagsScreen(onBack: () -> Unit, onOpen: (String) -> Unit, vm: TagsViewModel = viewModel(factory = TagsViewModel.Factory)) {
    val list by vm.summaries.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var creating by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Tags") }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { creating = true }, modifier = Modifier.semantics { contentDescription = "New tag" },icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New tag") }) },
    ) { inner ->
        val tags = list ?: return@Scaffold
        if (tags.isEmpty()) {
            EmptyState(Icons.Filled.Tag, "No tags yet",
                "Tags group entries across categories, like a trip, a wedding or a house project, so you can see what it all cost. " +
                    "Add them on any entry, or make one here and switch it on while the trip lasts.", Modifier.padding(inner))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(inner)) {
            items(tags, key = { it.tagId }) { t ->
                ListItem(
                    modifier = Modifier.clickable { onOpen(t.tagId) },
                    leadingContent = { Icon(Icons.Filled.Tag, null, tint = if (t.tagId == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(t.name + if (t.tagId == active) "  · on for new entries" else "") },
                    supportingContent = { Text(span(t, d) ?: "No entries yet") },
                    trailingContent = { if (t.spent > 0) Text(d.money(t.spent), fontWeight = FontWeight.SemiBold) },
                )
            }
        }
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        var on by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New tag") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, placeholder = { Text("Pokhara trip") })
                    Row(Modifier.toggleable(value = on, role = Role.Switch, onValueChange = { on = it }), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Add to new entries")
                            Text("Until you switch it off", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(on, null)
                    }
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.create(name, on); creating = false }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
        )
    }
}

private fun span(t: TagSummary, d: app.khutru.ui.components.Display): String? {
    if (t.count == 0 || t.firstDate == null || t.lastDate == null) return null
    val zone = ZoneId.systemDefault()
    val a = Instant.ofEpochMilli(t.firstDate).atZone(zone).toLocalDate(); val b = Instant.ofEpochMilli(t.lastDate).atZone(zone).toLocalDate()
    val dates = if (a == b) d.date(a) else d.shortDate(a) + " – " + d.date(b)
    return "${t.count} ${if (t.count == 1) "entry" else "entries"} · $dates"
}

data class TagDetail(
    val summary: TagSummary? = null,
    val entries: List<TxnWithLines> = emptyList(),
    /** Spending by top-level category, largest first. */
    val byCategory: List<Pair<String, Long>> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val active: Boolean = false,
    val loaded: Boolean = false,
)

class TagDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val id: String = checkNotNull(handle["id"])
    val state: StateFlow<TagDetail> = combine(c.tags.summaries, c.tags.entries(id), c.categories.categories, c.accounts.accounts, c.tags.activeTagId) { sums, list, cats, accs, active ->
        val catMap = cats.associateBy { it.id }
        fun top(id: String?): String {
            var cat = id?.let { catMap[it] } ?: return "Uncategorised"
            while (cat.parentId != null) cat = catMap[cat.parentId] ?: break
            return cat.name
        }
        val byCat = list.filter { it.txn.type == TxnType.EXPENSE }.flatMap { t -> t.lines.filter { !it.deleted }.map { top(it.categoryId) to it.amount } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.toList().sortedByDescending { it.second }
        TagDetail(sums.firstOrNull { it.tagId == id }, list, byCat, catMap, accs.associate { it.id to it.name }, accs.associate { it.id to it.currency },
            active == id, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagDetail())

    fun setActive(on: Boolean) = viewModelScope.launch { c.tags.setActive(if (on) id else null) }
    fun rename(name: String) = viewModelScope.launch { c.tags.rename(id, name) }
    fun delete() = viewModelScope.launch { c.tags.delete(id) }
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { TagDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagDetailScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, vm: TagDetailViewModel = viewModel(factory = TagDetailViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val sum = s.summary
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(sum?.name?.let { "#$it" } ?: "Tag") },
            actions = {
                IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, "Rename") }
                IconButton(onClick = { deleting = true }) { Icon(Icons.Filled.Delete, "Delete") }
            },
        )
    }) { inner ->
        if (!s.loaded) return@Scaffold
        if (sum == null) { onBack(); return@Scaffold }
        LazyColumn(Modifier.fillMaxSize().padding(inner), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Spent", style = MaterialTheme.typography.labelLarge)
                        Text(d.money(sum.spent), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        if (sum.received > 0) Text("Received " + d.money(sum.received) + " · net " + d.money(sum.spent - sum.received))
                        span(sum, d)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().toggleable(value = s.active, role = Role.Switch, onValueChange = vm::setActive).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Add to new entries")
                        Text("While a trip or event lasts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(s.active, null)
                }
            }
            if (s.byCategory.isNotEmpty()) item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("By category", style = MaterialTheme.typography.titleMedium)
                    val max = s.byCategory.first().second.coerceAtLeast(1)
                    s.byCategory.forEach { (name, amount) ->
                        Row { Text(name, Modifier.weight(1f)); Text(d.money(amount)) }
                        LinearProgressIndicator(progress = { amount.toFloat() / max }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
                    }
                }
            }
            item { Text("Entries", Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium) }
            items(s.entries, key = { it.txn.id }) { t ->
                TxnRow(t, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(t.txn.id) })
            }
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(sum?.name.orEmpty()) }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Rename tag") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } })
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete #${sum?.name}?") },
        text = { Text("Its entries stay; only the tag is removed from them.") },
        confirmButton = { TextButton(onClick = { vm.delete(); deleting = false; onBack() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}
