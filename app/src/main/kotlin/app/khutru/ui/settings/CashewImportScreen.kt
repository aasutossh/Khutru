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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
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
        catch (e: Exception) { CashewUi(error = t("Could not read the backup: {0}", e.message ?: e.javaClass.simpleName)) }
    }

    fun import() {
        val p = _ui.value.preview ?: return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            _ui.value = try { CashewUi(result = c.cashew.import(p)) }
            catch (e: Exception) { CashewUi(preview = p, error = t("Import failed, nothing was changed: {0}", e.message ?: e.javaClass.simpleName)) }
        }
    }

    val undone = MutableStateFlow<String?>(null)
    fun undo() = viewModelScope.launch {
        _ui.update { it.copy(busy = true) }
        val n = c.cashew.undo()
        _ui.value = CashewUi()
        undone.value = tCount(n, "Removed {0} imported entry. Accounts and categories were kept; you can import again.",
            "Removed {0} imported entries. Accounts and categories were kept; you can import again.")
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
        title = t("Import from Cashew"), onBack = onBack,
        bottomBar = {
            // Imported before: the same file can still add what earlier versions left out (recurring payments, both-ways categories).
            if (preview != null) KBottomAction(
                if (toImport == 0 && preview.hasWork) t("Bring changes across")
                else tCount(toImport, "Import {0} entry", "Import {0} entries"),
                enabled = !ui.busy && preview.hasWork, onClick = vm::import,
                secondary = t("Other file") to chooseFile)
            // Once imported, the way on is out (to Home when it came from setup); another file is the side option.
            else if (ui.result != null) KBottomAction(t("Done"), enabled = !ui.busy, onClick = onBack, secondary = t("Choose another file") to chooseFile)
            else KBottomAction(t("Choose Cashew backup"), enabled = !ui.busy, onClick = chooseFile)
        },
    ) {
        if (ui.busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        ui.error?.let { e -> item(key = "error") { KCard { Text(e, color = MaterialTheme.colorScheme.error) } } }
        undone?.let { m -> item(key = "undone") { KCard { Text(m, color = MaterialTheme.colorScheme.primary) } } }

        if (preview == null && ui.result == null) item(key = "how") {
            KCard {
                KCardTitle(t("How"))
                Text(t("1. In Cashew, open Settings → Backup → Export data file.\n2. Choose that .sql file here."),
                    style = MaterialTheme.typography.bodyMedium)
                Text(t("Accounts with the same name and currency are merged. Importing again adds new entries and brings across entries you changed in Cashew; what you changed or deleted in Khutru since stays as it is."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        preview?.let { p ->
            item(key = "found") {
                KCard {
                    KCardTitle(t("Found in the file"))
                    Text(t("{0} entries ({1} transfers)", p.plan.entries.size, p.plan.transfers) +
                        (if (p.firstDate != null && p.lastDate != null) ", ${d.date(p.firstDate)} – ${d.date(p.lastDate)}" else ""))
                    Text(t("{0} accounts: {1}", p.wallets.size, p.wallets.joinToString { w -> w.name + if (p.existingMatch.containsKey(w.pk)) " " + t("(merge)") else " " + t("(new)") }))
                    Text(t("{0} categories (matched by name, missing ones are added)", p.categories.count { it.pk != "0" }))
                    if (p.plan.skipped.isNotEmpty()) {
                        val reasons = p.plan.skipped.groupingBy { it.reason }.eachCount()
                        Text(t("Not imported: {0}", reasons.entries.joinToString { "${it.value} ${t(it.key)}" }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (p.alreadyImported > 0) Text(t("{0} entries were imported before.", p.alreadyImported), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (p.toUpdate > 0) Text(tCount(p.toUpdate, "{0} entry was changed in Cashew since and will be updated.", "{0} entries were changed in Cashew since and will be updated."))
                    if (p.keptHere > 0) Text(tCount(p.keptHere, "{0} entry was changed in Khutru later; Khutru's version is kept.", "{0} entries were changed in Khutru later; Khutru's version is kept."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (p.plan.rules.isNotEmpty()) Text(t("{0} repeating payments become recurring payments: {1}", p.plan.rules.size,
                        p.plan.rules.joinToString { it.name }))
                    if (p.bothWays.isNotEmpty()) Text(t("{0} categories hold income and spending; they are kept for both.", p.bothWays.size))
                    Text(t("Lent/borrowed entries come in as plain money in/out titled \"Lent:\" / \"Borrowed:\". Running subscriptions and " +
                        "repeating payments come in under Bills & subscriptions, with their past payments marked paid."), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        ui.result?.let { r ->
            item(key = "result") {
                KCard {
                    KCardTitle(t("Imported {0} entries", r.created), t("{0} new accounts, {1} new categories.", r.newAccounts, r.newCategories) +
                        (if (r.rules > 0) " " + t("{0} recurring payments added.", r.rules) else "") +
                        (if (r.updated > 0) " " + tCount(r.updated, "{0} entry updated.", "{0} entries updated.") else ""))
                    Text(t("Balance check"), style = MaterialTheme.typography.labelLarge)
                    r.checks.forEach { ch ->
                        val ccy = d.currency(ch.currency)
                        val ok = ch.cashew == ch.khutru
                        Row(Modifier.fillMaxWidth()) {
                            Text(ch.account, Modifier.weight(1f))
                            Text((if (ok) "✓ " else "≠ ") + d.money(ch.khutru, ccy),
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        if (!ok) Text(t("Cashew: {0}. The difference is from entries this account already had in Khutru.", d.money(ch.cashew, ccy)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r.failed.isNotEmpty()) {
                        Text(t("{0} entries could not be imported:", r.failed.size), color = MaterialTheme.colorScheme.error)
                        r.failed.take(20).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }

        item(key = "undo") {
            KCard { KNavRow(t("Undo a Cashew import"), t("Removes every entry that came from Cashew")) { if (!ui.busy) confirmUndo = true } }
        }
    }
    if (confirmUndo) app.khutru.ui.components.KConfirmSheet(t("Remove imported entries?"), t("Remove"),
        onConfirm = { confirmUndo = false; vm.undo() }, onDismiss = { confirmUndo = false },
        body = t("Every entry that came from Cashew is deleted. Entries you added in Khutru stay."))
}
