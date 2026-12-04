package app.khutru.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.SmsBalanceCheck
import app.khutru.data.ReconcileRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.TxnEntity
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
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

    var allChecks by remember { mutableStateOf(false) }
    var allEntries by remember { mutableStateOf(false) }

    KPage(
        title = "Check against bank",
        subtitle = a.name + (a.reconciledAt?.let { " · last checked " + d.date(it) + " at " + d.money(a.reconciledBalance ?: 0, ccy) } ?: " · never checked"),
        onBack = onBack,
        bottomBar = {
            when {
                diff == null -> KBottomAction("Mark reconciled", {}, enabled = false)
                diff == 0L -> KBottomAction("Mark reconciled", { vm.finish(adjust = false) })
                else -> KBottomAction("Add ${d.money(-diff, ccy)} adjustment", { vm.finish(adjust = true) })
            }
        },
    ) {
        item(key = "compare") {
            KCard {
                KCardTitle("Balance on " + d.date(s.asOf), action = { TextButton(onClick = { pickDate = true }) { Text("Change day") } })
                KField(text, { vm.bankText.value = it }, "What the bank shows", number = true,
                    hint = "From your bank app, a statement or the latest SMS")
                Row { Text("Khutru shows", Modifier.weight(1f)); Text(d.money(s.appBalance, ccy), fontWeight = FontWeight.SemiBold) }
                if (diff != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (diff == 0L) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                        tint = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                    Text(when {
                        diff == 0L -> "Matches the bank"
                        diff > 0 -> "Khutru shows ${d.money(diff, ccy)} more: an expense missing, or income added twice?"
                        else -> "Khutru shows ${d.money(-diff, ccy)} less: income missing, or an expense added twice?"
                    }, fontWeight = FontWeight.SemiBold, color = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                }
                s.done?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (s.waitingSms > 0) item(key = "sms-waiting") {
            KCard {
                KNavRow("${s.waitingSms} SMS not added yet", subtitle = "For this account. Add them first, then check again.", onClick = onOpenInbox)
            }
        }
        item(key = "sms") {
            KCard {
                if (s.checks.isEmpty()) {
                    KCardTitle("Bank SMS", "No bank SMS with a balance for this account yet. Messages like \"…Avl Bal NPR 12,345…\" let Khutru check day by day.")
                    return@KCard
                }
                val oldest = s.checks.last()
                KCardTitle("Bank SMS vs Khutru")
                drift?.let { dr ->
                    Text(dr.lastMatch?.let { "Matched on ${d.date(it)}, then stopped matching." } ?: "Doesn't match since the first SMS.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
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
                } ?: Text("Latest SMS balance matches.", style = MaterialTheme.typography.bodyMedium, color = MoneyColors.income())
                val checks = s.checks.take(30)
                checks.take(if (allChecks) checks.size else 6).forEach { ch ->
                    KDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.date(ch.day), style = MaterialTheme.typography.bodyLarge)
                            Text("Bank ${d.money(ch.bank, ccy)} · Khutru ${d.money(ch.app, ccy)}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ch.ok) Icon(Icons.Filled.CheckCircle, "Matches", tint = MoneyColors.income())
                        else Text((if (ch.diff > 0) "+" else "−") + d.money(kotlin.math.abs(ch.diff), ccy, compact = true), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (checks.size > 6) TextButton(onClick = { allChecks = !allChecks }) { Text(if (allChecks) "Show fewer" else "Show all ${checks.size} days") }
            }
        }
        if (s.toReview.isNotEmpty()) item(key = "review") {
            KCard {
                KCardTitle("Entries since the last check", "${s.toReview.size} entries · tap one to open it")
                s.toReview.take(if (allEntries) s.toReview.size else 6).forEach { t ->
                    val out = t.accountId == a.id && t.type != app.khutru.data.db.TxnType.INCOME && !(t.type == app.khutru.data.db.TxnType.ADJUSTMENT && t.amount > 0)
                    val amt = if (t.toAccountId == a.id) (t.toAmount ?: t.amount) else kotlin.math.abs(t.amount)
                    KDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onOpenTxn(t.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title.ifBlank { t.type.name.lowercase().replaceFirstChar { it.uppercase() } }, style = MaterialTheme.typography.bodyLarge)
                            Text(d.shortDate(Instant.ofEpochMilli(t.date).atZone(ZoneId.systemDefault()).toLocalDate()) + if (t.cleared) " · cleared" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text((if (out) "−" else "+") + d.money(amt, ccy), color = if (out) MoneyColors.expense() else MoneyColors.income(),
                            fontWeight = FontWeight.Medium)
                    }
                }
                if (s.toReview.size > 6) TextButton(onClick = { allEntries = !allEntries }) {
                    Text(if (allEntries) "Show fewer" else "Show all ${s.toReview.size}")
                }
            }
        }
    }
    if (pickDate) KDatePickerDialog(s.asOf, onDismiss = { pickDate = false }) { day -> pickDate = false; vm.bankText.value = ""; vm.refresh(day) }
}
