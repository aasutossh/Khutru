package app.khutru.ui.settings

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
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

/** Editor target: edit an existing category, or create one (optionally under a parent). */
private sealed interface Editing {
    data class Existing(val cat: CategoryEntity, val uses: Int, val hasChildren: Boolean) : Editing
    data class New(val type: CategoryType, val parent: CategoryEntity?) : Editing
}

@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = viewModel(factory = CategoriesViewModel.Factory)) {
    val tree by vm.tree.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var merging by remember { mutableStateOf<CategoryEntity?>(null) }
    val type = if (tab == 0) CategoryType.EXPENSE else CategoryType.INCOME
    val shown = tree.filter { it.cat.type == type }
    val (active, archived) = shown.partition { !it.cat.archived }

    KPage(
        title = "Categories",
        onBack = onBack,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { editing = Editing.New(type, null) }, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New category") })
        },
    ) {
        item(key = "type") {
            KChoiceChips(listOf(0 to "Spending", 1 to "Income"), tab, { tab = it }, Modifier.padding(horizontal = 20.dp))
        }
        if (shown.isEmpty()) item(key = "empty") {
            KCard {
                Text("No ${if (tab == 0) "spending" else "income"} categories yet. Add one with New category.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        active.forEach { node -> item(key = node.cat.id) { CategoryCard(node, onEdit = { editing = it }, onAddSub = { editing = Editing.New(type, node.cat) }) } }
        if (archived.isNotEmpty()) {
            item(key = "archived-label") { KSectionLabel("Archived") }
            archived.forEach { node -> item(key = node.cat.id) { CategoryCard(node, onEdit = { editing = it }, onAddSub = { editing = Editing.New(type, node.cat) }) } }
        }
    }

    editing?.let { e ->
        CategorySheet(e, onDismiss = { editing = null },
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
                    Text("Its entries move to the category you pick, then \"${from.name}\" is removed.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    targets.forEach { t ->
                        Text((t.parentId?.let { names[it] + " › " } ?: "") + t.name,
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { vm.merge(from.id, t.id); merging = null }.padding(vertical = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { merging = null }) { Text("Cancel") } },
        )
    }
}

private fun entries(n: Int) = if (n == 1) "1 entry" else "$n entries"

/** One top-level category and its subcategories, in one card. */
@Composable
private fun CategoryCard(node: CategoryNode, onEdit: (Editing) -> Unit, onAddSub: () -> Unit) {
    val color = colorOf(node.cat.color, MaterialTheme.colorScheme.primary)
    KCard(padding = PaddingValues(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onEdit(Editing.Existing(node.cat, node.uses, node.children.isNotEmpty())) },
            verticalAlignment = Alignment.CenterVertically) {
            IconBadge(KIcons.of(node.cat.icon), color, size = 36.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(node.cat.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entries(node.uses + node.children.sumOf { it.second }), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onAddSub) { Icon(Icons.Filled.Add, "Add subcategory to ${node.cat.name}") }
        }
        node.children.forEach { (ch, uses) ->
            KDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onEdit(Editing.Existing(ch, uses, false)) }.padding(start = 48.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(ch.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (ch.archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                Text(if (ch.archived) "Archived" else entries(uses), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(
    e: Editing, onDismiss: () -> Unit, onSave: (String, String?, Int?) -> Unit,
    onArchive: () -> Unit, onDelete: () -> Unit, onMerge: () -> Unit,
) {
    val existing = (e as? Editing.Existing)?.cat
    val parent = (e as? Editing.New)?.parent
    val isSub = existing?.parentId != null || parent != null
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var icon by remember { mutableStateOf(existing?.icon) }
    var color by remember { mutableStateOf(existing?.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(when { existing != null -> "Edit category"; parent != null -> "New subcategory of ${parent.name}"; else -> "New category" },
                Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!isSub) {
                    IconBadge(KIcons.of(icon), colorOf(color, MaterialTheme.colorScheme.primary), size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                }
                KField(name, { name = it.take(40) }, "Name", Modifier.weight(1f))
            }
            if (!isSub) KMoreOptions(
                title = "Icon and colour",
                summary = listOfNotNull("Icon chosen".takeIf { icon != null }, "colour chosen".takeIf { color != null })
                    .joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "Default look" },
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    KIcons.categoryKeys.forEach { k ->
                        val sel = icon == k
                        Box(Modifier.size(48.dp).clip(CircleShape)
                            .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .semantics { selected = sel; role = Role.RadioButton }
                            .clickable { icon = k }, contentAlignment = Alignment.Center) { Icon(KIcons.of(k), k) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Swatches.forEachIndexed { i, sw ->
                        val sel = color == sw.toArgb()
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable { color = sw.toArgb() }
                            .semantics { contentDescription = "Colour ${i + 1}"; selected = sel; role = Role.RadioButton },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(34.dp).clip(CircleShape).background(sw)
                                .border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                        }
                    }
                }
            }
            Button(onClick = { onSave(name.trim(), icon, color) }, enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 52.dp)) {
                Text(if (existing != null) "Save" else "Add category", style = MaterialTheme.typography.titleMedium)
            }
            if (e is Editing.Existing) {
                if (e.uses > 0) Text("Used by ${entries(e.uses)}. Archive hides it from pickers; merge moves its entries.",
                    Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onArchive, Modifier.heightIn(min = 48.dp)) { Text(if (e.cat.archived) "Restore" else "Archive") }
                    if (e.uses > 0 || e.hasChildren) TextButton(onClick = onMerge, Modifier.heightIn(min = 48.dp)) { Text("Merge into…") }
                    if (e.uses == 0 && !e.hasChildren) TextButton(onClick = { confirmDelete = true }, Modifier.heightIn(min = 48.dp)) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete \"${existing?.name}\"?") },
        text = { Text("It has no entries.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
