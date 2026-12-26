package app.khutru.ui.txn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.khutru.AppContainer
import app.khutru.data.db.AccountKind
import app.khutru.ui.components.KConfirmSheet
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KField
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.KSheetOption
import app.khutru.ui.components.KSheetOptions
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.Notices
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Changes every entry picked with a long press at once; each change says how many it touched and how many it could not. */
class BulkActions(private val c: AppContainer, private val scope: CoroutineScope, private val selected: MutableStateFlow<Set<String>>) {
    private fun run(block: suspend (Set<String>) -> Int) = scope.launch {
        val ids = selected.value
        if (ids.isEmpty()) return@launch
        val n = block(ids)
        val skipped = ids.size - n
        Notices.post(tCount(n, "Updated {0} entry", "Updated {0} entries") +
            if (skipped > 0) " · " + tCount(skipped, "{0} left as it was", "{0} left as they were") else "")
        selected.value = emptySet()
    }

    fun category(id: String) = run { ids -> c.db.categories().all().firstOrNull { it.id == id }?.let { c.txns.setCategory(ids, it) } ?: 0 }
    fun account(id: String) = run { ids -> c.db.accounts().get(id)?.let { c.txns.setAccount(ids, it) } ?: 0 }
    fun day(d: LocalDate) = run { c.txns.setDay(it, d) }
    fun title(s: String) = run { c.txns.setTitle(it, s) }
    fun note(s: String) = run { c.txns.setNote(it, s) }
    fun amount(paisa: Long) = run { c.txns.setAmount(it, paisa) }
    fun spentBy(personId: String?) = run { c.txns.setSpentBy(it, personId) }
    fun tag(id: String) = run { c.txns.addTag(it, id) }

    /** Deletes them as the editor does (with their bank charges and shares), with one Undo for all. */
    fun delete() = scope.launch {
        val ids = selected.value
        if (ids.isEmpty()) return@launch
        val back = ArrayList<String>()
        for (id in ids) {
            c.txns.chargeFor(id)?.txn?.id?.let { back += it }
            c.txns.delete(id); c.txns.saveCharge(id, null, "")
            back += id; back += c.owed.deleteShares(id)
        }
        selected.value = emptySet()
        Notices.undoable(tCount(ids.size, "Deleted {0} entry", "Deleted {0} entries")) { back.forEach { c.txns.restore(it) } }
    }
}

private enum class BulkField { CATEGORY, ACCOUNT, DATE, TITLE, NOTE, AMOUNT, SPENT_BY, TAG, DELETE }

/** "Edit N entries": a grid of what can change, each opening its own small picker. */
@Composable
fun BulkEditSheet(count: Int, choices: FilterChoices, actions: BulkActions, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    val features = app.khutru.settings.LocalFeatures.current
    var field by remember { mutableStateOf<BulkField?>(null) }
    val tiles = buildList {
        add(Triple(BulkField.CATEGORY, t("Category"), Icons.Filled.Category))
        add(Triple(BulkField.ACCOUNT, t("Account"), Icons.Filled.AccountBalanceWallet))
        add(Triple(BulkField.DATE, t("Date"), Icons.Filled.CalendarMonth))
        add(Triple(BulkField.TITLE, t("Title"), Icons.Filled.Title))
        add(Triple(BulkField.NOTE, t("Note"), Icons.AutoMirrored.Filled.Notes))
        add(Triple(BulkField.AMOUNT, t("Amount"), Icons.Filled.Calculate))
        if (choices.people.isNotEmpty() && features[app.khutru.settings.Feature.SPENT_BY]) add(Triple(BulkField.SPENT_BY, t("Spent by"), Icons.Filled.Person))
        if (choices.tags.isNotEmpty() && features[app.khutru.settings.Feature.TAGS]) add(Triple(BulkField.TAG, t("Add tag"), Icons.Filled.Sell))
        add(Triple(BulkField.DELETE, t("Delete"), Icons.Filled.Delete))
    }
    fun done() { field = null; onDismiss() }

    if (field == null) KSheet(tCount(count, "Edit {0} entry", "Edit {0} entries"), onDismiss = onDismiss) {
        Text(t("Entries a change does not fit (a split, a transfer, a loan payment) are left as they were."), Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (f, label, icon) -> BulkTile(label, icon, Modifier.weight(1f), danger = f == BulkField.DELETE) { field = f } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    when (field) {
        BulkField.CATEGORY -> CategoryPickerSheet(choices.categories.values.filter { !it.archived }, onDismiss = { field = null }) { id ->
            if (id != null) actions.category(id); done()
        }
        BulkField.ACCOUNT -> KSheet(t("Move to account"), onDismiss = { field = null }) {
            Text(t("Only entries in the same currency move."), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            KSheetOptions {
                choices.accounts.filter { !it.archived && it.kind != AccountKind.LOAN }.forEach { a ->
                    KSheetOption(a.name, false, onClick = { actions.account(a.id); done() }, icon = Icons.Filled.AccountBalanceWallet, detail = a.currency)
                }
            }
        }
        BulkField.DATE -> KDatePickerDialog(LocalDate.now(), onDismiss = { field = null }) { actions.day(it); done() }
        BulkField.TITLE -> TextSheet(t("Title"), t("Rename all"), allowEmpty = false, onDismiss = { field = null }) { actions.title(it); done() }
        BulkField.NOTE -> TextSheet(t("Note"), t("Set note"), allowEmpty = true, onDismiss = { field = null }) { actions.note(it); done() }
        BulkField.AMOUNT -> {
            var text by remember { mutableStateOf("") }
            val paisa = app.khutru.core.money.MoneyParser.parse(text, d.currency(null))
            KSheet(t("Amount"), onDismiss = { field = null }, primaryLabel = t("Set amount"), primaryEnabled = (paisa ?: 0) > 0,
                unsaved = text.isNotBlank(), onPrimary = { paisa?.let { actions.amount(it) }; done() }) {
                Text(t("Every picked entry gets this amount. Splits and bills shared with others are left as they were."), Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KField(text, { text = it }, t("Amount"), number = true)
            }
        }
        BulkField.SPENT_BY -> KSheet(t("Spent by"), onDismiss = { field = null }, secondaryLabel = t("Nobody (clear)"),
            onSecondary = { actions.spentBy(null); done() }) {
            Text(t("Only expenses have a person."), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            KSheetOptions {
                choices.people.forEach { p -> KSheetOption(p.name, false, onClick = { actions.spentBy(p.id); done() }, icon = Icons.Filled.Person) }
            }
        }
        BulkField.TAG -> KSheet(t("Add tag"), onDismiss = { field = null }) {
            KSheetOptions {
                choices.tags.forEach { g -> KSheetOption(g.name, false, onClick = { actions.tag(g.id); done() }, icon = Icons.Filled.Sell) }
            }
        }
        BulkField.DELETE -> KConfirmSheet(tCount(count, "Delete {0} entry?", "Delete {0} entries?"), t("Delete"),
            onConfirm = { actions.delete(); done() }, onDismiss = { field = null }, body = t("You can undo this right after."))
        null -> {}
    }
}

@Composable
private fun TextSheet(label: String, action: String, allowEmpty: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    KSheet(label, onDismiss = onDismiss, primaryLabel = action, primaryEnabled = allowEmpty || text.isNotBlank(), unsaved = text.isNotBlank(),
        onPrimary = { onSave(text.trim()) }) {
        KField(text, { text = it }, label, singleLine = false)
    }
}

@Composable
private fun BulkTile(label: String, icon: ImageVector, modifier: Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(modifier.heightIn(min = 88.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(28.dp), tint = tint)
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
}
