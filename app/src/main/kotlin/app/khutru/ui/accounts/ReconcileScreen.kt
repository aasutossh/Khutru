package app.khutru.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.SmsBalanceCheck
import app.khutru.data.ReconcileRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.TxnEntity
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ReconcileState(
    val account: AccountEntity? = null,
    val asOf: LocalDate = LocalDate.now(),
    val appBalance: Long = 0,
    val checks: List<SmsBalanceCheck> = emptyList(),
    val toReview: List<TxnEntity> = emptyList(),
    val waitingSms: Int = 0,
    val done: String? = null,
)

class ReconcileViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val accountId: String = checkNotNull(handle["id"])
    val state = MutableStateFlow(ReconcileState())
    /** The bank's balance as typed (or taken from the latest SMS). */
    val bankText = MutableStateFlow("")

    init { refresh(LocalDate.now()) }

    fun refresh(asOf: LocalDate = state.value.asOf) = viewModelScope.launch {
        val accs = c.accounts.accounts.first()
        val a = accs.firstOrNull { it.id == accountId } ?: return@launch
        val checks = c.reconcile.balanceChecks(a, accs)
        val waiting = c.db.inbox().observeNew().first().count { i ->
            c.capture.decode(i)?.let { app.khutru.capture.CaptureRepository.matchAccount(it, accs)?.id == a.id } == true
        }
        // Start from the latest SMS balance if it is from the chosen day.
        if (bankText.value.isBlank()) checks.firstOrNull { it.day == asOf }?.let {
            bankText.value = it.bank.toMajorUnits(currency(a)).stripTrailingZeros().toPlainString()
        }
        state.value = state.value.copy(
            account = a, asOf = asOf, appBalance = c.reconcile.appBalanceAt(a.id, asOf), checks = checks,
            toReview = c.reconcile.sinceLast(a, asOf).takeLast(100).reversed(), waitingSms = waiting,
        )
    }

    fun currency(a: AccountEntity) = app.khutru.core.money.Currencies.find(a.currency) ?: app.khutru.core.money.Currencies.NPR
    fun bank(): Long? = state.value.account?.let { a -> bankText.value.takeIf { it.isNotBlank() }?.let { MoneyParser.parse(it, currency(a)) } }

    fun finish(adjust: Boolean) = viewModelScope.launch {
        val b = bank() ?: return@launch
        val diff = c.reconcile.finish(accountId, state.value.asOf, b, adjust)
        refresh()
        state.value = state.value.copy(done = if (diff == 0L || !adjust) "Reconciled. Entries up to this day are marked cleared." else "Reconciled with an adjustment.")
    }

    fun fixOpening(delta: Long) = viewModelScope.launch {
        c.reconcile.shiftOpening(accountId, delta); refresh()
        state.value = state.value.copy(done = "Opening balance corrected.")
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ReconcileViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconcileScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, onOpenInbox: () -> Unit, vm: ReconcileViewModel = viewModel(factory = ReconcileViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val text by vm.bankText.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val a = s.account ?: return
    val ccy = d.currency(a.currency)
    var pickDate by remember { mutableStateOf(false) }
    val bank = vm.bank()
    val diff = bank?.let { s.appBalance - it }
    val drift = remember(s.checks) { ReconcileRepository.drift(s.checks) }
    LaunchedEffect(s.done) { if (s.done != null) { kotlinx.coroutines.delay(4000); vm.state.value = vm.state.value.copy(done = null) } }

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Check against bank") })
    }) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner).imePadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(a.name + (a.reconciledAt?.let { " · last checked " + d.date(it) + " at " + d.money(a.reconciledBalance ?: 0, ccy) } ?: " · never checked"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Balance on " + d.date(s.asOf), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { pickDate = true }) { Text("Change day") }
                        }
                        OutlinedTextField(text, { vm.bankText.value = it }, label = { Text("Bank / statement / app balance") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            supportingText = { Text("From your bank app, statement, or the latest SMS (filled in when it is from this day).") })
                        Row { Text("Khutru", Modifier.weight(1f)); Text(d.money(s.appBalance, ccy), fontWeight = FontWeight.SemiBold) }
                        if (diff != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (diff == 0L) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                                    tint = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                                Text(when {
                                    diff == 0L -> "  Matches the bank"
                                    diff > 0 -> "  Khutru shows ${d.money(diff, ccy)} more: an expense missing, or income added twice?"
                                    else -> "  Khutru shows ${d.money(-diff, ccy)} less: income missing, or an expense added twice?"
                                }, fontWeight = FontWeight.SemiBold, color = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                            }
                            if (diff == 0L) Button(onClick = { vm.finish(adjust = false) }, modifier = Modifier.fillMaxWidth()) { Text("Mark reconciled") }
                            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.finish(adjust = true) }) { Text("Add ${d.money(-diff, ccy)} adjustment") }
                            }
                        }
                        s.done?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            if (s.waitingSms > 0) item {
                Card(onClick = onOpenInbox, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Text("${s.waitingSms} SMS for this account not added yet: check them first.", Modifier.padding(16.dp))
                }
            }
            if (s.checks.isNotEmpty()) {
                item {
                    Text("Balance in bank SMS vs Khutru", style = MaterialTheme.typography.titleMedium)
                    val oldest = s.checks.last()
                    drift?.let { dr ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                dr.lastMatch?.let { "Matched on ${d.date(it)}, then stopped matching." } ?: "Doesn't match since the first SMS.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                            )
                            // A gap that is already there at the first SMS is the opening balance, not a missing entry.
                            if (!oldest.ok) {
                                Text("On ${d.date(oldest.day)} (the first SMS) Khutru is already ${d.money(kotlin.math.abs(oldest.diff), ccy)} " +
                                    (if (oldest.diff < 0) "lower" else "higher") + ": usually the opening balance.", style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(onClick = { vm.fixOpening(-oldest.diff) }) {
                                    Text("Set opening balance " + (if (-oldest.diff > 0) "+" else "−") + d.money(kotlin.math.abs(oldest.diff), ccy))
                                }
                            }
                            ReconcileRepository.jumps(s.checks).takeLast(5).forEach { j ->
                                Text("• Between ${d.shortDate(j.from)} and ${d.shortDate(j.to)} Khutru went ${d.money(kotlin.math.abs(j.change), ccy)} " +
                                    (if (j.change < 0) "lower than the bank: an income/credit of that size missing, or an expense added twice."
                                    else "higher than the bank: an expense/debit of that size missing, or an income added twice."),
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } ?: Text("Latest SMS balance matches.", style = MaterialTheme.typography.bodyMedium, color = MoneyColors.income())
                }
                items(s.checks.take(30), key = { "c" + it.day }) { ch ->
                    ListItem(
                        headlineContent = { Text(d.date(ch.day)) },
                        supportingContent = { Text("Bank ${d.money(ch.bank, ccy)} · Khutru ${d.money(ch.app, ccy)}") },
                        trailingContent = {
                            if (ch.ok) Icon(Icons.Filled.CheckCircle, "Matches", tint = MoneyColors.income())
                            else Text((if (ch.diff > 0) "+" else "−") + d.money(kotlin.math.abs(ch.diff), ccy, compact = true), color = MaterialTheme.colorScheme.error)
                        },
                        modifier = Modifier.then(if (!ch.ok) Modifier else Modifier),
                    )
                }
            } else item {
                Text("No bank SMS with a balance for this account yet. Messages like \"…Avl Bal NPR 12,345…\" let Khutru check day by day.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (s.toReview.isNotEmpty()) {
                item { Text("Entries since the last check (${s.toReview.size})", style = MaterialTheme.typography.titleMedium) }
                items(s.toReview, key = { "t" + it.id }) { t ->
                    val out = t.accountId == a.id && t.type != app.khutru.data.db.TxnType.INCOME && !(t.type == app.khutru.data.db.TxnType.ADJUSTMENT && t.amount > 0)
                    val amt = if (t.toAccountId == a.id) (t.toAmount ?: t.amount) else kotlin.math.abs(t.amount)
                    ListItem(
                        modifier = Modifier.fillMaxWidth().then(Modifier),
                        headlineContent = { Text(t.title.ifBlank { t.type.name.lowercase().replaceFirstChar { it.uppercase() } }) },
                        supportingContent = { Text(d.shortDate(Instant.ofEpochMilli(t.date).atZone(ZoneId.systemDefault()).toLocalDate()) + if (t.cleared) " · cleared" else "") },
                        trailingContent = {
                            TextButton(onClick = { onOpenTxn(t.id) }) {
                                Text((if (out) "−" else "+") + d.money(amt, ccy), color = if (out) MoneyColors.expense() else MoneyColors.income())
                            }
                        },
                    )
                }
            }
        }
    }
    if (pickDate) KDatePickerDialog(s.asOf, onDismiss = { pickDate = false }) { day -> pickDate = false; vm.bankText.value = ""; vm.refresh(day) }
}
