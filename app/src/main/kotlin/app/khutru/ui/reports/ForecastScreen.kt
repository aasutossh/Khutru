package app.khutru.ui.reports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
import app.khutru.core.loan.CreditCardCycle
import app.khutru.core.loan.LoanDirection
import app.khutru.core.recurrence.Recurrence
import app.khutru.core.report.Forecast
import app.khutru.core.report.ForecastEvent
import app.khutru.core.report.ForecastResult
import app.khutru.core.report.ForecastSource
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.TxnType
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ForecastUi(val result: ForecastResult? = null, val currency: String = "NPR", val horizon: Int = 30, val includeLoans: Boolean = true, val liquidCount: Int = 0)

class ForecastViewModel(c: AppContainer) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    val horizon = MutableStateFlow(30)
    val includeLoans = MutableStateFlow(true)
    private fun Long.day(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

    private val sources = combine(c.accounts.accounts, c.accounts.balances, c.txns.due, c.recurring.rules, c.loans.views) { a, b, d, r, l -> Sources(a, b, d, r, l) }

    private data class Sources(
        val accounts: List<AccountEntity>, val balances: List<app.khutru.data.db.AccountBalance>, val due: List<app.khutru.data.db.TxnWithLines>,
        val rules: List<app.khutru.data.db.RecurringRuleEntity>, val loans: List<app.khutru.data.LoanView>,
    )

    val ui: StateFlow<ForecastUi> = combine(sources, c.settings.display, horizon, includeLoans) { s, disp, h, withLoans ->
        val home = disp.homeCurrency
        val today = LocalDate.now(zone)
        val end = today.plusDays(h.toLong())
        val liquid = s.accounts.filter { it.kind == AccountKind.NORMAL && !it.archived && !it.locked && !it.excludeFromReports && it.currency == home }
        val liquidIds = liquid.map { it.id }.toSet()
        val bal = s.balances.associate { it.accountId to it.balance }
        val start = liquid.sumOf { bal[it.id] ?: 0 }
        val homeIds = s.accounts.filter { it.currency == home }.map { it.id }.toSet()

        /** Effect on liquid money of an entry, or null when it does not touch liquid accounts. */
        fun effect(type: TxnType, from: String, to: String?, amount: Long, toAmount: Long?): Long? = when (type) {
            TxnType.EXPENSE -> if (from in liquidIds) -amount else null
            TxnType.INCOME -> if (from in liquidIds) amount else null
            TxnType.TRANSFER -> when {
                from in liquidIds && to in liquidIds -> null
                from in liquidIds -> -amount
                to in liquidIds -> toAmount ?: amount
                else -> null
            }
            TxnType.ADJUSTMENT -> null
        }

        val events = mutableListOf<ForecastEvent>()
        s.due.forEach { t ->
            val x = t.txn
            effect(x.type, x.accountId, x.toAccountId, x.amount, x.toAmount)?.let { events += ForecastEvent(x.date.day(), it, x.title.ifBlank { "Due payment" }, ForecastSource.DUE) }
        }
        s.rules.filter { it.active }.forEach { r ->
            val t = c.recurring.template(r) ?: return@forEach
            val from = maxOf(today, r.generatedThrough?.day()?.plusDays(1) ?: today)
            if (from.isAfter(end)) return@forEach
            val amt = effect(t.type, t.accountId, t.toAccountId, t.amount, t.toAmount) ?: return@forEach
            Recurrence.occurrences(c.recurring.ruleOf(r), from, end).forEach { d -> events += ForecastEvent(d, amt, t.title.ifBlank { r.name }, ForecastSource.RECURRING) }
        }
        if (withLoans) s.loans.filter { !it.loan.closed && it.currency == home }.forEach { v ->
            val st = v.state ?: return@forEach
            val sign = if (v.direction == LoanDirection.LENT) 1 else -1
            st.plan.filter { it.no > st.installmentsCovered && !it.dueDate.isAfter(end) }.forEachIndexed { i, ins ->
                val amount = if (i == 0) st.nextDueAmount.takeIf { it > 0 } ?: ins.emi else ins.emi
                events += ForecastEvent(ins.dueDate, sign * amount, "EMI: ${v.loan.counterparty}", ForecastSource.LOAN)
            }
        }
        s.accounts.filter { it.kind == AccountKind.CREDIT_CARD && !it.archived && it.id in homeIds }.forEach { card ->
            val owed = -(bal[card.id] ?: 0)
            if (owed <= 0) return@forEach
            val due = runCatching {
                val cyc = CreditCardCycle(card.statementDay ?: return@forEach, card.dueDay ?: return@forEach)
                cyc.dueDateFor(cyc.periodFor(today).start.minusDays(1)).let { d -> if (d.isBefore(today)) cyc.dueDateFor(cyc.periodFor(today).end) else d }
            }.getOrNull() ?: return@forEach
            events += ForecastEvent(due, -owed, "${card.name} bill", ForecastSource.CARD_BILL)
        }
        ForecastUi(Forecast.project(start, today, h, events), home, h, withLoans, liquid.size)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ForecastUi())

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ForecastViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastScreen(onBack: () -> Unit, vm: ForecastViewModel = viewModel(factory = ForecastViewModel.Factory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val ccy = d.currency(ui.currency)
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Cash-flow forecast") })
    }) { inner ->
        val r = ui.result ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 90).forEach { h -> FilterChip(ui.horizon == h, { vm.horizon.value = h }, label = { Text("$h days") }) }
                    FilterChip(ui.includeLoans, { vm.includeLoans.value = !ui.includeLoans }, label = { Text("Loan EMIs") })
                }
            }
            item {
                val neg = r.firstNegative
                Card(colors = CardDefaults.cardColors(containerColor = if (neg != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("In ${ui.horizon} days", style = MaterialTheme.typography.labelLarge)
                        Text(d.money(r.end, ccy), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Now ${d.money(r.start, ccy)} · coming in ${d.money(r.totalIn, ccy)} · going out ${d.money(r.totalOut, ccy)}")
                        Text("Lowest ${d.money(r.lowest.balance, ccy)} on ${d.date(r.lowest.date)}", fontWeight = FontWeight.SemiBold)
                        if (neg != null) Text("Money runs short on ${d.date(neg.date)}.", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                        Text("Cash, bank and wallet accounts in ${ui.currency} (${ui.liquidCount}); locked savings excluded.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { BalanceLine(r) }
            if (r.timeline.isEmpty()) item { Text("Nothing scheduled. Add recurring payments, loans or card due days to see what is coming.") }
            items(r.timeline) { (e, after) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(e.label, maxLines = 1)
                        Text(d.date(e.date) + " · " + when (e.source) {
                            ForecastSource.DUE -> "due"; ForecastSource.RECURRING -> "recurring"; ForecastSource.LOAN -> "loan"; ForecastSource.CARD_BILL -> "card bill (full balance)"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                        Text(d.money(e.amount, ccy), color = if (e.amount < 0) MoneyColors.expense() else MoneyColors.income())
                        Text(d.money(after, ccy), style = MaterialTheme.typography.bodySmall,
                            color = if (after < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BalanceLine(r: ForecastResult) {
    val line = MaterialTheme.colorScheme.primary
    val zero = MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
    val values = r.days.map { it.balance } + 0L
    val min = values.min(); val max = values.max().takeIf { it != min } ?: (min + 1)
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        fun x(i: Int) = if (r.days.size <= 1) 0f else size.width * i / (r.days.size - 1)
        fun y(v: Long) = size.height - size.height * (v - min).toFloat() / (max - min)
        if (min < 0) drawLine(zero, Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx())
        val p = Path()
        r.days.forEachIndexed { i, day ->
            // Step line: balance holds until the next event.
            if (i == 0) p.moveTo(x(i), y(day.balance)) else { p.lineTo(x(i), y(r.days[i - 1].balance)); p.lineTo(x(i), y(day.balance)) }
        }
        drawPath(p, line, style = Stroke(2.5.dp.toPx()))
    }
}
