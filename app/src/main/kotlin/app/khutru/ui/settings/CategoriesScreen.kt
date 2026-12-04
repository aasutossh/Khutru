package app.khutru.ui.settings

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.colorOf
import app.khutru.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Swatches = listOf(
    0xFF4CAF50, 0xFFFF7043, 0xFF42A5F5, 0xFF8D6E63, 0xFFFFCA28, 0xFFEF5350, 0xFF5C6BC0, 0xFFAB47BC,
    0xFFFFA000, 0xFF26A69A, 0xFF78909C, 0xFFEC407A, 0xFF7CB342, 0xFF1E88E5, 0xFF9E9E9E, 0xFF6D4C41,
).map { Color(it) }

data class CategoryNode(val cat: CategoryEntity, val uses: Int, val children: List<Pair<CategoryEntity, Int>>)

class CategoriesViewModel(private val c: AppContainer) : ViewModel() {
    val tree: StateFlow<List<CategoryNode>> = combine(c.categories.categories, c.categories.usage) { cats, usage ->
        val n = usage.associate { it.id to it.n }
        cats.filter { it.parentId == null }.map { p ->
            CategoryNode(p, n[p.id] ?: 0, cats.filter { it.parentId == p.id }.map { it to (n[it.id] ?: 0) })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(e: CategoryEntity) = viewModelScope.launch { c.categories.save(e) }
    fun create(name: String, type: CategoryType, parentId: String?, icon: String?, color: Int?) =
        viewModelScope.launch { c.categories.create(name, type, parentId, icon, color) }
    fun delete(id: String) = viewModelScope.launch { c.categories.deleteUnused(id) }
    fun merge(from: String, to: String) = viewModelScope.launch { c.categories.merge(from, to) }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { CategoriesViewModel(container()) } } }
}

/** Dialog target: edit an existing category, or create one (optionally under a parent). */
private sealed interface Editing {
    data class Existing(val cat: CategoryEntity, val uses: Int, val hasChildren: Boolean) : Editing
    data class New(val type: CategoryType, val parent: CategoryEntity?) : Editing
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = viewModel(factory = CategoriesViewModel.Factory)) {
    val tree by vm.tree.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var merging by remember { mutableStateOf<CategoryEntity?>(null) }
    val type = if (tab == 0) CategoryType.EXPENSE else CategoryType.INCOME
    val shown = tree.filter { it.cat.type == type }

    Scaffold(
        topBar = { TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Categories") }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { editing = Editing.New(type, null) }, modifier = Modifier.semantics { contentDescription = "New category" },icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Category") }) },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Expense") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Income") })
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(shown.sortedBy { it.cat.archived }, key = { it.cat.id }) { node ->
                    val color = colorOf(node.cat.color, MaterialTheme.colorScheme.primary)
                    Column {
                        ListItem(
                            modifier = Modifier.clickable { editing = Editing.Existing(node.cat, node.uses, node.children.isNotEmpty()) },
                            leadingContent = { IconBadge(KIcons.of(node.cat.icon), color) },
                            headlineContent = { Text(node.cat.name + if (node.cat.archived) " (archived)" else "") },
                            supportingContent = { Text("${node.uses + node.children.sumOf { it.second }} entries · ${node.children.size} sub") },
                            trailingContent = { IconButton(onClick = { editing = Editing.New(type, node.cat) }) { Icon(Icons.Filled.Add, "Add subcategory") } },
                        )
                        node.children.forEach { (ch, uses) ->
                            ListItem(
                                modifier = Modifier.clickable { editing = Editing.Existing(ch, uses, false) }.padding(start = 40.dp),
                                headlineContent = { Text(ch.name + if (ch.archived) " (archived)" else "", style = MaterialTheme.typography.bodyLarge) },
                                supportingContent = { Text("$uses entries") },
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { e ->
        CategoryDialog(e, onDismiss = { editing = null },
            onSave = { name, icon, color ->
                when (e) {
                    is Editing.Existing -> vm.save(e.cat.copy(name = name, icon = icon, color = color))
                    is Editing.New -> vm.create(name, e.type, e.parent?.id, icon ?: e.parent?.icon, color ?: e.parent?.color)
                }
                editing = null
            },
            onArchive = { (e as? Editing.Existing)?.let { vm.save(it.cat.copy(archived = !it.cat.archived)) }; editing = null },
            onDelete = { (e as? Editing.Existing)?.let { vm.delete(it.cat.id) }; editing = null },
            onMerge = { merging = (e as? Editing.Existing)?.cat; editing = null },
        )
    }
    merging?.let { from ->
        val targets = tree.filter { it.cat.type == from.type }.flatMap { n -> listOf(n.cat) + n.children.map { it.first } }
            .filter { it.id != from.id && it.parentId != from.id && !it.archived }
        val names = tree.flatMap { n -> listOf(n.cat) + n.children.map { it.first } }.associate { it.id to it.name }
        AlertDialog(
            onDismissRequest = { merging = null },
            title = { Text("Merge \"${from.name}\" into…") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text("All its entries move to the category you pick, then \"${from.name}\" is removed.", style = MaterialTheme.typography.bodySmall)
                    targets.forEach { t ->
                        Text((t.parentId?.let { names[it] + " › " } ?: "") + t.name,
                            Modifier.fillMaxWidth().clickable { vm.merge(from.id, t.id); merging = null }.padding(vertical = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { merging = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    e: Editing, onDismiss: () -> Unit, onSave: (String, String?, Int?) -> Unit,
    onArchive: () -> Unit, onDelete: () -> Unit, onMerge: () -> Unit,
) {
    val existing = (e as? Editing.Existing)?.cat
    val isSub = existing?.parentId != null || (e is Editing.New && e.parent != null)
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var icon by remember { mutableStateOf(existing?.icon) }
    var color by remember { mutableStateOf(existing?.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(when { existing != null -> "Edit category"; isSub -> "New subcategory of ${(e as Editing.New).parent!!.name}"; else -> "New category" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true)
                if (!isSub) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        KIcons.categoryKeys.forEach { k ->
                            val sel = icon == k
                            Box(Modifier.size(40.dp).clip(CircleShape).background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { icon = k }, contentAlignment = Alignment.Center) { Icon(KIcons.of(k), k) }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Swatches.forEach { sw ->
                            val sel = color == sw.toArgb()
                            Box(Modifier.size(32.dp).clip(CircleShape).background(sw)
                                .border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = sw.toArgb() })
                        }
                    }
                }
                if (e is Editing.Existing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onArchive) { Text(if (e.cat.archived) "Restore" else "Archive") }
                        if (e.uses > 0 || e.hasChildren) TextButton(onClick = onMerge) { Text("Merge…") }
                        if (e.uses == 0 && !e.hasChildren) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                    if (e.uses > 0) Text("Used by ${e.uses} entries: archive hides it from pickers, merge moves its entries.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), icon, color) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete \"${existing?.name}\"?") },
        text = { Text("It has no entries.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
