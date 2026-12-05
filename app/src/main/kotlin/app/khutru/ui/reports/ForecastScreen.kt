package app.khutru.ui.reports

import app.khutru.core.calendar.toBsDate
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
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
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.i18n.t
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

data class ForecastUi(val result: ForecastResult? = null, val currency: String = "NPR", val horizon: Int = 30, val includeLoans: Boolean = true,
    val liquidCount: Int = 0, val salarySet: Boolean = false)

class ForecastViewModel(c: AppContainer) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    val horizon = MutableStateFlow(30)
    val includeLoans = MutableStateFlow(true)
    private fun Long.day(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

    private val sources = combine(c.accounts.accounts, c.accounts.balances, c.txns.due, c.recurring.rules, c.loans.views) { a, b, d, r, l -> Sources(a, b, d, r, l) }
        .combine(c.salary.profile) { s, p -> s.copy(salary = p) }

    private data class Sources(
        val accounts: List<AccountEntity>, val balances: List<app.khutru.data.db.AccountBalance>, val due: List<app.khutru.data.db.TxnWithLines>,
        val rules: List<app.khutru.data.db.RecurringRuleEntity>, val loans: List<app.khutru.data.LoanView>,
        val salary: app.khutru.data.SalaryProfile? = null,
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
        s.due.forEach { due ->
            val x = due.txn
            effect(x.type, x.accountId, x.toAccountId, x.amount, x.toAmount)?.let { events += ForecastEvent(x.date.day(), it, x.title.ifBlank { t("Due payment") }, ForecastSource.DUE) }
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
            val open = st.plan.filter { it.no > st.installmentsCovered && !it.dueDate.isAfter(end) }
            // Missed instalments are one "overdue" line today, not a pile of separate EMIs.
            // What is actually unpaid from past instalments (a short payment leaves only the gap, not a whole EMI).
            val coming = open.filter { !it.dueDate.isBefore(today) }
            if (st.arrears > 0) events += ForecastEvent(today, sign * st.arrears,
                if (st.overdue.size > 1) t("{0}: overdue ({1} EMIs)", v.loan.counterparty, st.overdue.size) else t("{0}: overdue", v.loan.counterparty),
                ForecastSource.LOAN)
            coming.forEachIndexed { i, ins ->
                val amount = if (i == 0 && st.arrears == 0L) st.nextDueAmount.takeIf { it > 0 } ?: ins.emi else ins.emi
                events += ForecastEvent(ins.dueDate, sign * amount, t("EMI: {0}", v.loan.counterparty), ForecastSource.LOAN)
            }
        }
        s.accounts.filter { it.kind == AccountKind.CREDIT_CARD && !it.archived && it.id in homeIds }.forEach { card ->
            val owed = -(bal[card.id] ?: 0)
            if (owed <= 0) return@forEach
            val due = runCatching {
                val cyc = CreditCardCycle(card.statementDay ?: return@forEach, card.dueDay ?: return@forEach)
                cyc.dueDateFor(cyc.periodFor(today).start.minusDays(1)).let { d -> if (d.isBefore(today)) cyc.dueDateFor(cyc.periodFor(today).end) else d }
            }.getOrNull() ?: return@forEach
            events += ForecastEvent(due, -owed, t("{0} bill", card.name), ForecastSource.CARD_BILL)
        }
        // Salary: take-home (after SSF, CIT and tax) into the bank on each pay day not yet recorded.
        val salaryCounted = s.salary?.let { it.gross > 0 && it.bankAccountId in liquidIds } == true
        s.salary?.takeIf { salaryCounted }?.let { p ->
            val net = runCatching { c.salary.split(p, preview = true).netTakeHome }.getOrNull() ?: return@let
            var monthStart = if (p.payCalendar == "AD") today.withDayOfMonth(1) else today.toBsDate().withDayOfMonth(1).toLocalDate()
            while (!monthStart.isAfter(end)) {
                val pay = c.salary.payDate(p, monthStart)
                if (!pay.isBefore(today) && !pay.isAfter(end) && !c.salary.alreadyRecorded(pay, p.payCalendar)) {
                    events += ForecastEvent(pay, net - c.salary.taxFor(p, pay), t("Salary (take-home)"), ForecastSource.SALARY)
                }
                monthStart = if (p.payCalendar == "AD") monthStart.plusMonths(1)
                    else monthStart.plusDays(monthStart.toBsDate().lengthOfMonth().toLong())
            }
        }
        ForecastUi(Forecast.project(start, today, h, events), home, h, withLoans, liquid.size, salaryCounted)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ForecastUi())

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ForecastViewModel(container()) } } }
}

