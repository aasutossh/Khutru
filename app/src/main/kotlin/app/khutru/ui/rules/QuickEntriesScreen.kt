package app.khutru.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.khutru.data.QuickEntry
import app.khutru.data.db.TxnType
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class QuickEntriesViewModel(private val c: AppContainer) : ViewModel() {
    val all = c.templates.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun rename(id: String, name: String) = viewModelScope.launch { c.templates.rename(id, name) }
    fun delete(id: String) = viewModelScope.launch { c.templates.delete(id) }
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { QuickEntriesViewModel(container()) } } }
}

@Composable
fun QuickEntriesScreen(onBack: () -> Unit, onUse: () -> Unit, vm: QuickEntriesViewModel = viewModel(factory = QuickEntriesViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var renaming by remember { mutableStateOf<QuickEntry?>(null) }
    var deleting by remember { mutableStateOf<QuickEntry?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    KPage(title = "Quick entries", onBack = onBack, subtitle = "One-tap chips at the top of a new entry.") {
        if (all.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Bolt, "No quick entries yet",
                        "Fill in something you add often, like tea or bus fare, then tap the bookmark icon at the top of the entry.") {
                        Button(onClick = onUse, Modifier.heightIn(min = 48.dp)) { Text("Add an entry") }
                    }
                }
            }
            return@KPage
        }
        item(key = "list") {
            KCard {
                KCardTitle("Saved", "Tap one on a new entry, check it, Save.")
                all.forEachIndexed { i, q ->
                    if (i > 0) KDivider()
                    val t = q.template
                    val account = accounts.firstOrNull { it.id == t.accountId }
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { menuFor = q.id }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Filled.Bolt, MaterialTheme.colorScheme.primary, size = 36.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(q.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(
                                when (t.type) { TxnType.INCOME -> "Income"; TxnType.TRANSFER -> "Transfer"; else -> "Expense" },
                                if (t.amount > 0) d.money(t.amount, d.currency(account?.currency ?: "NPR")) else "amount each time",
                                account?.name ?: "missing account",
                            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { menuFor = q.id }) { Icon(Icons.Filled.MoreVert, "Actions for ${q.name}") }
                            DropdownMenu(expanded = menuFor == q.id, onDismissRequest = { menuFor = null }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { renaming = q; menuFor = null })
                                DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) }, onClick = { deleting = q; menuFor = null })
                            }
                        }
                    }
                }
            }
        }
    }
    renaming?.let { q ->
        var name by remember(q.id) { mutableStateOf(q.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
            text = { KField(name, { name = it }, "Name") },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(q.id, name); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
    deleting?.let { q ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete \"${q.name}\"?") },
            text = { Text("Entries made with it stay.") },
            confirmButton = { TextButton(onClick = { vm.delete(q.id); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
