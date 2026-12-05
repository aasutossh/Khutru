package app.khutru.ui.accounts

import app.khutru.ui.components.cardRow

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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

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
        title = t("Check against bank"),
        subtitle = a.name + " · " + (a.reconciledAt?.let { t("last checked {0} at {1}", d.date(it), d.money(a.reconciledBalance ?: 0, ccy)) } ?: t("never checked")),
        onBack = onBack,
        bottomBar = {
            when {
                diff == null -> KBottomAction(t("Mark reconciled"), {}, enabled = false)
                diff == 0L -> KBottomAction(t("Mark reconciled"), { vm.finish(adjust = false) })
                else -> KBottomAction(t("Add {0} adjustment", d.money(-diff, ccy)), { vm.finish(adjust = true) })
            }
        },
    ) {
        item(key = "compare") {
            KCard {
                KCardTitle(t("Balance on {0}", d.date(s.asOf)), action = { TextButton(onClick = { pickDate = true }) { Text(t("Change day")) } })
                KField(text, { vm.bankText.value = it }, t("What the bank shows"), number = true)
                Row { Text(t("Khutru shows"), Modifier.weight(1f)); Text(d.money(s.appBalance, ccy), fontWeight = FontWeight.SemiBold) }
                if (diff != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (diff == 0L) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                        tint = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                    Text(when {
                        diff == 0L -> t("Matches the bank")
                        diff > 0 -> t("Khutru shows {0} more: an expense missing, or income added twice?", d.money(diff, ccy))
                        else -> t("Khutru shows {0} less: income missing, or an expense added twice?", d.money(-diff, ccy))
                    }, fontWeight = FontWeight.SemiBold, color = if (diff == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error)
                }
                s.done?.let { Text(t(it), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (s.waitingSms > 0) item(key = "sms-waiting") {
            KCard {
                KNavRow(t("{0} SMS not added yet", s.waitingSms), subtitle = t("Add them before checking"), onClick = onOpenInbox)
            }
        }
        item(key = "sms") {
            KCard {
                if (s.checks.isEmpty()) {
                    KCardTitle(t("Bank SMS"), t("No bank SMS with a balance for this account yet."))
                    return@KCard
                }
                val oldest = s.checks.last()
                KCardTitle(t("Bank SMS vs Khutru"))
                drift?.let { dr ->
                    Text(dr.lastMatch?.let { t("Matched on {0}, then stopped matching.", d.date(it)) } ?: t("Doesn't match since the first SMS."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    // A gap that is already there at the first SMS is the opening balance, not a missing entry.
                    if (!oldest.ok) {
                        val gap = d.money(kotlin.math.abs(oldest.diff), ccy)
                        Text(if (oldest.diff < 0) t("On {0} (the first SMS) Khutru is already {1} lower: usually the opening balance.", d.date(oldest.day), gap)
                            else t("On {0} (the first SMS) Khutru is already {1} higher: usually the opening balance.", d.date(oldest.day), gap),
                            style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = { vm.fixOpening(-oldest.diff) }) {
                            Text(t("Set opening balance {0}", (if (-oldest.diff > 0) "+" else "−") + gap))
                        }
                    }
                    ReconcileRepository.jumps(s.checks).takeLast(5).forEach { j ->
                        val from = d.shortDate(j.from); val to = d.shortDate(j.to); val amt = d.money(kotlin.math.abs(j.change), ccy)
                        Text("• " + (if (j.change < 0) t("Between {0} and {1} Khutru went {2} lower than the bank: an income/credit of that size missing, or an expense added twice.", from, to, amt)
                            else t("Between {0} and {1} Khutru went {2} higher than the bank: an expense/debit of that size missing, or an income added twice.", from, to, amt)),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                } ?: Text(t("Latest SMS balance matches."), style = MaterialTheme.typography.bodyMedium, color = MoneyColors.income())
                val checks = s.checks.take(30)
                checks.take(if (allChecks) checks.size else 6).forEach { ch ->
                    KDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.date(ch.day), style = MaterialTheme.typography.bodyLarge)
                            Text(t("Bank {0} · Khutru {1}", d.money(ch.bank, ccy), d.money(ch.app, ccy)), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ch.ok) Icon(Icons.Filled.CheckCircle, t("Matches"), tint = MoneyColors.income())
                        else Text((if (ch.diff > 0) "+" else "−") + d.money(kotlin.math.abs(ch.diff), ccy, compact = true), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (checks.size > 6) TextButton(onClick = { allChecks = !allChecks }) { Text(if (allChecks) t("Show fewer") else t("Show all {0} days", checks.size)) }
            }
        }
        if (s.toReview.isNotEmpty()) item(key = "review") {
            KCard {
                KCardTitle(t("Entries since the last check"), tCount(s.toReview.size, "{0} entry", "{0} entries"))
                s.toReview.take(if (allEntries) s.toReview.size else 6).forEach { t ->
                    val out = t.accountId == a.id && t.type != app.khutru.data.db.TxnType.INCOME && !(t.type == app.khutru.data.db.TxnType.ADJUSTMENT && t.amount > 0)
                    val amt = if (t.toAccountId == a.id) (t.toAmount ?: t.amount) else kotlin.math.abs(t.amount)
                    KDivider()
                    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 52.dp).clickable { onOpenTxn(t.id) }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title.ifBlank { typeLabel(t.type) }, style = MaterialTheme.typography.bodyLarge)
                            Text(d.shortDate(Instant.ofEpochMilli(t.date).atZone(ZoneId.systemDefault()).toLocalDate()) + if (t.cleared) clearedSuffix() else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text((if (out) "−" else "+") + d.money(amt, ccy), color = if (out) MoneyColors.expense() else MoneyColors.income(),
                            fontWeight = FontWeight.Medium)
                    }
                }
                if (s.toReview.size > 6) TextButton(onClick = { allEntries = !allEntries }) {
                    Text(if (allEntries) t("Show fewer") else t("Show all {0}", s.toReview.size))
                }
            }
        }
    }
    if (pickDate) KDatePickerDialog(s.asOf, onDismiss = { pickDate = false }) { day -> pickDate = false; vm.bankText.value = ""; vm.refresh(day) }
}

private fun typeLabel(type: app.khutru.data.db.TxnType): String = when (type) {
    app.khutru.data.db.TxnType.INCOME -> t("Income")
    app.khutru.data.db.TxnType.EXPENSE -> t("Expense")
    app.khutru.data.db.TxnType.TRANSFER -> t("Transfer")
    app.khutru.data.db.TxnType.ADJUSTMENT -> t("Adjustment")
}

private fun clearedSuffix(): String = " · " + t("cleared")
