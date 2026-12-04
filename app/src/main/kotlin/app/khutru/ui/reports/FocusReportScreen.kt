package app.khutru.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.FiscalYear
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.Ledger
import app.khutru.core.report.PayeeTotal
import app.khutru.core.report.Reports
import app.khutru.core.report.Slice
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

/** Ranges for a focus report. */
enum class FocusRange(val label: String) { LAST_12("12 months"), THIS_FY("This fiscal year"), LAST_FY("Last fiscal year") }

data class FocusReport(
    val title: String,
    /** "category" or "person". */
    val kind: String,
    val range: DateRange,
    val total: Long,
    /** Share of all spending in the range. */
    val share: Double,
    val months: List<FlowBucket>,
    val averageMonth: Long,
    /** Subcategories (category report) or categories (person report). */
    val parts: List<Slice>,
    val titles: List<PayeeTotal>,
    /** Person report: each person's spending, to compare. */
    val people: List<Pair<String, Long>> = emptyList(),
)

/**
 * One category or one person over a longer range: month-by-month trend, what it was made of, what was bought most,
 * and its share of all spending. Reached from Reports.
 */
class FocusReportViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val kind: String = checkNotNull(handle["kind"])
    val id: String = checkNotNull(handle["id"])
    private val zone = ZoneId.systemDefault()
    val choice = MutableStateFlow(FocusRange.LAST_12)

    private fun rangeFor(ch: FocusRange, p: PeriodCalculator, today: LocalDate): DateRange = when (ch) {
        FocusRange.THIS_FY -> FiscalYear.of(today).let { DateRange(it.start, minOf(it.endInclusive, today)) }
        FocusRange.LAST_FY -> FiscalYear.of(today).previous().range
        FocusRange.LAST_12 -> {
            var m = p.periodContaining(today, PeriodType.MONTH); repeat(11) { m = p.previous(m) }
            DateRange(m.start, today)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FocusReport?> = combine(choice, c.settings.display) { ch, d -> ch to d }.flatMapLatest { (ch, disp) ->
        val periods = PeriodCalculator(disp.calendar)
        val range = rangeFor(ch, periods, LocalDate.now(zone))
        val from = range.start.atStartOfDay(zone).toInstant().toEpochMilli()
        combine(c.db.txns().observePostedFrom(from), c.accounts.accounts, c.categories.categories, c.people.people) { txns, accs, cats, people ->
            val entries = txns.map { LedgerMapper.entry(it, zone) }
            fun ledgerOf(list: List<app.khutru.core.report.Entry>) =
                Ledger(accs.map(LedgerMapper::account), cats.map(LedgerMapper::category), list, disp.homeCurrency)
            val all = Reports(ledgerOf(entries), periods)
            val allSpend = all.totals(range).expense.coerceAtLeast(1)
            if (kind == "person") {
                val mine = Reports(ledgerOf(entries.filter { it.spentBy == id }), periods)
                val months = mine.incomeExpense(range, PeriodType.MONTH)
                val total = months.sumOf { it.expense }
                val byPerson = entries.filter { it.type == app.khutru.core.report.EntryType.EXPENSE && it.date in range }
                    .groupBy { it.spentBy }.map { (p, v) -> (people.firstOrNull { it.id == p }?.name ?: "Not set") to v.sumOf { it.amount } }
                    .sortedByDescending { it.second }
                FocusReport(people.firstOrNull { it.id == id }?.name ?: "Person", kind, range, total, total.toDouble() / allSpend, months,
                    months.filter { it.expense > 0 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.expense } / m.size },
                    mine.categoryBreakdown(range, income = false), mine.topPayees(range, 8), byPerson)
            } else {
                val monthly = all.categoryMonthly(range, id)
                val total = monthly.sumOf { it.second }
                val months = monthly.map { (p, v) -> FlowBucket(p, 0, v) }
                FocusReport(cats.firstOrNull { it.id == id }?.name ?: "Category", kind, range, total, total.toDouble() / allSpend, months,
                    monthly.filter { it.second > 0 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.second } / m.size },
                    all.categoryBreakdown(range, income = false, parentId = id).takeIf { it.size > 1 }.orEmpty(), all.topTitlesIn(range, id))
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { FocusReportViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun FocusReportScreen(onBack: () -> Unit, onOpenCategory: (String) -> Unit, onOpenEntries: (String) -> Unit = {},
                      vm: FocusReportViewModel = viewModel(factory = FocusReportViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    // A person's report counts their expenses; a category's counts every expense line in it and its subcategories.
    fun entries(title: String, range: DateRange) = onOpenEntries(
        if (vm.kind == "person") entriesRoute(title, range, app.khutru.data.db.TxnType.EXPENSE, person = vm.id)
        else entriesRoute(title, range, app.khutru.data.db.TxnType.EXPENSE, category = vm.id))
    val choice by vm.choice.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    KPage(
        title = s?.title ?: if (vm.kind == "person") "Person" else "Category",
        onBack = onBack,
        subtitle = s?.let { d.date(it.range.start) + " – " + d.date(it.range.endInclusive) },
    ) {
        item(key = "range") {
            KChoiceChips(FocusRange.entries.map { it to it.label }, choice, { vm.choice.value = it }, Modifier.padding(horizontal = 16.dp))
        }
        val r = s ?: return@KPage
        item(key = "total") {
            KCard {
                Text(if (r.kind == "person") "${r.title} spent" else "Spent on ${r.title}", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(r.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                ChartCaption("${d.percent(r.share)} of all spending · about ${d.money(r.averageMonth / 100 * 100)} a month")
                KDivider()
                KNavRow("All entries", "Every expense behind this total", onClick = { entries(r.title, r.range) })
            }
        }
        item(key = "months") {
            KCard {
                KCardTitle("Month by month", "Spending each month, oldest first")
                IncomeExpenseBars(r.months, r.months.map { d.month(it.period.start).take(3) },
                    caption = if (r.months.any { it.income != 0L }) null else "Numbers above the bars are each month's spending") { i, _ ->
                    val m = r.months[i]
                    entries(r.title + " · " + d.month(m.period.start), m.period.range)
                }
                r.months.maxByOrNull { it.expense }?.takeIf { it.expense > 0 }?.let {
                    Text("Highest: ${d.month(it.period.start)} · ${d.money(it.expense)}", style = MaterialTheme.typography.bodyMedium)
                }
                // Each month with spending opens its entries, as its bar does.
                r.months.filter { it.expense != 0L }.takeLast(12).forEach { m ->
                    KDivider()
                    KNavRow(d.month(m.period.start), value = d.money(m.expense), onClick = { entries(r.title + " · " + d.month(m.period.start), m.period.range) })
                }
            }
        }
        if (r.parts.isNotEmpty()) item(key = "parts") {
            KCard {
                KCardTitle(if (r.kind == "person") "On what" else "Made up of",
                    if (r.kind == "person") "Their spending by category · tap one for its report" else "Its parts, as a share of its spending")
                ShareList(r.parts.mapIndexed { i, p ->
                    val id = p.categoryId
                    ShareRow(p.name, p.amount, p.share, chartColor(i),
                        onClick = if (r.kind == "person" && id != null) ({ onOpenCategory(id) }) else null)
                })
            }
        }
        if (r.people.size > 1) item(key = "people") {
            val total = r.people.sumOf { it.second }.coerceAtLeast(1)
            KCard {
                KCardTitle("Everyone's share", "Each person's part of all spending")
                ShareList(r.people.mapIndexed { i, (name, amount) -> ShareRow(name, amount, amount.toDouble() / total, chartColor(i)) })
            }
        }
        if (r.titles.isNotEmpty()) item(key = "titles") {
            KCard {
                KCardTitle("Most spent on", "The titles with the most spending, and how many times")
                r.titles.forEachIndexed { i, t ->
                    if (i > 0) KDivider()
                    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                            Text(d.money(t.amount), fontWeight = FontWeight.SemiBold)
                            ChartCaption("${t.count}×")
                        }
                    }
                }
            }
        }
    }
}
