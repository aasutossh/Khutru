package app.khutru.ui.reports

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.core.calendar.RangePreset
import app.khutru.core.money.Currencies
import app.khutru.core.report.Cashbook
import app.khutru.core.report.DataQuality
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.FlowTotals
import app.khutru.core.report.Ledger
import app.khutru.core.report.PayeeTotal
import app.khutru.core.report.ReportTable
import app.khutru.core.report.Reports
import app.khutru.core.report.Slice
import app.khutru.core.report.WorthPoint
import app.khutru.ui.components.Display
import app.khutru.ui.components.KDatePickerDialog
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
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

enum class RangeChoice(val label: String) {
    THIS_MONTH("This month"), LAST_MONTH("Last month"), LAST_12("Last 12 months"),
    THIS_FY("This fiscal year"), LAST_FY("Last fiscal year"), CUSTOM("Custom"),
}

data class ReportsState(
    val ready: Boolean = false,
    val range: DateRange? = null,
    val bucket: PeriodType = PeriodType.MONTH,
    val totals: FlowTotals = FlowTotals(0, 0, 0),
    val previous: FlowTotals = FlowTotals(0, 0, 0),
    val lastYear: FlowTotals = FlowTotals(0, 0, 0),
    /** Days elapsed when the period is still running: comparisons then use the same number of days. */
    val toDateDays: Int? = null,
    /** Top-level categories that moved most against the previous period (same days), largest change first. */
    val movers: List<Mover> = emptyList(),
    /** Top categories month by month over the last 6 months (or the chosen range when longer). */
    val trend: app.khutru.core.report.Trend? = null,
    val largest: List<app.khutru.core.report.Entry> = emptyList(),
    /** Bank charges by kind (transfer, ATM, card, other) in the range, and in the fiscal year so far. */
    val charges: List<Slice> = emptyList(),
    /** Expenses by the account paid from (cash, bank, wallet, card). */
    val byAccount: List<app.khutru.core.report.AccountSpend> = emptyList(),
    /** Expenses by day of week, Sunday first. */
    val byWeekday: List<app.khutru.core.report.WeekdaySpend> = emptyList(),
    val chargesYear: List<Slice> = emptyList(),
    /** For ranges of about three months or more. */
    val year: app.khutru.core.report.YearSummary? = null,
    val flow: List<FlowBucket> = emptyList(),
    val expenseSlices: List<Slice> = emptyList(),
    val incomeSlices: List<Slice> = emptyList(),
    val drillParent: String? = null,
    val drillName: String? = null,
    val worth: List<WorthPoint> = emptyList(),
    val daily: Map<LocalDate, Long> = emptyMap(),
    val payees: List<PayeeTotal> = emptyList(),
    val quality: DataQuality? = null,
    val cashbook: Cashbook? = null,
    val accountNames: Map<String, String> = emptyMap(),
    val currency: String = "NPR",
    /** Spending per person ("Spent by"), empty when nobody is set. */
    val byPerson: List<app.khutru.data.PersonTotal> = emptyList(),
    val personNames: Map<String, String> = emptyMap(),
    val people: List<app.khutru.data.db.PersonEntity> = emptyList(),
    /** Reports for one person: null = everyone, [app.khutru.ui.txn.NOT_SET] = expenses without a person. */
    val personFilter: String? = null,
)

class ReportsViewModel(private val c: AppContainer) : ViewModel() {
    private val born = System.nanoTime()
    private val zone = ZoneId.systemDefault()
    val choice = MutableStateFlow(RangeChoice.THIS_MONTH)
    val custom = MutableStateFlow(LocalDate.now(zone).minusDays(29) to LocalDate.now(zone))
    private val drill = MutableStateFlow<Pair<String, String>?>(null)
    val personFilter = MutableStateFlow<String?>(null)

    private data class Inputs(val choice: RangeChoice, val custom: Pair<LocalDate, LocalDate>, val drill: Pair<String, String>?,
        val people: List<app.khutru.data.db.PersonEntity>, val person: String?)

