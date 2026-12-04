package app.khutru.ui.rules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickEntriesScreen(onBack: () -> Unit, onUse: () -> Unit, vm: QuickEntriesViewModel = viewModel(factory = QuickEntriesViewModel.Factory)) {
    val all by vm.all.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var renaming by remember { mutableStateOf<QuickEntry?>(null) }
    var deleting by remember { mutableStateOf<QuickEntry?>(null) }
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Quick entries") })
    }) { inner ->
        if (all.isEmpty()) {
            EmptyState(Icons.Filled.Bolt, "No quick entries yet",
                "On a new entry, fill in something you add often (tea, bus fare, milk) and tap the bookmark icon at the top. " +
                    "It then shows as a one-tap chip on every new entry.", Modifier.padding(inner)) {
                TextButton(onClick = onUse) { Text("Add an entry") }
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(inner)) {
            item {
                Text("Shown as chips at the top of a new entry. Tap one, check, Save.", Modifier.padding(16.dp, 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(all, key = { it.id }) { q ->
                val t = q.template
                val account = accounts.firstOrNull { it.id == t.accountId }
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Bolt, null) },
                    headlineContent = { Text(q.name) },
                    supportingContent = {
                        Text(listOfNotNull(
                            when (t.type) { TxnType.INCOME -> "Income"; TxnType.TRANSFER -> "Transfer"; else -> "Expense" },
                            if (t.amount > 0) d.money(t.amount, d.currency(account?.currency ?: "NPR")) else "amount each time",
                            account?.name ?: "missing account",
                        ).joinToString(" · "))
                    },
                    trailingContent = {
                        Column(verticalArrangement = Arrangement.Center) {
                            androidx.compose.foundation.layout.Row {
                                IconButton(onClick = { renaming = q }) { Icon(Icons.Filled.Edit, "Rename") }
                                IconButton(onClick = { deleting = q }) { Icon(Icons.Filled.Delete, "Delete") }
                            }
                        }
                    },
                )
            }
        }
    }
    renaming?.let { q ->
        var name by remember(q.id) { mutableStateOf(q.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(q.id, name); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
    deleting?.let { q ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete \"${q.name}\"?") },
            text = { Text("Entries made with it stay.") },
            confirmButton = { TextButton(onClick = { vm.delete(q.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
