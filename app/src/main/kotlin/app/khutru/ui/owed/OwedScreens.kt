package app.khutru.ui.owed

import app.khutru.data.everydayAccountId

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.data.OwedParty
import app.khutru.data.OwedRepository
import app.khutru.data.OwedView
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.TxnEntity
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
private fun ccy(code: String) = Currencies.find(code) ?: Currencies.NPR

// ---------------- list ----------------

class OwedViewModel(c: AppContainer) : ViewModel() {
    val views: StateFlow<List<OwedView>?> = c.owed.views.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { OwedViewModel(container()) } } }
}

/** Everyone I paid for: what each still owes me, settled people under them. */
@Composable
fun OwedScreen(onBack: () -> Unit, onOpen: (key: String, currency: String) -> Unit, vm: OwedViewModel = viewModel(factory = OwedViewModel.Factory)) {
    val list by vm.views.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var showSettled by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    KPage(title = t("Owed to me"), onBack = onBack) {
        val all = list ?: return@KPage
        if (all.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Groups, t("Nobody owes you"),
                        t("Paid a bill for friends or family? Add it, tap For others and pick who it was for. Their shares show here until they pay you back."))
                }
            }
            return@KPage
        }
        val owing = all.filter { it.balance > 0 }
        val back = all.filter { it.balance < 0 }
        val settled = all.filter { it.balance == 0L }
        item(key = "total") {
            KCard {
                Text(t("Owed to you"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                owing.groupBy { it.currency }.ifEmpty { mapOf(d.home.code to emptyList()) }.forEach { (code, l) ->
                    Text(d.money(l.sumOf { it.balance }, ccy(code)), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                Text(if (owing.isEmpty()) t("Everyone has paid you back") else app.khutru.ui.i18n.tCount(owing.size, "{0} person", "{0} people"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        fun section(key: String, label: String, rows: List<OwedView>) {
            if (rows.isEmpty()) return
            item(key = "$key-label") { KSectionLabel(label) }
            item(key = "$key-rows") {
                KCard {
                    rows.forEachIndexed { i, v ->
                        if (i > 0) KDivider()
                        KNavRow(v.party.name, t("Last on {0}", d.date(day(v.lastDate))),
                            value = d.money(kotlin.math.abs(v.balance), ccy(v.currency))) { onOpen(v.party.key, v.currency) }
                    }
                }
            }
        }
        section("owing", t("Owe you"), owing)
        section("back", t("You owe them back"), back)
        // Settled people: folded, most recent first, without a Rs 0 next to each.
        if (settled.isNotEmpty()) {
            item(key = "settled-fold") { app.khutru.ui.components.KFoldRow(t("Settled"), settled.size, showSettled) { showSettled = !showSettled } }
            if (showSettled) item(key = "settled-rows") {
                KCard {
                    settled.sortedByDescending { it.lastDate }.forEachIndexed { i, v ->
                        if (i > 0) KDivider()
                        KNavRow(v.party.name, t("Last on {0}", d.date(day(v.lastDate)))) { onOpen(v.party.key, v.currency) }
                    }
                }
            }
        }
    }
}

// ---------------- one person ----------------

class OwedDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val key: String = checkNotNull(handle["key"])
    val currency: String = handle.get<String>("ccy") ?: "NPR"
    private val party0 = OwedParty(key.removePrefix("p:").takeIf { key.startsWith("p:") }, key.removePrefix("y:").takeIf { key.startsWith("y:") }, "")
    val view: StateFlow<OwedView?> = c.owed.views.map { l -> l.firstOrNull { it.party.key == key && it.currency == currency } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val entries: StateFlow<List<TxnEntity>> = c.owed.entries(party0, currency).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Accounts a payback can go into: everyday accounts in the same currency. */
    val accounts: StateFlow<List<AccountEntity>> = c.accounts.accounts.map { l ->
        l.filter { !it.archived && !it.locked && it.kind == AccountKind.NORMAL && it.currency == currency }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val accountNames: StateFlow<Map<String, String>> = c.accounts.accounts.map { l -> l.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun majorText(minor: Long) = minor.toMajorUnits(ccy(currency)).stripTrailingZeros().toPlainString()

    /** Records a payback of [expr] into [accountId]; false when the amount is not valid. */
    fun settle(expr: String, accountId: String?): Boolean {
        val v = view.value ?: return false
        val minor = (AmountExpression.evaluate(expr) as? ExprResult.Success)?.toMinor(ccy(currency))?.takeIf { it > 0 } ?: return false
        val into = accountId ?: return false
        viewModelScope.launch {
            c.owed.settle(v.party, currency, minor, into, System.currentTimeMillis(), t("{0} paid back", v.party.name))
            app.khutru.ui.components.Notices.post(t("Saved"))
        }
        return true
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { OwedDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

/** One person: what they owe, each share and payback, and Settle up. */
@Composable
fun OwedDetailScreen(onBack: () -> Unit, onOpenEntry: (String) -> Unit, vm: OwedDetailViewModel = viewModel(factory = OwedDetailViewModel.Factory)) {
    val v by vm.view.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val names by vm.accountNames.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val money = ccy(vm.currency)
    var settling by remember { mutableStateOf(false) }
    KPage(title = v?.party?.name ?: t("Owed to me"), onBack = onBack) {
        val view = v ?: return@KPage
        item(key = "balance") {
            KCard {
                Text(t(if (view.balance < 0) "You owe them back" else "Owes you"), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(kotlin.math.abs(view.balance), money), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (view.balance > 0) Button(onClick = { settling = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("Settle up")) }
                else Text(t(if (view.balance == 0L) "All settled" else "They paid you more than their shares"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (entries.isNotEmpty()) {
            item(key = "entries-label") { KSectionLabel(t("Entries")) }
            item(key = "entries") {
                KCard {
                    entries.forEachIndexed { i, x ->
                        if (i > 0) KDivider()
                        val share = OwedRepository.isOwed(x.toAccountId)
                        val sub = if (share) t("Paid for them from {0} · {1}", names[x.accountId] ?: "?", d.date(day(x.date)))
                            else t("Paid back into {0} · {1}", names[x.toAccountId] ?: "?", d.date(day(x.date)))
                        KNavRow(x.title.ifBlank { t(if (share) "Their share" else "Paid back") }, sub,
                            value = (if (share) "+" else "−") + d.money(x.amount, money)) { onOpenEntry(x.id) }
                    }
                }
            }
        }
    }
    if (settling) {
        val view = v
        if (view == null) { settling = false; return }
        val start = remember { vm.majorText(view.balance) to accounts.everydayAccountId() }
        var amount by remember { mutableStateOf(start.first) }
        var into by remember { mutableStateOf(start.second) }
        var error by remember { mutableStateOf<String?>(null) }
        KSheet(t("{0} paid you back", view.party.name), onDismiss = { settling = false }, primaryLabel = t("Save"),
            primaryEnabled = amount.isNotBlank() && into != null, unsaved = (amount to into) != start,
            onPrimary = { if (vm.settle(amount, into)) settling = false else error = t("Enter an amount") }) {
            KField(amount, { amount = it; error = null }, t("Amount ({0})", money.code), number = true, error = error,
                hint = t("Owes you {0} in all", d.money(view.balance, money)))
            Text(t("Received into"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KChoiceChips(accounts.map { it.id to it.name }, into, { into = it })
        }
    }
}