    private fun rangeFor(ch: RangeChoice, custom: Pair<LocalDate, LocalDate>, p: PeriodCalculator, today: LocalDate): DateRange = when (ch) {
        RangeChoice.THIS_MONTH -> p.resolve(RangePreset.THIS_MONTH, today)
        RangeChoice.LAST_MONTH -> p.resolve(RangePreset.LAST_MONTH, today)
        RangeChoice.THIS_FY -> p.resolve(RangePreset.THIS_FISCAL_YEAR, today)
        RangeChoice.LAST_FY -> p.resolve(RangePreset.LAST_FISCAL_YEAR, today)
        RangeChoice.LAST_12 -> {
            var m = p.periodContaining(today, PeriodType.MONTH)
            repeat(11) { m = p.previous(m) }
            DateRange(m.start, p.periodContaining(today, PeriodType.MONTH).endInclusive)
        }
        RangeChoice.CUSTOM -> p.custom(custom.first, custom.second)
    }

    private val inputs = combine(choice, custom, drill, c.people.people, personFilter) { a, b, d, p, f -> Inputs(a, b, d, p, f) }

    /**
     * Reports read only the entries they can show: the range, the period before it, the same period last year and
     * the 12-month charts. Older history enters as each account's balance before that window (summed in SQL), so a
     * long history does not slow the screen down.
     */
    private fun windowStart(inp: Inputs, disp: app.khutru.settings.DisplaySettings): LocalDate {
        val today = LocalDate.now(zone)
        val range = rangeFor(inp.choice, inp.custom, PeriodCalculator(disp.calendar), today)
        return listOf(range.start.minusDays(range.days.toLong() + 1), range.start.minusYears(1).minusDays(35),
            today.withDayOfMonth(1).minusMonths(13)).min()
    }

    private class Window(val from: LocalDate, val txns: List<app.khutru.data.db.TxnWithLines>, val before: Map<String, Long>)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val window = combine(inputs, c.settings.display) { inp, disp -> windowStart(inp, disp) }
        .distinctUntilChanged()
        .flatMapLatest { from ->
            val ms = from.atStartOfDay(zone).toInstant().toEpochMilli()
            combine(c.db.txns().observePostedFrom(ms), c.db.accounts().observeBalancesBefore(ms)) { t, b ->
                Window(from, t, b.associate { it.accountId to it.balance })
            }
        }

