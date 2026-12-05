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
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.i18n.t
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
        catch (e: Exception) { _ui.update { it.copy(busy = false, error = t("Failed: {0}", e.message ?: e.javaClass.simpleName)) } }
    }

    /** Password for the next save (null = plain JSON). */
    private var savePassword: String? = null
    fun prepareSave(password: String?) { savePassword = password }

    fun save(uri: Uri) = run {
        val pw = savePassword; savePassword = null
        val t0 = System.nanoTime()
        val info = app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            if (pw != null) c.backup.write(BackupCrypto.encrypting(out, pw.toCharArray())) else c.backup.write(out)
        } ?: throw BackupException(t("Could not open the file."))
        perf("backup saved (encrypted=${pw != null}) in ${(System.nanoTime() - t0) / 1_000_000} ms") {}
        if (pw != null) t("Saved {0} records ({1} entries, {2} accounts), protected with your password. Keep the password safe: without it the file cannot be opened.",
            info.total, info.rows["txn"] ?: 0, info.rows["account"] ?: 0)
        else t("Saved {0} records ({1} entries, {2} accounts).", info.total, info.rows["txn"] ?: 0, info.rows["account"] ?: 0)
    }

    private fun <T> open(uri: Uri, password: String?, block: suspend (java.io.InputStream) -> T): suspend () -> T = {
        val raw = app.contentResolver.openInputStream(uri)?.buffered() ?: throw BackupException(t("Could not open the file."))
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
            t("Restored {0} records.", info.total)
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

    KPage(
        title = t("Backup & restore"), onBack = onBack,
        bottomBar = {
            KBottomAction(t("Back up now"), enabled = !ui.busy, onClick = {
                if (protect) askingPassword = true
                else { vm.prepareSave(null); create.launch("khutru-backup-${LocalDate.now()}.json") }
            })
        },
    ) {
        if (ui.busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        val status = ui.message?.takeIf { it.isNotEmpty() } ?: ui.error
        status?.let { m ->
            item(key = "status") {
                KCard {
                    Text(m, color = if (ui.message.isNullOrEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item(key = "save") {
            KCard {
                KCardTitle(t("Back up"))
                KToggleRow(t("Protect with a password"), protect, { protect = it },
                    subtitle = if (protect) t("Unreadable without the password, which cannot be recovered")
                        else t("Plain file: anyone who gets it can read your entries"))
                if (!protect) Text(t("Not protected"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text(t("Not included: receipt photos, app settings and unreviewed bank SMS."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "restore") {
            KCard {
                KNavRow(t("Restore from a file"), t("Replaces everything on this phone")) {
                    if (!ui.busy) open.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }
            }
        }
    }

    if (askingPassword) {
        var pw by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        val ok = pw.length >= 8 && pw == again
        app.khutru.ui.components.KSheet(t("Backup password"), onDismiss = { askingPassword = false },
            primaryLabel = t("Choose where to save"), primaryEnabled = ok,
            onPrimary = { askingPassword = false; vm.prepareSave(pw); createProtected.launch("khutru-backup-${LocalDate.now()}.khutru") }) {
            Text(t("At least 8 characters. Write it down somewhere safe: without it this backup cannot be restored."),
                Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PasswordField(pw, { pw = it }, t("Password"))
            PasswordField(again, { again = it }, t("Repeat password"), isError = again.isNotEmpty() && again != pw)
        }
    }
    ui.needsPassword?.let { uri ->
        var pw by remember { mutableStateOf("") }
        app.khutru.ui.components.KSheet(t("Password for this backup"), onDismiss = vm::cancelRestore,
            primaryLabel = t("Open"), primaryEnabled = pw.isNotEmpty() && !ui.busy, onPrimary = { vm.inspect(uri, pw) }) {
            Text(t("This backup is protected. Enter the password used when it was saved."), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PasswordField(pw, { pw = it }, t("Password"))
            ui.error?.let { Text(it, Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
    ui.pending?.let { (_, info) ->
        val created = Instant.ofEpochMilli(info.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
        app.khutru.ui.components.KConfirmSheet(
            title = t("Replace all data?"), confirmLabel = t("Replace"), onConfirm = vm::confirmRestore, onDismiss = vm::cancelRestore,
            body = t("Backup from {0}: {1} entries, {2} accounts, {3} categories, {4} records in all.",
                d.date(created), info.rows["txn"] ?: 0, info.rows["account"] ?: 0, info.rows["category"] ?: 0, info.total) +
                "\n\n" + t("Everything currently on this phone will be replaced. Save a backup first if you are unsure."),
        )
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, isError: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedTextField(value, onChange, singleLine = true, label = { Text(label) }, isError = isError,
        visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) t("Hide") else t("Show")) } },
        modifier = Modifier.fillMaxWidth())
}
