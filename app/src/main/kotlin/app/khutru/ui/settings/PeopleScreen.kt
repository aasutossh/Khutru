package app.khutru.ui.settings

import androidx.compose.foundation.layout.Arrangement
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
    fun add(name: String) = viewModelScope.launch { c.people.add(name) }
    fun rename(id: String, name: String) = viewModelScope.launch { c.people.rename(id, name) }
    fun remove(id: String) = viewModelScope.launch { c.people.remove(id) }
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
            items(people, key = { it.id }) { p ->
                ListItem(
                    modifier = Modifier.animateItem(),
                    leadingContent = { Icon(Icons.Filled.Person, null) },
                    headlineContent = { Text(p.name) },
                    trailingContent = {
                        androidx.compose.foundation.layout.Row {
                            IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Edit, "Rename") }
                            IconButton(onClick = { removing = p }) { Icon(Icons.Filled.Delete, "Remove") }
                        }
                    },
                )
            }
        }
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
