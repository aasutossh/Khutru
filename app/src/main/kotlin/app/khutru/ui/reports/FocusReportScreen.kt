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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import app.khutru.ui.components.KDateRangePickerDialog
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
import app.khutru.ui.i18n.t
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
enum class FocusRange(private val en: String) {
    THIS_MONTH("This month"), LAST_MONTH("Last month"), LAST_12("Last 12 months"),
    THIS_FY("This fiscal year"), LAST_FY("Last fiscal year"), CUSTOM("Pick dates…");

    /** Shown in the app's language; the English is the key. */
    val label: String get() = t(en)
}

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
    // This month first: Home's "Where it went" and Reports open here from this month's figures.
    val choice = MutableStateFlow(FocusRange.THIS_MONTH)
    /** The dates picked for [FocusRange.CUSTOM]. */
    val custom = MutableStateFlow<DateRange?>(null)

    fun pick(start: LocalDate, end: LocalDate) { custom.value = DateRange(start, end); choice.value = FocusRange.CUSTOM }

    private fun rangeFor(ch: FocusRange, p: PeriodCalculator, today: LocalDate, picked: DateRange?): DateRange = when (ch) {
        FocusRange.THIS_MONTH -> p.periodContaining(today, PeriodType.MONTH).let { DateRange(it.start, today) }
        FocusRange.LAST_MONTH -> p.previous(p.periodContaining(today, PeriodType.MONTH)).range
        FocusRange.CUSTOM -> picked ?: p.periodContaining(today, PeriodType.MONTH).let { DateRange(it.start, today) }
        FocusRange.THIS_FY -> FiscalYear.of(today).let { DateRange(it.start, minOf(it.endInclusive, today)) }
        FocusRange.LAST_FY -> FiscalYear.of(today).previous().range
        FocusRange.LAST_12 -> {
            var m = p.periodContaining(today, PeriodType.MONTH); repeat(11) { m = p.previous(m) }
            DateRange(m.start, today)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FocusReport?> = combine(choice, custom, c.settings.display) { ch, picked, d -> Triple(ch, picked, d) }.flatMapLatest { (ch, picked, disp) ->
        val periods = PeriodCalculator(disp.calendar)
        val range = rangeFor(ch, periods, LocalDate.now(zone), picked)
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
                    .groupBy { it.spentBy }.map { (p, v) -> (people.firstOrNull { it.id == p }?.name ?: t("Not set")) to v.sumOf { it.amount } }
                    .sortedByDescending { it.second }
                FocusReport(people.firstOrNull { it.id == id }?.name ?: t("Person"), kind, range, total, total.toDouble() / allSpend, months,
                    months.filter { it.expense > 0 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.expense } / m.size },
                    mine.categoryBreakdown(range, income = false), mine.topPayees(range, 8), byPerson)
            } else {
                val monthly = all.categoryMonthly(range, id)
                val total = monthly.sumOf { it.second }
                val months = monthly.map { (p, v) -> FlowBucket(p, 0, v) }
                FocusReport(cats.firstOrNull { it.id == id }?.name ?: t("Category"), kind, range, total, total.toDouble() / allSpend, months,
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
        title = s?.title ?: if (vm.kind == "person") t("Person") else t("Category"),
        onBack = onBack,
        subtitle = s?.let { d.date(it.range.start) + " – " + d.date(it.range.endInclusive) },
    ) {
        item(key = "range") {
            var picking by remember { mutableStateOf(false) }
            Box(Modifier.padding(horizontal = 16.dp)) {
                DropPill(if (choice == FocusRange.CUSTOM) t("Custom dates") else choice.label, t("Period"), FocusRange.entries.map { it.label }) { i ->
                    val ch = FocusRange.entries[i]
                    if (ch == FocusRange.CUSTOM) picking = true else vm.choice.value = ch
                }
            }
            if (picking) {
                val now = s?.range
                KDateRangePickerDialog(now?.start ?: LocalDate.now().withDayOfMonth(1), now?.endInclusive ?: LocalDate.now(),
                    onDismiss = { picking = false }) { a, b -> vm.pick(a, b); picking = false }
            }
        }
        val r = s ?: return@KPage
        item(key = "total") {
            KCard {
                Text(if (r.kind == "person") t("{0} spent", r.title) else t("Spent on {0}", r.title), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(r.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                ChartCaption(t("{0} of all spending · about {1} a month", d.percent(r.share), d.money(r.averageMonth / 100 * 100)))
                KDivider()
                KNavRow(t("All entries"), onClick = { entries(r.title, r.range) })
            }
        }
        // One month has no trend to show.
        if (r.months.size > 1) item(key = "months") {
            KCard {
                KCardTitle(t("Month by month"))
                IncomeExpenseBars(r.months, r.months.map { d.month(it.period.start).take(3) }) { i, _ ->
                    val m = r.months[i]
                    entries(r.title + " · " + d.month(m.period.start), m.period.range)
                }
                r.months.maxByOrNull { it.expense }?.takeIf { it.expense > 0 }?.let {
                    Text(t("Highest: {0} · {1}", d.month(it.period.start), d.money(it.expense)), style = MaterialTheme.typography.bodyMedium)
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
                KCardTitle(if (r.kind == "person") t("On what") else t("Made up of"))
                ShareList(r.parts.mapIndexed { i, p ->
                    val id = p.categoryId
                    ShareRow(engineName(id, p.name), p.amount, p.share, chartColor(i),
                        onClick = if (r.kind == "person" && id != null) ({ onOpenCategory(id) }) else null)
                })
            }
        }
        if (r.people.size > 1) item(key = "people") {
            val total = r.people.sumOf { it.second }.coerceAtLeast(1)
            KCard {
                KCardTitle(t("Everyone's share"))
                ShareList(r.people.mapIndexed { i, (name, amount) -> ShareRow(name, amount, amount.toDouble() / total, chartColor(i)) })
            }
        }
        if (r.titles.isNotEmpty()) item(key = "titles") {
            KCard {
                KCardTitle(t("Most spent on"))
                r.titles.forEachIndexed { i, title ->
                    if (i > 0) KDivider()
                    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                            Text(d.money(title.amount), fontWeight = FontWeight.SemiBold)
                            ChartCaption("${title.count}×")
                        }
                    }
                }
            }
        }
    }
}
