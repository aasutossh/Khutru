package app.khutru.ui.accounts

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.material3.Button
import java.time.ZoneId
import java.time.LocalDate
import java.time.Instant
import app.khutru.core.loan.CreditCardCycle

/** A transaction with the account's balance right after it (cashbook / daybook view). */
data class LedgerRow(val txn: TxnWithLines, val balanceAfter: Long)

data class AccountDetailState(
    val account: AccountEntity? = null,
    val balance: Long = 0,
    val rows: List<LedgerRow> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val card: CardCycleInfo? = null,
    val trend: List<app.khutru.core.report.FlowBucket> = emptyList(),
    /** True when older entries exist before the months shown. */
    val hasOlder: Boolean = false,
)

/** Credit card bill status from the statement/due days. Amounts are positive minor units owed. */
data class CardCycleInfo(
    val periodStart: LocalDate, val periodEnd: LocalDate, val spentThisPeriod: Long,
    val lastStatement: LocalDate, val statementOwed: Long, val paidSince: Long, val dueDate: LocalDate,
) {
    val leftToPay: Long get() = (statementOwed - paidSince).coerceAtLeast(0)
}

class AccountDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val accountId: String = checkNotNull(handle["id"])

    /** Months of entries listed; older history enters as the balance before them. "Show older" adds 12. */
    private val months = MutableStateFlow(12L)
    fun showOlder() = months.update { it + 12 }

    private val zone = ZoneId.systemDefault()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val window = months.flatMapLatest { m ->
        val from = LocalDate.now(zone).withDayOfMonth(1).minusMonths(m - 1).atStartOfDay(zone).toInstant().toEpochMilli()
        combine(c.txns.observeRange(accountId, from, Long.MAX_VALUE), c.db.accounts().observeBalancesBefore(from),
            c.db.txns().countBefore(accountId, from)) { t, b, older -> Triple(t, b.firstOrNull { it.accountId == accountId }?.balance, older > 0) }
    }

    val state: StateFlow<AccountDetailState> = combine(
        c.accounts.accounts, window, c.categories.categories, c.settings.display,
    ) { accs, (txns, before, hasOlder), cats, disp -> app.khutru.perf("account ${txns.size} entries") {
        val acc = accs.firstOrNull { it.id == accountId }
        // Running balance: walk oldest → newest from the balance before the window, then show newest first.
        var running = before ?: acc?.openingBalance ?: 0
        val start = running
        val asc = txns.sortedWith(compareBy({ it.txn.date }, { it.txn.createdAt }))
        val rows = asc.map { t ->
            running += signedFor(t, accountId)
            LedgerRow(t, running)
        }.asReversed()
        AccountDetailState(acc, running, rows, cats.associateBy { it.id }, accs.associate { it.id to it.name },
            accs.associate { it.id to it.currency }, null,
            app.khutru.data.CashFlowTrend.monthly(asc.map { it.txn }, setOf(accountId), app.khutru.core.calendar.PeriodCalculator(disp.calendar), LocalDate.now(zone), zone),
            hasOlder = hasOlder).let { st -> st.copy(card = acc?.let { cardInfo(it, asc, LocalDate.now(zone), start) }) }
    } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountDetailState())

    fun correctBalance(target: Long, note: String?) = viewModelScope.launch {
        c.accounts.correctBalance(accountId, target, note, c.txns)
    }

    private fun cardInfo(a: AccountEntity, asc: List<TxnWithLines>, today: LocalDate, start: Long): CardCycleInfo? {
        if (a.kind != AccountKind.CREDIT_CARD) return null
        val cycle = CreditCardCycle(a.statementDay ?: return null, a.dueDay ?: return null)
        fun day(t: TxnWithLines) = Instant.ofEpochMilli(t.txn.date).atZone(zone).toLocalDate()
        val period = cycle.periodFor(today)
        val lastStatement = period.start.minusDays(1)
        val balanceAtStatement = start + asc.filter { !day(it).isAfter(lastStatement) }.sumOf { signedFor(it, a.id) }
        val after = asc.filter { day(it).isAfter(lastStatement) }
        return CardCycleInfo(
            periodStart = period.start, periodEnd = period.end,
            spentThisPeriod = after.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount },
            lastStatement = lastStatement, statementOwed = (-balanceAtStatement).coerceAtLeast(0),
            paidSince = after.filter { it.txn.type == TxnType.TRANSFER && it.txn.toAccountId == a.id }.sumOf { it.txn.toAmount ?: it.txn.amount },
            dueDate = cycle.dueDateFor(lastStatement),
        )
    }

    companion object {
        fun signedFor(t: TxnWithLines, accountId: String): Long {
            val x = t.txn
            return when (x.type) {
                TxnType.INCOME -> x.amount
                TxnType.EXPENSE -> -x.amount
                TxnType.ADJUSTMENT -> x.amount
                TxnType.TRANSFER -> if (x.toAccountId == accountId) (x.toAmount ?: x.amount) else -x.amount
            }
        }
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { AccountDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailScreen(
    onBack: () -> Unit, onEdit: (String) -> Unit, onOpenTxn: (String) -> Unit,
    onPayBill: (cardId: String, amount: Long) -> Unit = { _, _ -> },
    onReconcile: (String) -> Unit = {},
    vm: AccountDetailViewModel = viewModel(factory = AccountDetailViewModel.Factory),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val a = s.account ?: return
    val ccy = d.currency(a.currency)
    var correcting by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(a.name) },
            actions = {
                IconButton(onClick = { onReconcile(a.id) }) { Icon(Icons.Filled.FactCheck, "Check against bank") }
                IconButton(onClick = { correcting = true }) { Icon(Icons.Filled.Tune, "Correct balance") }
                IconButton(onClick = { onEdit(a.id) }) { Icon(Icons.Filled.Edit, "Edit account") }
            },
        )
    }) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (a.kind == AccountKind.CREDIT_CARD) "Owed" else "Balance", style = MaterialTheme.typography.labelLarge)
                        val shown = if (a.kind == AccountKind.CREDIT_CARD) -s.balance else s.balance
                        Text(d.money(shown, ccy), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        if (a.kind == AccountKind.CREDIT_CARD && a.creditLimit != null) {
                            Text("Available " + d.money(a.creditLimit + s.balance, ccy) + " of " + d.money(a.creditLimit, ccy),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        a.institution?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Text(a.reconciledAt?.let { "Checked against bank " + d.date(it) } ?: "Not checked against the bank yet",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
                        androidx.compose.material3.AssistChip(onClick = { onReconcile(a.id) }, label = { Text("Check against bank") },
                            leadingIcon = { Icon(Icons.Filled.FactCheck, null) })
                    }
                }
            }
            if (s.trend.isNotEmpty()) item {
                app.khutru.ui.reports.CashFlowTrendCard(s.trend, ccy, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
            }
            s.card?.let { cc ->
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val today = LocalDate.now()
                            val days = java.time.temporal.ChronoUnit.DAYS.between(today, cc.dueDate)
                            if (cc.leftToPay > 0) {
                                Text("Bill due " + d.date(cc.dueDate) + (if (days >= 0) " · $days days left" else " · overdue"),
                                    fontWeight = FontWeight.SemiBold, color = if (days < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
                                Text("Statement of ${d.date(cc.lastStatement)}: ${d.money(cc.statementOwed, ccy)}" +
                                    (if (cc.paidSince > 0) " · paid ${d.money(cc.paidSince, ccy)}" else ""))
                                Text("Left to pay " + d.money(cc.leftToPay, ccy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            } else Text("Last statement (${d.date(cc.lastStatement)}) is paid.", color = MaterialTheme.colorScheme.primary)
                            Text("This cycle ${d.shortDate(cc.periodStart)} – ${d.shortDate(cc.periodEnd)}: spent ${d.money(cc.spentThisPeriod, ccy)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = { onPayBill(a.id, if (cc.leftToPay > 0) cc.leftToPay else (-s.balance).coerceAtLeast(0)) }) { Text("Pay bill") }
                        }
                    }
                }
            }
            items(s.rows, key = { it.txn.txn.id }) { r ->
                Column {
                    TxnRow(r.txn, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(r.txn.txn.id) },
                        perspectiveAccountId = a.id)
                    Row(Modifier.fillMaxWidth().padding(end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.End) {
                        Text("Balance " + d.money(r.balanceAfter, ccy), style = MaterialTheme.typography.labelSmall,
                            color = if (r.balanceAfter < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (s.hasOlder) item {
                androidx.compose.material3.TextButton(onClick = vm::showOlder, modifier = Modifier.fillMaxWidth().padding(8.dp)) { Text("Show older entries") }
            }
        }
    }

    if (correcting) CorrectBalanceDialog(
        currentLabel = d.money(s.balance, ccy),
        currencyCode = ccy.code,
        onDismiss = { correcting = false },
        onConfirm = { text, note ->
            val target = MoneyParser.parse(text, Currencies.find(a.currency) ?: Currencies.NPR)
            if (target != null) { vm.correctBalance(target, note); correcting = false }
        },
    )
}

@Composable
private fun CorrectBalanceDialog(currentLabel: String, currencyCode: String, onDismiss: () -> Unit, onConfirm: (String, String?) -> Unit) {
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Correct balance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Khutru shows $currentLabel. Enter the real balance; the difference is recorded as a correction, not as income or expense.")
                OutlinedTextField(text, { text = it }, label = { Text("Actual balance ($currencyCode)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text, note.ifBlank { null }) }, enabled = text.isNotBlank()) { Text("Correct") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
