package app.khutru.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.data.BackupException
import app.khutru.data.BackupInfo
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class BackupUi(
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    /** File picked for restore, waiting for confirmation. */
    val pending: Pair<Uri, BackupInfo>? = null,
)

class BackupViewModel(private val c: AppContainer, private val app: android.app.Application) : ViewModel() {
    private val _ui = MutableStateFlow(BackupUi())
    val ui = _ui.asStateFlow()

    private fun run(block: suspend () -> String) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, message = null, error = null) }
        try { val m = block(); _ui.update { it.copy(busy = false, message = m) } }
        catch (e: BackupException) { _ui.update { it.copy(busy = false, error = e.message) } }
        catch (e: Exception) { _ui.update { it.copy(busy = false, error = "Failed: ${e.message ?: e.javaClass.simpleName}") } }
    }

    fun save(uri: Uri) = run {
        val info = app.contentResolver.openOutputStream(uri, "wt")?.use { c.backup.write(it) } ?: throw BackupException("Could not open the file.")
        "Saved ${info.total} records (${info.rows["txn"] ?: 0} entries, ${info.rows["account"] ?: 0} accounts)."
    }

    fun inspect(uri: Uri) = run {
        val info = app.contentResolver.openInputStream(uri)?.use { c.backup.inspect(it) } ?: throw BackupException("Could not open the file.")
        _ui.update { it.copy(pending = uri to info) }
        ""
    }

    fun confirmRestore() {
        val (uri, _) = _ui.value.pending ?: return
        _ui.update { it.copy(pending = null) }
        run {
            val info = app.contentResolver.openInputStream(uri)?.use { c.backup.restore(it) } ?: throw BackupException("Could not open the file.")
            "Restored ${info.total} records."
        }
    }

    fun cancelRestore() = _ui.update { it.copy(pending = null) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])
                BackupViewModel(container(), app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = viewModel(factory = BackupViewModel.Factory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::save) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::inspect) }

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Backup & restore") })
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Save a backup", style = MaterialTheme.typography.titleMedium)
                    Text("One JSON file with all accounts, entries, categories, budgets, loans, recurring payments and rules. " +
                        "Save it to Downloads or Google Drive. Receipt photos, app settings and unreviewed bank SMS are not included. " +
                        "The file is not encrypted: anyone who gets it can read your entries.")
                    Button(enabled = !ui.busy, onClick = { create.launch("khutru-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
                }
            }
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Restore", style = MaterialTheme.typography.titleMedium)
                    Text("Replaces everything on this phone with the backup. You will see what the file contains before anything changes.")
                    OutlinedButton(enabled = !ui.busy, onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                        Text("Restore from file")
                    }
                }
            }
            ui.message?.takeIf { it.isNotEmpty() }?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    ui.pending?.let { (_, info) ->
        val created = Instant.ofEpochMilli(info.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("Replace all data?") },
            text = {
                Text("Backup from ${d.date(created)}: ${info.rows["txn"] ?: 0} entries, ${info.rows["account"] ?: 0} accounts, " +
                    "${info.rows["category"] ?: 0} categories, ${info.total} records in all.\n\nEverything currently on this phone will be replaced. " +
                    "Save a backup first if you are unsure.")
            },
            confirmButton = { TextButton(onClick = vm::confirmRestore) { Text("Replace", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } },
        )
    }
}