/** Forecasts are estimates: whole rupees read better than paisa. */
private fun Long.rupees(): Long = Math.round(this / 100.0) * 100

@Composable
fun ForecastScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}, vm: ForecastViewModel = viewModel(factory = ForecastViewModel.Factory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val ccy = d.currency(ui.currency)
    fun m(x: Long) = d.money(x.rupees(), ccy)
    val r = ui.result
    KPage(
        title = t("Forecast"),
        onBack = onBack,
    ) {
        if (r == null) return@KPage
        val neg = r.firstNegative
        item(key = "summary") {
            KCard {
                Text(t("Expected on {0}", d.date(r.days.last().date)), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(m(r.end), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    color = if (r.end < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Row(Modifier.fillMaxWidth()) {
                    Stat(t("Now"), m(r.start), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    Stat(t("Coming in"), (if (r.totalIn > 0) "+" else "") + m(r.totalIn), MoneyColors.income(), Modifier.weight(1f))
                    Stat(t("Going out"), (if (r.totalOut > 0) "−" else "") + m(r.totalOut), MoneyColors.expense(), Modifier.weight(1f))
                }
                BalanceLine(r, Modifier.fillMaxWidth().height(120.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(d.shortDate(r.days.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(d.shortDate(r.days.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val (bg, fg) = if (neg != null) MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(12.dp)).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (neg != null) Icons.Filled.Warning else Icons.Filled.CheckCircle, null, tint = fg)
                    Text(
                        if (neg != null) t("Runs short on {0}. Lowest point {1} on {2}.", d.date(neg.date), m(r.lowest.balance), d.date(r.lowest.date))
                        else t("Never goes below {0} (on {1}).", m(r.lowest.balance), d.date(r.lowest.date)),
                        color = fg, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        item(key = "options") {
            KCard {
                Text(t("Look ahead"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(30, 60, 90).map { it to t("{0} days", it) }, ui.horizon, { h -> vm.horizon.value = h })
                KToggleRow(t("Count loan EMIs"), ui.includeLoans, { vm.includeLoans.value = it })
                Text(t("{0} cash, bank and wallet accounts in {1}; locked savings left out.", ui.liquidCount, ui.currency) +
                    (if (!ui.salarySet) " " + t("Payday isn't counted: set up Salary with a bank account.") else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "coming-h") { KSectionLabel(t("Coming up")) }
        if (r.timeline.isEmpty()) item(key = "empty") {
            KCard {
                Text(t("Nothing scheduled"), style = MaterialTheme.typography.titleMedium)
                Text(t("Bills, loan EMIs, payday and card due days show here."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        r.timeline.groupBy { it.first.date }.forEach { (date, evs) ->
            item(key = date.toString()) {
                KCard {
                    val after = evs.last().second
                    KCardTitle(if (date == r.days.first().date) t("Today · {0}", d.date(date)) else d.date(date), action = {
                        Text(t("Then {0}", m(after)), style = MaterialTheme.typography.labelMedium,
                            color = if (after < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    })
                    evs.forEach { (e, _) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(when (e.source) {
                                ForecastSource.DUE -> Icons.Filled.Schedule; ForecastSource.RECURRING -> Icons.Filled.EventRepeat
                                ForecastSource.LOAN -> Icons.Filled.Handshake; ForecastSource.CARD_BILL -> Icons.Filled.CreditCard
                                ForecastSource.SALARY -> Icons.Filled.Work
                            }, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Text(e.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text((if (e.amount < 0) "−" else "+") + m(kotlin.math.abs(e.amount)),
                                color = if (e.amount < 0) MoneyColors.expense() else MoneyColors.income(), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
private fun BalanceLine(r: ForecastResult, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val zero = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    val values = r.days.map { it.balance } + 0L
    val min = values.min(); val max = values.max().takeIf { it != min } ?: (min + 1)
    Canvas(modifier) {
        fun x(i: Int) = if (r.days.size <= 1) 0f else size.width * i / (r.days.size - 1)
        fun y(v: Long) = size.height - size.height * (v - min).toFloat() / (max - min)
        val p = Path()
        r.days.forEachIndexed { i, day ->
            // Step line: balance holds until the next event.
            if (i == 0) p.moveTo(x(i), y(day.balance)) else { p.lineTo(x(i), y(r.days[i - 1].balance)); p.lineTo(x(i), y(day.balance)) }
        }
        val area = Path().apply { addPath(p); lineTo(size.width, y(min)); lineTo(0f, y(min)); close() }
        drawPath(area, fill)
        if (min < 0) drawLine(zero, Offset(0f, y(0)), Offset(size.width, y(0)), 1.5.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        drawPath(p, line, style = Stroke(2.5.dp.toPx()))
    }
}