    /** Tags with entries in the range (trips, events), most spent first. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val tags: StateFlow<List<app.khutru.data.db.TagSummary>> = combine(inputs, c.settings.display) { inp, disp ->
        rangeFor(inp.choice, inp.custom, PeriodCalculator(disp.calendar), LocalDate.now(zone))
    }.distinctUntilChanged().flatMapLatest { r ->
        c.tags.totalsIn(r.start.atStartOfDay(zone).toInstant().toEpochMilli(), r.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<ReportsState> = combine(
        c.accounts.accounts, c.categories.categories, window, c.settings.display, inputs,
    ) { accsAll, cats, win, disp, inp ->
        val allTxns = win.txns
        // Accounts start the window at their balance on that day.
        val accs = accsAll.map { a -> a.copy(openingBalance = win.before[a.id] ?: a.openingBalance) }
        app.khutru.perf("reports ${allTxns.size} entries, ${(System.nanoTime() - born) / 1_000_000} ms after open") {
        // One person's view: only their expenses (spent-by applies to expenses), so every section shows their spending.
        val txns = when (val f = inp.person) {
            null -> allTxns
            app.khutru.ui.txn.NOT_SET -> allTxns.filter { it.txn.type == app.khutru.data.db.TxnType.EXPENSE && it.txn.spentBy == null }
            else -> allTxns.filter { it.txn.spentBy == f }
        }
        val ledger = Ledger(accs.map(LedgerMapper::account), cats.map(LedgerMapper::category), txns.map { LedgerMapper.entry(it, zone) }, disp.homeCurrency)
        val periods = PeriodCalculator(disp.calendar)
        val r = Reports(ledger, periods)
        val today = LocalDate.now(zone)
        val range = rangeFor(inp.choice, inp.custom, periods, today)
        val bucket = when {
            range.days <= 1 -> PeriodType.DAY
            range.days <= 35 -> PeriodType.WEEK
            range.days <= 800 -> PeriodType.MONTH
            else -> PeriodType.YEAR
        }
        // A running period is compared with the same number of days of the earlier one, not the whole of it.
        val elapsed = if (!today.isBefore(range.start) && today.isBefore(range.endInclusive)) (java.time.temporal.ChronoUnit.DAYS.between(range.start, today) + 1).toInt() else null
        fun toDate(p: DateRange) = if (elapsed == null) p else DateRange(p.start, minOf(p.endInclusive, p.start.plusDays(elapsed - 1L)))
        val prevRange = toDate(periods.previousPeriod(range))
        val nowRange = toDate(range)
        val before = r.categoryBreakdown(prevRange, income = false, parentId = null).associateBy { it.categoryId }
        val now = r.categoryBreakdown(nowRange, income = false, parentId = null).associateBy { it.categoryId }
        val movers = (before.keys + now.keys).map { k -> Mover(k, (now[k] ?: before[k])!!.name, now[k]?.amount ?: 0, before[k]?.amount ?: 0) }
            .filter { kotlin.math.abs(it.change) >= 50_00 && it.name != "Other" }.sortedByDescending { kotlin.math.abs(it.change) }.take(5)
        val monthNow = periods.periodContaining(range.endInclusive, PeriodType.MONTH)
        var trendStart = monthNow; repeat(5) { trendStart = periods.previous(trendStart) }
        val trendRange = if (range.days >= 150) range else DateRange(trendStart.start, minOf(range.endInclusive, today))
        val summary = r.yearSummary(range)
        val feesParent = cats.firstOrNull { it.parentId == null && it.name.equals("Fees & Charges", true) && !it.deleted }?.id
        val chargeNames = app.khutru.data.CHARGE_NAMES.values.map { it.lowercase() }.toSet()
        fun chargesIn(rg: DateRange) = feesParent?.let { id -> r.categoryBreakdown(rg, income = false, parentId = id).filter { it.name.lowercase() in chargeNames && it.amount > 0 } }.orEmpty()
        val worthRange = if (range.days < 90) DateRange(periods.resolve(RangePreset.THIS_MONTH, today).start.minusMonths(11), range.endInclusive) else range
        ReportsState(
            ready = true, range = range, bucket = bucket,
            totals = r.totals(range), previous = r.totals(prevRange), lastYear = r.totals(toDate(periods.samePeriodLastYear(range))),
            toDateDays = elapsed, movers = movers,
            trend = r.categoryTrend(trendRange, PeriodType.MONTH, topN = 5).takeIf { it.periods.size >= 2 && it.series.isNotEmpty() },
            largest = summary.largestExpenses, year = summary.takeIf { range.days >= 85 },
            charges = chargesIn(range),
            byAccount = r.spendByAccount(range), byWeekday = r.spendByWeekday(range).takeIf { range.days >= 14 }.orEmpty(),
            chargesYear = if (inp.choice == RangeChoice.THIS_FY) emptyList() else chargesIn(periods.resolve(RangePreset.THIS_FISCAL_YEAR, today)),
            flow = r.incomeExpense(range, bucket),
            expenseSlices = r.categoryBreakdown(range, income = false, parentId = inp.drill?.first),
            incomeSlices = r.categoryBreakdown(range, income = true),
            drillParent = inp.drill?.first, drillName = inp.drill?.second,
            worth = r.netWorth(worthRange, PeriodType.MONTH),
            daily = r.dailySpend(range),
            payees = r.topPayees(range, 10),
            quality = r.dataQuality(range),
            cashbook = r.cashbook(null, range),
            accountNames = accs.associate { it.id to it.name },
            currency = disp.homeCurrency,
            people = inp.people, personFilter = inp.person,
            byPerson = if (inp.person != null) emptyList() else app.khutru.data.SpentBy.totals(txns.map { it.txn }, accs, disp.homeCurrency, range.start, range.endInclusive, zone),
            personNames = inp.people.associate { it.id to it.name },
        ) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportsState())

    fun drillInto(categoryId: String?, name: String) { if (categoryId != null && drill.value == null) drill.value = categoryId to name }
    fun drillUp() { drill.value = null }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ReportsViewModel(container()) } }
    }
}

/** Every exportable table for the current state. */
fun exportTables(s: ReportsState, d: Display): List<ReportTable> {
    val range = s.range ?: return emptyList()
    val t = TableBuilder(d, Currencies.find(s.currency) ?: Currencies.NPR, range)
    return listOfNotNull(
        t.incomeExpense(s.flow),
        t.categories(if (s.drillName != null) "Expenses: ${s.drillName}" else "Expenses by category", s.expenseSlices),
        t.categories("Income by category", s.incomeSlices),
        s.cashbook?.let { t.cashbook("Cashbook (all accounts)", it, s.accountNames) },
        t.netWorth(s.worth),
        t.payees(s.payees),
        s.byPerson.takeIf { it.isNotEmpty() }?.let { t.spentBy(it, s.personNames) },
        t.daily(s.daily),
        s.quality?.let { t.quality(it) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(contentPadding: PaddingValues, onOpenTxn: (String) -> Unit = {}, onOpenTag: (String) -> Unit = {}, onOpenYear: () -> Unit = {},
                  onOpenFocus: (kind: String, id: String) -> Unit = { _, _ -> },
                  vm: ReportsViewModel = viewModel(factory = ReportsViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val tagTotals by vm.tags.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val choice by vm.choice.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var exporting by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(
            title = { Text("Reports", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { exporting = true }, enabled = s.ready) { Icon(Icons.Filled.IosShare, "Export") }
            },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RangeChoice.entries.forEach { c -> FilterChip(choice == c, { vm.choice.value = c }, label = { Text(c.label) }) }
        }
        if (s.people.isNotEmpty() && features[app.khutru.settings.Feature.SPENT_BY]) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(s.personFilter == null, { vm.personFilter.value = null }, label = { Text("Everyone") })
            s.people.forEach { p -> FilterChip(s.personFilter == p.id, { vm.personFilter.value = p.id }, label = { Text(p.name) }) }
            FilterChip(s.personFilter == app.khutru.ui.txn.NOT_SET, { vm.personFilter.value = app.khutru.ui.txn.NOT_SET }, label = { Text("Not set") })
        }
        if (choice == RangeChoice.CUSTOM) Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = { pick = "from" }) { Text("From " + d.date(custom.first)) }
            TextButton(onClick = { pick = "to" }) { Text("To " + d.date(custom.second)) }
        }
        val range = s.range
        if (!s.ready || range == null) return@Column
        Text(d.date(range.start) + " – " + d.date(range.endInclusive), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // Four tabs instead of one long scroll: the overview, what the money went on, who and which account, and patterns.
        val tabs = listOf("Overview", "Categories", "People & accounts", "Patterns")
        androidx.compose.material3.PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            tabs.forEachIndexed { i, t -> androidx.compose.material3.Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tab == 0) item { SummarySection(s) }
            if (tab == 0) item {
                androidx.compose.material3.Card(onClick = onOpenYear, Modifier.fillMaxWidth(),
                    colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Year in review", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Fiscal year: earned, spent, saved, and where it went", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("›", style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            if (tab == 0 && s.flow.any { it.income != 0L || it.expense != 0L }) item {
                Section("Income vs expense") {
                    val labels = s.flow.map { b ->
                        when (s.bucket) {
                            PeriodType.WEEK, PeriodType.DAY -> d.shortDate(b.period.start)
                            else -> d.month(b.period.start).take(3)
                        }
                    }
                    IncomeExpenseBars(s.flow, labels)
                }
            }
            if (tab == 1) item { CategorySection(s, onDrill = vm::drillInto, onUp = vm::drillUp, onTrend = { onOpenFocus("category", it) }) }
            if (tab == 1 && s.movers.isNotEmpty() && s.drillParent == null) item {
                Section("Biggest changes") {
                    Text(s.toDateDays?.let { "First $it days, against the same days of the previous period" } ?: "Against the previous period",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.movers.forEach { m ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = m.categoryId != null) { m.categoryId?.let { onOpenFocus("category", it) } }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name, maxLines = 1)
                                Text(d.money(m.before) + " → " + d.money(m.now), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text((if (m.change > 0) "▲ " else "▼ ") + d.money(kotlin.math.abs(m.change)), fontWeight = FontWeight.SemiBold,
                                color = if (m.change > 0) MoneyColors.expense() else MoneyColors.income())
                        }
                    }
                }
            }
            if (tab == 2 && s.personFilter != null) item {
                Text("Showing expenses spent by " + (s.personNames[s.personFilter] ?: "nobody set") + ". Net worth and income need Everyone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (tab == 2 && s.personFilter == null) item {
                Section("Net worth") {
                    val last = s.worth.lastOrNull()
                    if (last != null) {
                        Text(d.money(last.net), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Assets ${d.money(last.assets, compact = true)} · Owed ${d.money(last.liabilities, compact = true)} · Locked ${d.money(last.locked, compact = true)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        WorthLine(s.worth)
                        Text("Solid: net worth · dashed: without locked savings", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            s.trend?.let { t -> if (tab == 1 && s.personFilter == null) item { TrendSection(t) } }
            s.year?.takeIf { it.averageMonthlyExpense > 0 && tab == 0 }?.let { y -> item {
                Section("Months in this range") {
                    Text("Average spending " + d.money(y.averageMonthlyExpense / 100 * 100) + " a month")
                    y.bestMonth?.let { Text("Best month: " + d.month(it.period.start) + " · saved " + d.money(it.net), style = MaterialTheme.typography.bodyMedium) }
                    y.worstMonth?.takeIf { it != y.bestMonth }?.let {
                        Text("Hardest month: " + d.month(it.period.start) + " · " + (if (it.net < 0) "overspent " + d.money(-it.net) else "saved " + d.money(it.net)),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } }
            if (tab == 1 && features[app.khutru.settings.Feature.TAGS] && tagTotals.any { it.spent > 0 || it.received > 0 }) item {
                Section("Tags") {
                    tagTotals.filter { it.spent > 0 || it.received > 0 }.forEach { t ->
                        CheckRow("#" + t.name, "${t.count} ${if (t.count == 1) "entry" else "entries"}", d.money(t.spent)) { onOpenTag(t.tagId) }
                    }
                }
            }
            if (tab == 1 && features[app.khutru.settings.Feature.CHARGES] && (s.charges.isNotEmpty() || s.chargesYear.isNotEmpty())) item {
                Section("Bank charges") {
                    if (s.charges.isEmpty()) Text("None in this range.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.charges.forEach { sl -> Row { Text(sl.name, Modifier.weight(1f)); Text(d.money(sl.amount)) } }
                    if (s.charges.size > 1) Row { Text("Total", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(d.money(s.charges.sumOf { it.amount }), fontWeight = FontWeight.SemiBold) }
                    if (s.chargesYear.isNotEmpty()) {
                        Text("This fiscal year: " + s.chargesYear.joinToString(" · ") { it.name.removeSuffix("s").removeSuffix(" charge") + " " + d.money(it.amount) } +
                            " · total " + d.money(s.chargesYear.sumOf { it.amount }),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (tab == 2 && s.byAccount.size > 1) item {
                Section("Paid from") {
                    s.byAccount.forEachIndexed { i, a ->
                        Column(Modifier.padding(vertical = 3.dp)) {
                            Row { Text(a.name, Modifier.weight(1f), maxLines = 1); Text(d.money(a.amount) + "  " + d.percent(a.share)) }
                            ShareBar(a.share.toFloat(), ChartPalette[i % ChartPalette.size])
                        }
                    }
                }
            }
            if (tab == 3 && s.byWeekday.any { it.total > 0 }) item {
                Section("By day of the week") {
                    WeekdayBars(s.byWeekday)
                    s.byWeekday.maxByOrNull { it.average }?.let { top ->
                        Text("You spend most on ${top.day.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)}s: " +
                            "${d.money(top.average / 100 * 100)} on an average one.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (tab == 0 && s.largest.isNotEmpty()) item {
                Section("Largest expenses") {
                    s.largest.forEach { e -> CheckRow(e.title.ifBlank { "No title" }, d.date(e.date), d.money(e.amount)) { onOpenTxn(e.id) } }
                }
            }
            if (tab == 3 && range.days <= 400) item { Section("Daily spending") { SpendHeatmap(range.start, range.endInclusive, s.daily) } }
            if (tab == 2 && features[app.khutru.settings.Feature.SPENT_BY] && s.byPerson.isNotEmpty()) item {
                Section("Spent by") {
                    val max = s.byPerson.first().amount.coerceAtLeast(1)
                    Text("Tap a person for their own report.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.byPerson.forEach { p ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = p.personId != null) { p.personId?.let { onOpenFocus("person", it) } }.padding(vertical = 4.dp)) {
                            Row {
                                Text(p.personId?.let { s.personNames[it] ?: "Removed person" } ?: "Not set", Modifier.weight(1f), maxLines = 1)
                                Text(d.money(p.amount))
                            }
                            ShareBar(p.amount.toFloat() / max, MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
            if (tab == 1 && s.payees.isNotEmpty()) item {
                Section("Top titles") {
                    val max = s.payees.first().amount.coerceAtLeast(1)
                    s.payees.forEach { p ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Row { Text(p.name, Modifier.weight(1f), maxLines = 1); Text(d.money(p.amount)) }
                            ShareBar(p.amount.toFloat() / max, MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            s.quality?.let { q ->
                if (tab == 0 && (q.uncategorised.isNotEmpty() || q.possibleDuplicates.isNotEmpty() || q.skippedOtherCurrency > 0)) item {
                    Section("Data check") {
                        if (q.uncategorised.isNotEmpty()) {
                            Text("${q.uncategorised.size} without a category", fontWeight = FontWeight.SemiBold)
                            q.uncategorised.take(5).forEach { e -> CheckRow(e.title.ifBlank { "No title" }, d.date(e.date), d.money(e.amount)) { onOpenTxn(e.id) } }
                        }
                        if (q.possibleDuplicates.isNotEmpty()) {
                            Text("${q.possibleDuplicates.size} possible duplicates (same amount, account and day)", fontWeight = FontWeight.SemiBold)
                            q.possibleDuplicates.take(5).forEach { p ->
                                CheckRow(p.a.title.ifBlank { "No title" } + " ×2", d.date(p.a.date), d.money(p.a.amount)) { onOpenTxn(p.b.id) }
                            }
                        }
                        if (q.skippedOtherCurrency > 0) Text("${q.skippedOtherCurrency} entries in other currencies are not included")
                        Text("Tap an entry to fix it. Export \"Data check\" for the full list.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (exporting) ExportDialog(exportTables(s, d), onDismiss = { exporting = false })
    pick?.let { which ->
        KDatePickerDialog(if (which == "from") custom.first else custom.second, onDismiss = { pick = null }) { date ->
            vm.custom.value = if (which == "from") date to custom.second else custom.first to date
            pick = null
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SummarySection(s: ReportsState) {
    val d = LocalDisplay.current
    Section("Summary") {
        Row {
            Metric("Income", d.money(s.totals.income, compact = true), MoneyColors.income(), Modifier.weight(1f))
            Metric("Expense", d.money(s.totals.expense, compact = true), MoneyColors.expense(), Modifier.weight(1f))
            Metric("Net", d.money(s.totals.net, compact = true), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
        s.totals.savingsRate?.let { Text("Saved ${d.percent(it)} of income", style = MaterialTheme.typography.bodyMedium) }
        val so = s.toDateDays?.let { "first $it days" } ?: "period"
        Text("Spending vs the previous $so: " + change(d, s.totals.expense, s.previous.expense) +
            (if (s.lastYear.expense > 0) " · vs a year ago: " + change(d, s.totals.expense, s.lastYear.expense) else ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.totals.adjustments != 0L) Text("Balance corrections: " + d.money(s.totals.adjustments) + " (not counted as income or expense)",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun change(d: app.khutru.ui.components.Display, now: Long, before: Long): String = when {
    before == 0L && now == 0L -> "no change"
    before == 0L -> "nothing before"
    else -> d.percent((now - before).toDouble() / before, signed = true)
}

@Composable
private fun Metric(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CategorySection(s: ReportsState, onDrill: (String?, String) -> Unit, onUp: () -> Unit, onTrend: (String) -> Unit) {
    val d = LocalDisplay.current
    Section(if (s.drillName != null) "Spending: ${s.drillName}" else "Spending by category") {
        if (s.drillName != null) Row {
            TextButton(onClick = onUp) { Text("‹ All categories") }
            s.drillParent?.let { id -> TextButton(onClick = { onTrend(id) }) { Text("12-month report ›") } }
        }
        if (s.expenseSlices.isEmpty()) { Text("No expenses in this period."); return@Section }
        val shown = s.expenseSlices.take(ChartPalette.size - 1)
        val rest = s.expenseSlices.drop(ChartPalette.size - 1).sumOf { it.amount }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Donut(shown.map { it.amount } + listOfNotNull(rest.takeIf { it > 0 }))
            Spacer(Modifier.width(16.dp))
            Column {
                Text("Total", style = MaterialTheme.typography.labelMedium)
                Text(d.money(s.expenseSlices.sumOf { it.amount }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        shown.forEachIndexed { i, sl ->
            Row(Modifier.fillMaxWidth().clickable(enabled = s.drillParent == null && sl.categoryId != null) { onDrill(sl.categoryId, sl.name) }
                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(ChartPalette[i % ChartPalette.size]); Spacer(Modifier.width(8.dp))
                Text(sl.name, Modifier.weight(1f), maxLines = 1)
                Text(d.percent(sl.share), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(d.money(sl.amount))
            }
        }
        if (rest > 0) Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(ChartPalette.last()); Spacer(Modifier.width(8.dp)); Text("Other", Modifier.weight(1f)); Text(d.money(rest))
        }
        if (s.drillParent == null) Text("Tap a category to see its subcategories.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ExportDialog(tables: List<ReportTable>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export report") },
        text = {
            Column {
                tables.forEachIndexed { i, t ->
                    Row(Modifier.fillMaxWidth().selectable(selected == i, role = Role.RadioButton) { selected = i }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected == i, null); Text("${t.title} (${t.rows.size} rows)")
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { f ->
                        OutlinedButton(onClick = {
                            scope.launch {
                                try { Exporter.share(context, tables[selected], f); onDismiss() }
                                catch (e: Exception) { error = "Export failed: ${e.message}" }
                            }
                        }) { Text(f.label) }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}


/** A category's spending now and in the comparison period. */
data class Mover(val categoryId: String?, val name: String, val now: Long, val before: Long) { val change: Long get() = now - before }

@Composable
private fun CheckRow(title: String, date: String, amount: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1)
            Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(amount)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Each top category's monthly spending as small bars on one shared scale, with its monthly average. */
@Composable
private fun TrendSection(t: app.khutru.core.report.Trend) {
    val d = LocalDisplay.current
    Section("Category trend") {
        Text(d.month(t.periods.first().start) + " – " + d.month(t.periods.last().start) + " · bars are months, oldest first",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val max = t.series.maxOf { it.values.maxOrNull() ?: 0 }.coerceAtLeast(1)
        val bar = MaterialTheme.colorScheme.primary
        val last = MaterialTheme.colorScheme.tertiary
        t.series.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.name, maxLines = 1)
                    Text("avg " + d.money(s.average / 100 * 100, compact = true) + " · last " + d.money(s.values.last() / 100 * 100, compact = true),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.foundation.Canvas(Modifier.width(120.dp).height(32.dp)) {
                    val n = s.values.size; val gap = 3.dp.toPx(); val w = (size.width - gap * (n - 1)) / n
                    s.values.forEachIndexed { i, v ->
                        val h = size.height * v / max
                        drawRect(if (i == n - 1) last else bar, androidx.compose.ui.geometry.Offset(i * (w + gap), size.height - h),
                            androidx.compose.ui.geometry.Size(w, h))
                    }
                }
            }
        }
    }
}

/** Average spend per weekday as bars, Sunday first. */
@Composable
private fun WeekdayBars(days: List<app.khutru.core.report.WeekdaySpend>) {
    val color = MoneyColors.expense()
    val max = days.maxOf { it.average }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { w ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height((96f * w.average / max).dp.coerceAtLeast(2.dp))
                    .background(color.copy(alpha = if (w.average == max) 1f else 0.55f), androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
                Text(w.day.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH).take(2), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
