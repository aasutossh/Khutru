package app.khutru.ui.settings

import app.khutru.perf
import app.khutru.data.BackupCrypto
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
    /** File picked for restore, waiting for confirmation (with its password when encrypted). */
    val pending: Pair<Uri, BackupInfo>? = null,
    val pendingPassword: String? = null,
    /** An encrypted backup picked for restore, waiting for its password. */
    val needsPassword: Uri? = null,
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

    /** Password for the next save (null = plain JSON). */
    private var savePassword: String? = null
    fun prepareSave(password: String?) { savePassword = password }

    fun save(uri: Uri) = run {
        val pw = savePassword; savePassword = null
        val t0 = System.nanoTime()
        val info = app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            if (pw != null) c.backup.write(BackupCrypto.encrypting(out, pw.toCharArray())) else c.backup.write(out)
        } ?: throw BackupException("Could not open the file.")
        perf("backup saved (encrypted=${pw != null}) in ${(System.nanoTime() - t0) / 1_000_000} ms") {}
        "Saved ${info.total} records (${info.rows["txn"] ?: 0} entries, ${info.rows["account"] ?: 0} accounts)" +
            if (pw != null) ", protected with your password. Keep the password safe: without it the file cannot be opened." else "."
    }

    private fun <T> open(uri: Uri, password: String?, block: suspend (java.io.InputStream) -> T): suspend () -> T = {
        val raw = app.contentResolver.openInputStream(uri)?.buffered() ?: throw BackupException("Could not open the file.")
        raw.use { s -> block(if (password != null) BackupCrypto.decrypting(s, password.toCharArray()) else s) }
    }

    fun inspect(uri: Uri, password: String? = null) = run {
        if (password == null) {
            val encrypted = app.contentResolver.openInputStream(uri)?.buffered()?.use { BackupCrypto.isEncrypted(it) } ?: false
            if (encrypted) { _ui.update { it.copy(needsPassword = uri) }; return@run "" }
        }
        val info = open(uri, password) { c.backup.inspect(it) }()
        _ui.update { it.copy(pending = uri to info, pendingPassword = password, needsPassword = null) }
        ""
    }

    fun confirmRestore() {
        val (uri, _) = _ui.value.pending ?: return
        val pw = _ui.value.pendingPassword
        _ui.update { it.copy(pending = null, pendingPassword = null) }
        run {
            val info = open(uri, pw) { c.backup.restore(it) }()
            "Restored ${info.total} records."
        }
    }

    fun cancelRestore() = _ui.update { it.copy(pending = null, pendingPassword = null, needsPassword = null) }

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
    val createProtected = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(vm::save) }
    var protect by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var askingPassword by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::inspect) }

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Backup & restore") })
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Save a backup", style = MaterialTheme.typography.titleMedium)
                    Text("One file with all accounts, entries, categories, budgets, loans, recurring payments, rules and tags. " +
                        "Save it to Downloads or Google Drive. Receipt photos, app settings and unreviewed bank SMS are not included.")
                    Row(Modifier.toggleable(value = protect, role = Role.Switch, onValueChange = { protect = it }), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Protect with a password")
                            Text(if (protect) "Encrypted: unreadable without the password, which cannot be recovered"
                                else "Plain file: anyone who gets it can read your entries",
                                style = MaterialTheme.typography.bodySmall, color = if (protect) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        }
                        androidx.compose.material3.Switch(protect, null)
                    }
                    Button(enabled = !ui.busy, onClick = {
                        if (protect) askingPassword = true
                        else { vm.prepareSave(null); create.launch("khutru-backup-${LocalDate.now()}.json") }
                    }) { Text("Save backup") }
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

    if (askingPassword) {
        var pw by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        val ok = pw.length >= 8 && pw == again
        AlertDialog(
            onDismissRequest = { askingPassword = false },
            title = { Text("Backup password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("At least 8 characters. Write it down somewhere safe: without it this backup cannot be restored.",
                        style = MaterialTheme.typography.bodySmall)
                    PasswordField(pw, { pw = it }, "Password")
                    PasswordField(again, { again = it }, "Repeat password", isError = again.isNotEmpty() && again != pw)
                }
            },
            confirmButton = {
                TextButton(enabled = ok, onClick = {
                    askingPassword = false; vm.prepareSave(pw); createProtected.launch("khutru-backup-${LocalDate.now()}.khutru")
                }) { Text("Choose where to save") }
            },
            dismissButton = { TextButton(onClick = { askingPassword = false }) { Text("Cancel") } },
        )
    }
    ui.needsPassword?.let { uri ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text("Password for this backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This backup is protected. Enter the password used when it was saved.")
                    PasswordField(pw, { pw = it }, "Password")
                    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(enabled = pw.isNotEmpty() && !ui.busy, onClick = { vm.inspect(uri, pw) }) { Text("Open") } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } },
        )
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

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, isError: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedTextField(value, onChange, singleLine = true, label = { Text(label) }, isError = isError,
        visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") } },
        modifier = Modifier.fillMaxWidth())
}
