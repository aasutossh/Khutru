package app.khutru.ui.tags

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.khutru.ui.components.Display
import app.khutru.ui.components.DonutSlice
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LabeledDonut
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.reports.ChartPalette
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

@Composable
fun TagsScreen(onBack: () -> Unit, onOpen: (String) -> Unit, vm: TagsViewModel = viewModel(factory = TagsViewModel.Factory)) {
    val list by vm.summaries.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var creating by remember { mutableStateOf(false) }
    val tags = list
    KPage(
        title = "Tags",
        onBack = onBack,
        subtitle = "Group entries for a trip, a wedding or a project.",
        floatingActionButton = {
            if (!tags.isNullOrEmpty()) ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New tag") })
        },
    ) {
        if (tags == null) return@KPage
        if (tags.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Tag, "No tags yet",
                        "A tag shows what a trip or event cost across all categories. Add one here or on any entry.") {
                        Button(onClick = { creating = true }, Modifier.heightIn(min = 48.dp)) { Text("New tag") }
                    }
                }
            }
            return@KPage
        }
        val on = tags.firstOrNull { it.tagId == active }
        if (on != null) {
            item(key = "on-label") { KSectionLabel("On for new entries") }
            item(key = "on") {
                KCard { KNavRow("#" + on.name, span(on, d) ?: "No entries yet", Icons.Filled.Tag, on.spent.takeIf { it > 0 }?.let { d.money(it) }) { onOpen(on.tagId) } }
            }
        }
        val rest = tags.filter { it.tagId != active }
        if (rest.isNotEmpty()) {
            if (on != null) item(key = "rest-label") { KSectionLabel("All tags") }
            item(key = "rest") {
                KCard {
                    rest.forEachIndexed { i, t ->
                        if (i > 0) KDivider()
                        KNavRow("#" + t.name, span(t, d) ?: "No entries yet", Icons.Filled.Tag, t.spent.takeIf { it > 0 }?.let { d.money(it) }) { onOpen(t.tagId) }
                    }
                }
            }
        }
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        var addToNew by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New tag") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KField(name, { name = it }, "Name", placeholder = "Pokhara trip")
                    KToggleRow("Add to new entries", addToNew, { addToNew = it }, subtitle = "Until you switch it off")
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.create(name, addToNew); creating = false }) { Text("Add tag") } },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
        )
    }
}

private fun span(t: TagSummary, d: Display): String? {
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

@Composable
fun TagDetailScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, vm: TagDetailViewModel = viewModel(factory = TagDetailViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val sum = s.summary
    var left by remember { mutableStateOf(false) }
    // The tag was deleted elsewhere: leave once (not again after "Delete" already went back).
    if (s.loaded && sum == null) { if (!left) androidx.compose.runtime.LaunchedEffect(Unit) { left = true; onBack() }; return }
    KPage(
        title = sum?.name?.let { "#$it" } ?: "Tag",
        onBack = onBack,
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More actions") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename tag") }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(text = { Text("Delete tag", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; deleting = true })
                }
            }
        },
    ) {
        if (!s.loaded || sum == null) return@KPage
        item(key = "total") {
            KCard {
                Text("Spent", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(sum.spent), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (sum.received > 0) Text("Received " + d.money(sum.received) + " · net " + d.money(sum.spent - sum.received))
                span(sum, d)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                KDivider()
                KToggleRow("Add to new entries", s.active, vm::setActive, subtitle = "While the trip or event lasts")
            }
        }
        if (s.byCategory.isNotEmpty()) item(key = "by-category") {
            val tops = s.categories.values.filter { it.parentId == null }.associateBy { it.name }
            KCard {
                KCardTitle("By category")
                if (s.byCategory.size > 1) LabeledDonut(
                    s.byCategory.mapIndexed { i, (name, amount) ->
                        DonutSlice(name, amount, tops[name]?.color?.let { androidx.compose.ui.graphics.Color(it) } ?: ChartPalette[i % ChartPalette.size])
                    },
                    center = "Spent" to d.money(sum.spent, compact = true),
                )
                s.byCategory.forEach { (name, amount) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(d.money(amount), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item(key = "entries") {
            KCard(padding = PaddingValues(vertical = 8.dp)) {
                Box(Modifier.padding(horizontal = 16.dp)) { KCardTitle("Entries") }
                if (s.entries.isEmpty()) Text("Entries with this tag show here.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.entries.forEach { t ->
                    TxnRow(t, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(t.txn.id) })
                }
            }
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(sum?.name.orEmpty()) }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Rename tag") },
            text = { KField(name, { name = it }, "Name") },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } })
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete #${sum?.name}?") },
        text = { Text("Its entries stay; only the tag is removed from them.") },
        confirmButton = { TextButton(onClick = { vm.delete(); deleting = false; left = true; onBack() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}
