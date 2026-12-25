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
import androidx.compose.ui.unit.sp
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
import app.khutru.data.db.CategoryType
import app.khutru.data.db.TxnType
import app.khutru.ui.components.MoneyColors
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

/** Ranges for a focus report. */
enum class FocusRange(private val en: String) {
    THIS_MONTH("This month"), LAST_MONTH("Last month"), LAST_12("Last 12 months"),
    THIS_FY("This fiscal year"), LAST_FY("Last fiscal year"), ALL_TIME("All time"), CUSTOM("Pick dates…");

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
    /** Category report: its kind. Income categories count money in; both-ways ones show in, out and net. */
    val catType: CategoryType = CategoryType.EXPENSE,
    /** Both-ways category: money in over the range ([total] is money out). */
    val income: Long = 0,
    /** Both-ways category: where the money in came from. */
    val incomeTitles: List<PayeeTotal> = emptyList(),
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

    private fun rangeFor(ch: FocusRange, p: PeriodCalculator, today: LocalDate, picked: DateRange?, earliest: LocalDate?): DateRange = when (ch) {
        FocusRange.ALL_TIME -> DateRange(minOf(earliest ?: today, today), today)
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
    val state: StateFlow<FocusReport?> = combine(choice, custom, c.settings.display, c.db.txns().firstDate()) { ch, picked, d, first ->
        Pair(Triple(ch, picked, d), first?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() })
    }.distinctUntilChanged().flatMapLatest { (inp, earliest) -> val (ch, picked, disp) = inp
        val periods = PeriodCalculator(disp.calendar)
        val range = rangeFor(ch, periods, LocalDate.now(zone), picked, earliest)
        val from = range.start.atStartOfDay(zone).toInstant().toEpochMilli()
        combine(c.db.txns().observePostedFrom(from), c.accounts.accounts, c.categories.categories, c.people.spenders) { txns, accs, cats, people ->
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
                val cat = cats.firstOrNull { it.id == id }
                val type = cat?.type ?: CategoryType.EXPENSE
                val months = all.categoryFlow(range, id)
                val spent = months.sumOf { it.expense }; val received = months.sumOf { it.income }
                val name = cat?.name ?: t("Category")
                fun avg(v: (FlowBucket) -> Long) = months.map(v).filter { it != 0L }.let { m -> if (m.isEmpty()) 0 else m.sum() / m.size }
                when (type) {
                    // Income: [total] and the months count money in; the bars show it as income.
                    CategoryType.INCOME -> FocusReport(name, kind, range, received, received.toDouble() / all.totals(range).income.coerceAtLeast(1),
                        months, avg { it.income }, all.categoryBreakdown(range, income = true, parentId = id).takeIf { it.size > 1 }.orEmpty(),
                        all.topTitlesIn(range, id, income = true), catType = type)
                    CategoryType.EXPENSE -> FocusReport(name, kind, range, spent, spent.toDouble() / allSpend,
                        months.map { it.copy(income = 0) }, avg { it.expense },
                        all.categoryBreakdown(range, income = false, parentId = id).takeIf { it.size > 1 }.orEmpty(), all.topTitlesIn(range, id), catType = type)
                    CategoryType.BOTH -> FocusReport(name, kind, range, spent, spent.toDouble() / allSpend, months, avg { it.net },
                        all.categoryBreakdown(range, income = false, parentId = id).takeIf { it.size > 1 }.orEmpty(), all.topTitlesIn(range, id),
                        catType = type, income = received, incomeTitles = all.topTitlesIn(range, id, income = true))
                }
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
    // A person's report counts their expenses; a category's counts every line of its kind in it and its subcategories
    // (both kinds for a both-ways category).
    fun entries(title: String, range: DateRange) = onOpenEntries(
        if (vm.kind == "person") entriesRoute(title, range, TxnType.EXPENSE, person = vm.id)
        else entriesRoute(title, range, when (s?.catType) { CategoryType.INCOME -> TxnType.INCOME; CategoryType.BOTH -> null; else -> TxnType.EXPENSE },
            category = vm.id))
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
        val incomeCat = r.kind == "category" && r.catType == CategoryType.INCOME
        val both = r.kind == "category" && r.catType == CategoryType.BOTH
        // What a month counts: money in (income category), in minus out (both ways) or money out.
        fun monthValue(m: FlowBucket) = when { incomeCat -> m.income; both -> m.net; else -> m.expense }
        item(key = "total") {
            KCard {
                if (both) {
                    // Money in, money out and what is left, side by side.
                    Text(t("{0}: in and out", r.title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        listOf(Triple(t("Received"), r.income, MoneyColors.income()), Triple(t("Spent"), r.total, MoneyColors.expense()),
                            Triple(t("Net"), r.income - r.total, MaterialTheme.colorScheme.onSurface)).forEach { (label, v, color) ->
                            Column(Modifier.weight(1f)) {
                                ChartCaption(label)
                                Text(d.money(v), style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold, maxLines = 1,
                                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))
                            }
                        }
                    }
                    ChartCaption(t("About {0} a month, in minus out", d.money(r.averageMonth / 100 * 100)))
                } else {
                    Text(when { r.kind == "person" -> t("{0} spent", r.title); incomeCat -> t("Received in {0}", r.title); else -> t("Spent on {0}", r.title) },
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(d.money(r.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    ChartCaption(if (incomeCat) t("{0} of all income · about {1} a month", d.percent(r.share), d.money(r.averageMonth / 100 * 100))
                        else t("{0} of all spending · about {1} a month", d.percent(r.share), d.money(r.averageMonth / 100 * 100)))
                }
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
                if (!both) r.months.maxByOrNull(::monthValue)?.takeIf { monthValue(it) > 0 }?.let {
                    Text(t("Highest: {0} · {1}", d.month(it.period.start), d.money(monthValue(it))), style = MaterialTheme.typography.bodyMedium)
                }
                // Each month with money in the category opens its entries, as its bar does.
                r.months.filter { it.expense != 0L || it.income != 0L }.takeLast(12).forEach { m ->
                    KDivider()
                    KNavRow(d.month(m.period.start), value = d.money(monthValue(m)),
                        subtitle = if (both) t("In {0} · out {1}", d.money(m.income), d.money(m.expense)) else null,
                        onClick = { entries(r.title + " · " + d.month(m.period.start), m.period.range) })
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
        if (r.incomeTitles.isNotEmpty()) item(key = "income-titles") { TitlesCard(t("Most received from"), r.incomeTitles) }
        if (r.titles.isNotEmpty()) item(key = "titles") { TitlesCard(if (incomeCat) t("Most received from") else t("Most spent on"), r.titles) }
    }
}

/** The titles that took (or brought) the most, with how often each came up. */
@Composable
private fun TitlesCard(heading: String, titles: List<PayeeTotal>) {
    val d = LocalDisplay.current
    KCard {
        KCardTitle(heading)
        titles.forEachIndexed { i, title ->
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
