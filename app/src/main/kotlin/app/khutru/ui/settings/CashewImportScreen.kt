package app.khutru.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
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
import app.khutru.data.CashewBackup
import app.khutru.data.CashewResult
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CashewUi(val busy: Boolean = false, val preview: CashewBackup? = null, val result: CashewResult? = null, val error: String? = null)

class CashewImportViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(CashewUi())
    val ui = _ui.asStateFlow()

    fun pick(uri: Uri) = viewModelScope.launch {
        _ui.value = CashewUi(busy = true)
        _ui.value = try { CashewUi(preview = c.cashew.read(uri)) }
        catch (e: BackupException) { CashewUi(error = e.message) }
        catch (e: Exception) { CashewUi(error = "Could not read the backup: ${e.message ?: e.javaClass.simpleName}") }
    }

    fun import() {
        val p = _ui.value.preview ?: return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            _ui.value = try { CashewUi(result = c.cashew.import(p)) }
            catch (e: Exception) { CashewUi(preview = p, error = "Import failed, nothing was changed: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    val undone = MutableStateFlow<String?>(null)
    fun undo() = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        val n = c.cashew.undo()
        _ui.value = CashewUi()
        undone.value = "Removed $n imported entries. Accounts and categories were kept; you can import again."
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { CashewImportViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashewImportScreen(onBack: () -> Unit, vm: CashewImportViewModel = viewModel(factory = CashewImportViewModel.Factory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::pick) }

    val undone by vm.undone.collectAsStateWithLifecycle()
    var confirmUndo by remember { mutableStateOf(false) }
    val chooseFile = { if (!ui.busy) open.launch(arrayOf("*/*")) }
    val preview = ui.preview
    val toImport = preview?.let { it.plan.entries.size - it.alreadyImported } ?: 0

    KPage(
        title = "Import from Cashew", onBack = onBack,
        subtitle = "Bring over accounts, categories and history",
        bottomBar = {
            if (preview != null) KBottomAction("Import $toImport entries", enabled = !ui.busy && toImport > 0, onClick = vm::import,
                secondary = "Other file" to chooseFile)
            else KBottomAction(if (ui.result != null) "Choose another file" else "Choose Cashew backup", enabled = !ui.busy, onClick = chooseFile)
        },
    ) {
        if (ui.busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        ui.error?.let { e -> item(key = "error") { KCard { Text(e, color = MaterialTheme.colorScheme.error) } } }
        undone?.let { m -> item(key = "undone") { KCard { Text(m, color = MaterialTheme.colorScheme.primary) } } }

        if (preview == null && ui.result == null) item(key = "how") {
            KCard {
                KCardTitle("How")
                Text("1. In Cashew, open Settings → Backup → Export data file.\n2. Choose that .sql file here.",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Accounts with the same name and currency are merged. Importing again skips entries already imported.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        preview?.let { p ->
            item(key = "found") {
                KCard {
                    KCardTitle("Found in the file")
                    Text("${p.plan.entries.size} entries (${p.plan.transfers} transfers)" +
                        (if (p.firstDate != null && p.lastDate != null) ", ${d.date(p.firstDate)} – ${d.date(p.lastDate)}" else ""))
                    Text("${p.wallets.size} accounts: " + p.wallets.joinToString { w -> w.name + if (p.existingMatch.containsKey(w.pk)) " (merge)" else " (new)" })
                    Text("${p.categories.count { it.pk != "0" }} categories (matched by name, missing ones are added)")
                    if (p.plan.skipped.isNotEmpty()) {
                        val reasons = p.plan.skipped.groupingBy { it.reason }.eachCount()
                        Text("Not imported: " + reasons.entries.joinToString { "${it.value} ${it.key}" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (p.alreadyImported > 0) Text("${p.alreadyImported} entries were imported before and will be skipped.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Lent/borrowed entries come in as plain money in/out titled \"Lent:\" / \"Borrowed:\". Cashew subscriptions are not " +
                        "turned into bills; add those under Bills & subscriptions.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        ui.result?.let { r ->
            item(key = "result") {
                KCard {
                    KCardTitle("Imported ${r.created} entries", "${r.newAccounts} new accounts, ${r.newCategories} new categories.")
                    Text("Balance check", style = MaterialTheme.typography.labelLarge)
                    r.checks.forEach { ch ->
                        val ccy = d.currency(ch.currency)
                        val ok = ch.cashew == ch.khutru
                        Row(Modifier.fillMaxWidth()) {
                            Text(ch.account, Modifier.weight(1f))
                            Text((if (ok) "✓ " else "≠ ") + d.money(ch.khutru, ccy),
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        if (!ok) Text("Cashew: ${d.money(ch.cashew, ccy)}. The difference is from entries this account already had in Khutru.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r.failed.isNotEmpty()) {
                        Text("${r.failed.size} entries could not be imported:", color = MaterialTheme.colorScheme.error)
                        r.failed.take(20).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }

        item(key = "undo") {
            KCard { KNavRow("Undo a Cashew import", "Removes every entry that came from Cashew") { if (!ui.busy) confirmUndo = true } }
        }
    }
    if (confirmUndo) AlertDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text("Remove imported entries?") },
        text = { Text("Every entry that came from Cashew is deleted. Entries you added in Khutru stay.") },
        confirmButton = { TextButton(onClick = { confirmUndo = false; vm.undo() }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Cancel") } },
    )
}
