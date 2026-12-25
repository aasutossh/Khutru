package app.khutru.ui.reports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Spacer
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
import app.khutru.data.db.TagSummary
import app.khutru.data.db.TxnType
import app.khutru.ui.txn.NOT_SET
import androidx.compose.foundation.layout.size
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.Display
import app.khutru.ui.components.DonutSlice
import app.khutru.ui.components.KCard
import app.khutru.ui.components.cardRow
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LabeledDonut
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

enum class RangeChoice(private val en: String) {
    THIS_MONTH("This month"), LAST_MONTH("Last month"), LAST_12("Last 12 months"),
    THIS_FY("This fiscal year"), LAST_FY("Last fiscal year"), ALL_TIME("All time"), CUSTOM("Custom");

    /** Shown in the app's language; the English is the key. */
    val label: String get() = t(en)
}

/**
 * A name the report engine made up (Uncategorised, Other, Saved, From savings, "X (general)") in the app's language;
 * a category's own name stays as the family wrote it.
 */
internal fun engineName(key: String?, name: String): String = when {
    // The money-flow "Saved" block is money kept, not "saved" as in stored.
    (key == null || key.startsWith("\u0000")) && name == "Saved" -> app.khutru.ui.i18n.tOf("Saved · money", name)
    key == null || key.startsWith("\u0000") -> t(name)
    name.endsWith(" (general)") -> t("{0} (general)", name.removeSuffix(" (general)"))
    else -> name
}

data class ReportsState(
    val ready: Boolean = false,
    val range: DateRange? = null,
    val bucket: PeriodType = PeriodType.MONTH,
    /** "All time": no earlier period to compare with. */
    val allTime: Boolean = false,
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
    /** Categories that have subcategories: tapping one shows its parts; any other opens its entries. */
    val withChildren: Set<String> = emptySet(),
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
    val filter: app.khutru.ui.txn.ActivityFilter = app.khutru.ui.txn.ActivityFilter(),
    /** Money lent and borrowed in the range (loan transfers), and bills due in it; null while filters are on. */
    val owed: Owed? = null,
    /** Money in minus out, added up day by day through the range (to today while it runs). */
    val cashFlow: List<Pair<LocalDate, Long>> = emptyList(),
    /** History tab: the current period and those before it, oldest first; empty while the tab is not showing. */
    val history: List<FlowBucket> = emptyList(),
)

/** History tab: [count] periods of [type] (week, month or fiscal year) back from today. */
data class HistoryCycle(val type: PeriodType = PeriodType.MONTH, val count: Int = 8, val on: Boolean = false) {
    companion object { const val MIN = 3; const val MAX = 24 }
}

data class CountedSum(val amount: Long, val count: Int)
data class Owed(val lent: CountedSum, val borrowed: CountedSum, val upcoming: CountedSum, val overdue: CountedSum) {
    val any: Boolean get() = lent.count + borrowed.count + upcoming.count + overdue.count > 0
}

class ReportsViewModel(private val c: AppContainer) : ViewModel() {
    private val born = System.nanoTime()
    private val zone = ZoneId.systemDefault()
    val choice = MutableStateFlow(RangeChoice.THIS_MONTH)
    val custom = MutableStateFlow(LocalDate.now(zone).minusDays(29) to LocalDate.now(zone))
    private val drill = MutableStateFlow<Pair<String, String>?>(null)
    val personFilter = MutableStateFlow<String?>(null)

    private data class Inputs(val choice: RangeChoice, val custom: Pair<LocalDate, LocalDate>, val drill: Pair<String, String>?,
        val people: List<app.khutru.data.db.PersonEntity>, val person: String?,
        val filter: app.khutru.ui.txn.ActivityFilter = app.khutru.ui.txn.ActivityFilter(),
        val tagged: Set<String> = emptySet(), val withReceipt: Set<String> = emptySet(),
        val history: HistoryCycle = HistoryCycle(),
        /** The first entry's day, for "All time". */
        val earliest: LocalDate? = null)

    /** The History tab's cycle; [HistoryCycle.on] while the tab shows, so its older entries are read only then. */
    val history = MutableStateFlow(HistoryCycle())

    /** Filters on every report (Sort and filter, less the sort); spent by is [personFilter]. */
    val filter = MutableStateFlow(app.khutru.ui.txn.ActivityFilter())
    val choices: StateFlow<app.khutru.ui.txn.FilterChoices> = combine(c.categories.categories, c.accounts.accounts, c.people.spenders, c.tags.tags) { cs, a, p, t ->
        app.khutru.ui.txn.FilterChoices(cs.associateBy { it.id }, a.filter { !it.archived }, p, t)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), app.khutru.ui.txn.FilterChoices(emptyMap(), emptyList(), emptyList(), emptyList()))
    fun clearFilters() { filter.value = app.khutru.ui.txn.ActivityFilter(); personFilter.value = null }

    /** The first entry's day: where "All time" starts. */
    private val earliest = c.db.txns().firstDate().map { ms -> ms?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } }.distinctUntilChanged()

    private fun rangeFor(ch: RangeChoice, custom: Pair<LocalDate, LocalDate>, p: PeriodCalculator, today: LocalDate, earliest: LocalDate? = null): DateRange = when (ch) {
        RangeChoice.ALL_TIME -> DateRange(minOf(earliest ?: today, today), today)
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

    private val inputs = combine(
        combine(choice, custom, drill, c.people.spenders, personFilter) { a, b, d, p, f -> Inputs(a, b, d, p, f) },
        filter, app.khutru.ui.txn.filterLookups(c, filter), history, earliest,
    ) { inp, f, look, h, first -> inp.copy(filter = f, tagged = look.first, withReceipt = look.second, history = h, earliest = first) }

    /**
     * Reports read only the entries they can show: the range, the period before it, the same period last year and
     * the 12-month charts. Older history enters as each account's balance before that window (summed in SQL), so a
     * long history does not slow the screen down.
     */
    private fun windowStart(inp: Inputs, disp: app.khutru.settings.DisplaySettings): LocalDate {
        val today = LocalDate.now(zone)
        val p = PeriodCalculator(disp.calendar)
        val range = rangeFor(inp.choice, inp.custom, p, today, inp.earliest)
        return listOfNotNull(range.start.minusDays(range.days.toLong() + 1), range.start.minusYears(1).minusDays(35),
            today.withDayOfMonth(1).minusMonths(13), inp.history.takeIf { it.on }?.let { historyStart(it, p, today) }).min()
    }

    private fun historyStart(h: HistoryCycle, p: PeriodCalculator, today: LocalDate): LocalDate {
        var x = p.periodContaining(today, h.type)
        repeat(h.count - 1) { x = p.previous(x) }
        return x.start
    }

    fun setHistory(h: HistoryCycle) { history.value = h.copy(count = h.count.coerceIn(HistoryCycle.MIN, HistoryCycle.MAX)) }

    private class Window(val from: LocalDate, val txns: List<app.khutru.data.db.TxnWithLines>, val before: Map<String, Long>,
        val loans: List<app.khutru.data.db.LoanEntity>, val due: List<app.khutru.data.db.TxnWithLines>)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val window = combine(inputs, c.settings.display) { inp, disp -> windowStart(inp, disp) }
        .distinctUntilChanged()
        .flatMapLatest { from ->
            val ms = from.atStartOfDay(zone).toInstant().toEpochMilli()
            combine(c.db.txns().observePostedFrom(ms), c.db.accounts().observeBalancesBefore(ms),
                c.db.loans().observeAll(), c.db.txns().observeDue()) { t, b, l, due ->
                Window(from, t, b.associate { it.accountId to it.balance }, l, due)
            }
        }

    /** Tags with entries in the range (trips, events), most spent first. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val tags: StateFlow<List<app.khutru.data.db.TagSummary>> = combine(inputs, c.settings.display) { inp, disp ->
        rangeFor(inp.choice, inp.custom, PeriodCalculator(disp.calendar), LocalDate.now(zone), inp.earliest)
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
        val byPerson = when (val f = inp.person) {
            null -> allTxns
            app.khutru.ui.txn.NOT_SET -> allTxns.filter { it.txn.type == app.khutru.data.db.TxnType.EXPENSE && it.txn.spentBy == null }
            else -> allTxns.filter { it.txn.spentBy == f }
        }
        // The other filters: an entry stays when it matches, and with a category filter only its matching lines (and
        // their sum) stay, so a split bill adds just its Groceries part to every report.
        val af = inp.filter
        val txns = if (af.count == 0) byPerson else {
            val catSet = app.khutru.ui.txn.ActivityFilter.categorySet(af.categories, cats)
            val known = cats.mapTo(HashSet()) { it.id }
            byPerson.mapNotNull { t ->
                val part = app.khutru.ui.txn.ActivityFilter.counted(t, af, catSet, known, inp.tagged, inp.withReceipt) ?: return@mapNotNull null
                if (af.categories.isEmpty() || part == t.txn.amount) t
                else t.copy(txn = t.txn.copy(amount = part), lines = t.lines.filter { l ->
                    !l.deleted && ((catSet != null && l.categoryId in catSet) ||
                        (app.khutru.ui.txn.NOT_SET in af.categories && (l.categoryId == null || l.categoryId !in known)))
                })
            }
        }
        val ledger = Ledger(accs.map(LedgerMapper::account), cats.map(LedgerMapper::category), txns.map { LedgerMapper.entry(it, zone) }, disp.homeCurrency)
        val periods = PeriodCalculator(disp.calendar)
        val r = Reports(ledger, periods)
        val today = LocalDate.now(zone)
        val range = rangeFor(inp.choice, inp.custom, periods, today, inp.earliest)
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
        // All time has no earlier period: no "biggest changes" and no year-ago comparison (each a pass over everything).
        val allTime = inp.choice == RangeChoice.ALL_TIME
        val before = if (allTime) emptyMap() else r.categoryBreakdown(prevRange, income = false, parentId = null).associateBy { it.categoryId }
        val now = if (allTime) emptyMap() else r.categoryBreakdown(nowRange, income = false, parentId = null).associateBy { it.categoryId }
        val movers = (before.keys + now.keys).map { k -> Mover(k, (now[k] ?: before[k])!!.name, now[k]?.amount ?: 0, before[k]?.amount ?: 0) }
            .filter { kotlin.math.abs(it.change) >= 50_00 && it.name != "Other" }.sortedByDescending { kotlin.math.abs(it.change) }.take(5)
        val monthNow = periods.periodContaining(range.endInclusive, PeriodType.MONTH)
        var trendStart = monthNow; repeat(5) { trendStart = periods.previous(trendStart) }
        val trendRange = if (range.days >= 150) range else DateRange(trendStart.start, minOf(range.endInclusive, today))
        val summary = app.khutru.perf("rp summary") { r.yearSummary(range) }
        val feesParent = cats.firstOrNull { it.parentId == null && it.name.equals("Fees & Charges", true) && !it.deleted }?.id
        val chargeNames = app.khutru.data.CHARGE_NAMES.values.map { it.lowercase() }.toSet()
        fun chargesIn(rg: DateRange) = feesParent?.let { id -> r.categoryBreakdown(rg, income = false, parentId = id).filter { it.name.lowercase() in chargeNames && it.amount > 0 } }.orEmpty()
        val worthRange = if (range.days < 90) DateRange(periods.resolve(RangePreset.THIS_MONTH, today).start.minusMonths(11), range.endInclusive) else range
        fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        fun inRange(ms: Long) = day(ms).let { !it.isBefore(range.start) && !it.isAfter(range.endInclusive) }
        // Lent and borrowed are loan transfers, so they show for the whole household only (filters would drop them).
        val owed = if (af.count > 0 || inp.person != null) null else {
            val loans = win.loans.associateBy { it.id }
            var lent = CountedSum(0, 0); var borrowed = CountedSum(0, 0)
            allTxns.forEach { t ->
                val x = t.txn
                val loan = x.loanId?.let(loans::get) ?: return@forEach
                if (x.type != app.khutru.data.db.TxnType.TRANSFER || !inRange(x.date)) return@forEach
                if (loan.direction == "LENT" && x.toAccountId == loan.accountId) lent = CountedSum(lent.amount + x.amount, lent.count + 1)
                if (loan.direction != "LENT" && x.accountId == loan.accountId) borrowed = CountedSum(borrowed.amount + x.amount, borrowed.count + 1)
            }
            // Bills not paid yet: those dated before today are overdue.
            val bills = win.due.map { it.txn }.filter { it.type != app.khutru.data.db.TxnType.INCOME && inRange(it.date) }
            val (late, coming) = bills.partition { day(it.date).isBefore(today) }
            Owed(lent, borrowed, CountedSum(coming.sumOf { it.amount }, coming.size), CountedSum(late.sumOf { it.amount }, late.size))
        }
        ReportsState(
            owed = owed,
            cashFlow = app.khutru.perf("rp runningNet") { r.runningNet(range, until = today) },
            history = if (inp.history.on) r.periodHistory(inp.history.type, today, inp.history.count, from = win.from) else emptyList(),
            ready = true, range = range, bucket = bucket, allTime = allTime,
            totals = r.totals(range), previous = if (allTime) FlowTotals(0, 0, 0) else r.totals(prevRange),
            lastYear = if (allTime) FlowTotals(0, 0, 0) else r.totals(toDate(periods.samePeriodLastYear(range))),
            toDateDays = elapsed, movers = movers,
            trend = app.khutru.perf("rp trend") { r.categoryTrend(trendRange, PeriodType.MONTH, topN = 5) }.takeIf { it.periods.size >= 2 && it.series.isNotEmpty() },
            largest = summary.largestExpenses, year = summary.takeIf { range.days >= 85 },
            charges = chargesIn(range),
            byAccount = app.khutru.perf("rp byAccount") { r.spendByAccount(range) }, byWeekday = r.spendByWeekday(range).takeIf { range.days >= 14 }.orEmpty(),
            chargesYear = if (inp.choice == RangeChoice.THIS_FY) emptyList() else chargesIn(periods.resolve(RangePreset.THIS_FISCAL_YEAR, today)),
            flow = app.khutru.perf("rp flow") { r.incomeExpense(range, bucket) },
            expenseSlices = r.categoryBreakdown(range, income = false, parentId = inp.drill?.first),
            incomeSlices = r.categoryBreakdown(range, income = true, parentId = inp.drill?.first),
            drillParent = inp.drill?.first, drillName = inp.drill?.second,
            withChildren = cats.filter { !it.deleted }.mapNotNullTo(HashSet()) { it.parentId },
            worth = app.khutru.perf("rp worth") { r.netWorth(worthRange, PeriodType.MONTH) },
            daily = app.khutru.perf("rp daily") { r.dailySpend(range) },
            payees = app.khutru.perf("rp payees") { r.topPayees(range, 10) },
            quality = app.khutru.perf("rp quality") { r.dataQuality(range) },
            cashbook = app.khutru.perf("rp cashbook") { r.cashbook(null, range) },
            accountNames = accs.associate { it.id to it.name },
            currency = disp.homeCurrency,
            people = inp.people, personFilter = inp.person, filter = af,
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
    val tb = TableBuilder(d, Currencies.find(s.currency) ?: Currencies.NPR, range)
    return listOfNotNull(
        tb.incomeExpense(s.flow),
        tb.categories(if (s.drillName != null) t("Expenses: {0}", s.drillName) else t("Expenses by category"), s.expenseSlices),
        tb.categories(t("Income by category"), s.incomeSlices),
        s.cashbook?.let { tb.cashbook(t("Cashbook (all accounts)"), it, s.accountNames) },
        tb.netWorth(s.worth),
        tb.payees(s.payees),
        s.byPerson.takeIf { it.isNotEmpty() }?.let { tb.spentBy(it, s.personNames) },
        tb.daily(s.daily),
        s.quality?.let { tb.quality(it) },
    )
}

/** What the report screen can open. */
internal class ReportActions(
    val onOpenTxn: (String) -> Unit,
    val onOpenTag: (String) -> Unit,
    val onOpenYear: () -> Unit,
    val onOpenFocus: (kind: String, id: String) -> Unit,
    val onDrill: (String?, String) -> Unit,
    val onDrillUp: () -> Unit,
    /** Opens the entries behind a figure (a ready route, see [entriesRoute]). */
    val onOpenEntries: (String) -> Unit,
)

/** A rounded button showing the current choice with ▾; tapping it lists the [options]. */
@Composable
internal fun DropPill(label: String, description: String, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.FilledTonalButton(onClick = { open = true }, contentPadding = PaddingValues(start = 16.dp, end = 10.dp),
            modifier = Modifier.semantics { contentDescription = "$description: $label" }) {
            Text(label, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            options.forEachIndexed { i, o ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(i) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(contentPadding: PaddingValues, onOpenTxn: (String) -> Unit = {}, onOpenTag: (String) -> Unit = {}, onOpenYear: () -> Unit = {},
                  onOpenFocus: (kind: String, id: String) -> Unit = { _, _ -> },
                  onOpenEntries: (String) -> Unit = {},
                  vm: ReportsViewModel = viewModel(factory = ReportsViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val tagTotals by vm.tags.collectAsStateWithLifecycle()
    val features = LocalFeatures.current
    val choice by vm.choice.collectAsStateWithLifecycle()
    val custom by vm.custom.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var exporting by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val cycle by vm.history.collectAsStateWithLifecycle()
    val choices by vm.choices.collectAsStateWithLifecycle()
    var filtering by remember { mutableStateOf(false) }
    val filterCount = app.khutru.ui.txn.toolCount(s.filter, s.personFilter, app.khutru.ui.txn.EntrySort.NEWEST)
    // A figure's entries open with the same filters on (shown there as chips).
    val filterArg = s.filter.encode().takeIf { it.isNotEmpty() }?.let { "&f=" + android.net.Uri.encode(it) } ?: ""
    val act = ReportActions(onOpenTxn, onOpenTag, onOpenYear, onOpenFocus, vm::drillInto, vm::drillUp) { onOpenEntries(it + filterArg) }
    val showPeople = s.people.isNotEmpty() && features[Feature.SPENT_BY]
    val tags = if (features[Feature.TAGS]) tagTotals.filter { it.spent > 0 || it.received > 0 } else emptyList()
    val showCharges = features[Feature.CHARGES] && (s.charges.isNotEmpty() || s.chargesYear.isNotEmpty())

    KPage(
        title = t("Reports"),
        actions = { IconButton(onClick = { exporting = true }, enabled = s.ready) { Icon(Icons.Filled.IosShare, t("Export")) } },
        contentPadding = contentPadding,
    ) {
        // One compact row: the period drop-down and the Filter button (type, categories, accounts, tags, amount, spent
        // by, more); the filters that are on as chips under it, then the dates.
        item(key = "filters") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // History picks its own periods, so the period choice hides there.
                    if (tab != HISTORY_TAB) DropPill(choice.label, t("Period"), RangeChoice.entries.map { it.label }) { i -> vm.choice.value = RangeChoice.entries[i] }
                    else DropPill(cycle.type.cycleName(), t("Each period is"), HISTORY_TYPES.map { it.cycleName() }) { i -> vm.setHistory(cycle.copy(type = HISTORY_TYPES[i])) }
                    androidx.compose.material3.FilterChip(filterCount > 0, { filtering = true },
                        label = { Text(if (filterCount > 0) t("Filter · {0}", filterCount) else t("Filter")) },
                        leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.FilterList, null, Modifier.size(18.dp)) })
                }
                if (tab == HISTORY_TAB) Unit
                else if (choice == RangeChoice.CUSTOM) Row {
                    TextButton(onClick = { pick = "from" }) { Text(t("From {0}", d.date(custom.first))) }
                    TextButton(onClick = { pick = "to" }) { Text(t("To {0}", d.date(custom.second))) }
                } else s.range?.let {
                    Text(d.date(it.start) + " – " + d.date(it.endInclusive), Modifier.padding(start = 4.dp, top = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (filterCount > 0) item(key = "filter-chips") {
            app.khutru.ui.txn.ActiveFilterChips(s.filter, s.personFilter, app.khutru.ui.txn.EntrySort.NEWEST, choices, onOpen = { filtering = true },
                onFilter = { vm.filter.value = it }, onPerson = { vm.personFilter.value = it }, onSort = {}, onClear = vm::clearFilters)
        }
        val range = s.range
        if (!s.ready || range == null) return@KPage

        // Tabs instead of one long scroll: the overview, past periods, what the money went on, who and which account,
        // and patterns. History sits second and the names stay short, so a phone shows it without scrolling the row.
        stickyHeader(key = "tabs") {
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.padding(bottom = 6.dp)) {
                listOf("Overview", "History", "Categories", "People", "Patterns").forEachIndexed { i, name ->
                    Tab(tab == i, { tab = i }, text = { Text(t(name)) })
                }
            }
        }
        when (tab) {
            0 -> overviewTab(s, act)
            HISTORY_TAB -> historyTab(s, cycle, vm::setHistory, act)
            2 -> categoriesTab(s, act, tags, showCharges)
            3 -> peopleTab(s, act, showPeople)
            else -> patternsTab(s, range, act)
        }
    }
    // History reads older entries only while it shows.
    LaunchedEffect(tab) { vm.setHistory(vm.history.value.copy(on = tab == HISTORY_TAB)) }

    if (exporting) ExportDialog(exportTables(s, d), onDismiss = { exporting = false })
    if (filtering) app.khutru.ui.txn.EntryFilterSheet(s.filter, s.personFilter, app.khutru.ui.txn.EntrySort.NEWEST, choices,
        onDismiss = { filtering = false }, onFilter = { vm.filter.value = it }, onPerson = { vm.personFilter.value = it }, onSort = {},
        onClear = vm::clearFilters, showSort = false, showPerson = showPeople, title = t("Filter reports"))
    pick?.let { which ->
        KDatePickerDialog(if (which == "from") custom.first else custom.second, onDismiss = { pick = null }) { date ->
            vm.custom.value = if (which == "from") date to custom.second else custom.first to date
            pick = null
        }
    }
}

/** Overview: the totals, money in and out over time, the biggest expenses, and anything that needs fixing. */
private fun LazyListScope.overviewTab(s: ReportsState, act: ReportActions) {
    item(key = "summary") { SummaryCard(s, act) }
    if (s.flow.any { it.income != 0L || it.expense != 0L }) item(key = "flow") {
        val d = LocalDisplay.current
        val byWeek = s.bucket == PeriodType.WEEK || s.bucket == PeriodType.DAY
        val byYear = s.bucket == PeriodType.YEAR || s.bucket == PeriodType.FISCAL_YEAR
        KCard {
            KCardTitle(t("Money in and out"), if (byWeek) t("By week") else if (byYear) t("By year") else t("By month"))
            IncomeExpenseBars(s.flow, s.flow.map { b -> if (byWeek) d.shortDate(b.period.start) else if (byYear) d.year(b.period.start) else d.month(b.period.start).take(3) }) { i, income ->
                val b = s.flow[i]
                val period = if (byWeek || byYear) d.range(b.period.start, b.period.endInclusive) else d.month(b.period.start)
                act.onOpenEntries(entriesRoute(if (income) t("Income · {0}", period) else t("Spent · {0}", period), b.period.range,
                    if (income) TxnType.INCOME else TxnType.EXPENSE, person = s.personFilter))
            }
            s.year?.takeIf { it.averageMonthlyExpense > 0 }?.let { y ->
                KDivider()
                Text(t("Average spending {0} a month", d.money(y.averageMonthlyExpense / 100 * 100)), style = MaterialTheme.typography.bodyMedium)
                y.bestMonth?.let { ChartCaption(t("Best month: {0} · saved {1}", d.month(it.period.start), d.money(it.net))) }
                y.worstMonth?.takeIf { it != y.bestMonth }?.let {
                    ChartCaption(if (it.net < 0) t("Hardest month: {0} · overspent {1}", d.month(it.period.start), d.money(-it.net))
                        else t("Hardest month: {0} · saved {1}", d.month(it.period.start), d.money(it.net)))
                }
            }
        }
    }
    // Cash flow: in minus out, added up day by day; a tap lists that day's entries.
    if (s.cashFlow.size >= 2 && s.cashFlow.any { it.second != 0L }) item(key = "cash-flow") {
        val d = LocalDisplay.current
        KCard {
            KCardTitle(t("Cash flow"), t("Money in minus out, added up day by day"))
            BalanceLine(s.cashFlow.map { it.first }, s.cashFlow.map { it.second }, d.home, onTap = { i ->
                val day = s.cashFlow[i].first
                act.onOpenEntries(entriesRoute(d.date(day), DateRange(day, day), person = s.personFilter))
            })
            ChartCaption(t("At the end: {0}", d.money(s.cashFlow.last().second)))
        }
    }
    if (s.largest.isNotEmpty()) item(key = "largest") {
        val d = LocalDisplay.current
        KCard {
            KCardTitle(t("Largest expenses"))
            s.largest.forEach { e -> CheckRow(e.title.ifBlank { t("No title") }, d.date(e.date), d.money(e.amount)) { act.onOpenTxn(e.id) } }
        }
    }
    s.quality?.let { q ->
        if (q.uncategorised.isNotEmpty() || q.possibleDuplicates.isNotEmpty() || q.skippedOtherCurrency > 0) item(key = "quality") {
            val d = LocalDisplay.current
            val summary = listOfNotNull(
                q.uncategorised.size.takeIf { it > 0 }?.let { t("{0} without a category", it) },
                q.possibleDuplicates.size.takeIf { it > 0 }?.let { tCount(it, "{0} possible duplicate", "{0} possible duplicates") },
                q.skippedOtherCurrency.takeIf { it > 0 }?.let { t("{0} in other currencies", it) },
            ).joinToString(" · ")
            KMoreOptions(title = t("Data check"), summary = summary) {
                if (q.uncategorised.isNotEmpty()) {
                    Text(t("{0} without a category", q.uncategorised.size), fontWeight = FontWeight.SemiBold)
                    q.uncategorised.take(5).forEach { e -> CheckRow(e.title.ifBlank { t("No title") }, d.date(e.date), d.money(e.amount)) { act.onOpenTxn(e.id) } }
                }
                if (q.possibleDuplicates.isNotEmpty()) {
                    Text(tCount(q.possibleDuplicates.size, "{0} possible duplicate (same amount, account and day)",
                        "{0} possible duplicates (same amount, account and day)"), fontWeight = FontWeight.SemiBold)
                    q.possibleDuplicates.take(5).forEach { p ->
                        CheckRow(p.a.title.ifBlank { t("No title") } + " ×2", d.date(p.a.date), d.money(p.a.amount)) { act.onOpenTxn(p.b.id) }
                    }
                }
                if (q.skippedOtherCurrency > 0) Text(tCount(q.skippedOtherCurrency, "{0} entry in another currency is not included",
                    "{0} entries in other currencies are not included"))
                ChartCaption(t("Export \"Data check\" for the full list."))
            }
        }
    }
    item(key = "year") {
        KCard {
            KNavRow(t("Year in review"), t("This fiscal year"), onClick = act.onOpenYear)
        }
    }
}

/** Categories: the share chart first, then what changed; the rest folded under "More breakdowns". */
private fun LazyListScope.categoriesTab(s: ReportsState, act: ReportActions, tags: List<TagSummary>, showCharges: Boolean) {
    item(key = "categories") { CategoryCard(s, act) }
    if (s.movers.isNotEmpty() && s.drillParent == null) item(key = "movers") {
        val d = LocalDisplay.current
        KCard {
            KCardTitle(t("Biggest changes"), s.toDateDays?.let { t("First {0} days vs the previous period", it) } ?: t("Vs the previous period"))
            s.movers.forEach { m ->
                Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 48.dp).clickable(enabled = m.categoryId != null) { m.categoryId?.let { act.onOpenFocus("category", it) } }
                    .padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(engineName(m.categoryId, m.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ChartCaption(d.money(m.before) + " → " + d.money(m.now))
                    }
                    Text(if (m.change > 0) t("▲ up {0}", d.money(m.change)) else t("▼ down {0}", d.money(-m.change)), fontWeight = FontWeight.SemiBold,
                        color = if (m.change > 0) MoneyColors.expense() else MoneyColors.income())
                }
            }
        }
    }
    val trend = s.trend?.takeIf { s.personFilter == null }
    val parts = listOfNotNull(
        trend?.let { t("Category trend") },
        s.payees.takeIf { it.isNotEmpty() }?.let { t("Top titles") },
        tags.takeIf { it.isNotEmpty() }?.let { t("Tags") },
        if (showCharges) t("Bank charges") else null,
    )
    if (parts.isNotEmpty()) item(key = "more") {
        KMoreOptions(title = t("More breakdowns"), summary = parts.joinToString(" · ")) {
            var first = true
            fun divider(): Boolean = !first.also { first = false }
            trend?.let { if (divider()) KDivider(); TrendSection(it, act) }
            if (s.payees.isNotEmpty()) { if (divider()) KDivider(); TopTitlesSection(s) }
            if (tags.isNotEmpty()) { if (divider()) KDivider(); TagsSection(tags, act) }
            if (showCharges) { if (divider()) KDivider(); ChargesSection(s) }
        }
    }
}

/** People & accounts: who spent it, which account paid, and what the household is worth. */
private fun LazyListScope.peopleTab(s: ReportsState, act: ReportActions, showPeople: Boolean) {
    if (s.personFilter != null) item(key = "filter-note") {
        KCard {
            ChartCaption(s.personNames[s.personFilter]?.let { t("Only expenses spent by {0}. Net worth shows for Everyone.", it) }
                ?: t("Only expenses with nobody set. Net worth shows for Everyone."))
        }
    } else if (s.filter.count > 0) item(key = "filter-note") {
        KCard { ChartCaption(t("Filtered. Net worth shows without filters.")) }
    }
    if (showPeople && s.byPerson.isNotEmpty()) item(key = "people") {
        val total = s.byPerson.sumOf { it.amount }.coerceAtLeast(1)
        KCard {
            KCardTitle(t("Spent by"))
            ShareList(s.byPerson.mapIndexed { i, p ->
                ShareRow(p.personId?.let { s.personNames[it] ?: t("Removed person") } ?: t("Not set"), p.amount, p.amount.toDouble() / total, chartColor(i),
                    onClick = p.personId?.let { id -> { act.onOpenFocus("person", id) } }
                        ?: { s.range?.let { r -> act.onOpenEntries(entriesRoute(t("Spent by: not set"), r, TxnType.EXPENSE, person = NOT_SET)) } })
            })
        }
    }
    if (s.byAccount.size > 1) item(key = "accounts") {
        val d = LocalDisplay.current
        val total = s.byAccount.sumOf { it.amount }
        KCard {
            KCardTitle(t("Paid from"))
            fun open(a: app.khutru.core.report.AccountSpend) {
                s.range?.let { r -> act.onOpenEntries(entriesRoute(t("Paid from {0}", a.name), r, TxnType.EXPENSE, person = s.personFilter, account = a.accountId)) }
            }
            LabeledDonut(s.byAccount.mapIndexed { i, a -> DonutSlice(a.name, a.amount, chartColor(i)) }, center = t("Spent") to d.money(total, compact = true),
                onSlice = { open(s.byAccount[it]) })
            ShareList(s.byAccount.mapIndexed { i, a ->
                ShareRow(a.name, a.amount, a.share, chartColor(i), onClick = { open(a) })
            })
        }
    }
    if (s.personFilter == null && s.filter.count == 0) item(key = "worth") {
        val d = LocalDisplay.current
        KCard {
            KCardTitle(t("Net worth"))
            val last = s.worth.lastOrNull()
            if (last == null) ChartCaption(t("No account balances yet."))
            else {
                // With loans, the big figure leaves them out and the figure after loans shows under it.
                val loans = s.worth.any { it.loans > 0 }
                Text(d.money(if (loans) last.withoutLoans else last.net), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (loans) Text(t("Without loans. After loans: {0}", d.money(last.net, compact = true)), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChartCaption(t("Assets {0}", d.money(last.assets, compact = true)) + " · " + t("Owed {0}", d.money(last.liabilities, compact = true)) +
                    (if (loans) " " + t("(loans {0})", d.money(last.loans, compact = true)) else "") + " · " + t("Locked {0}", d.money(last.locked, compact = true)))
                var picked by remember { mutableStateOf<app.khutru.core.report.WorthPoint?>(null) }
                WorthLine(s.worth, loans) { picked = s.worth[it] }
                picked?.let { p ->
                    app.khutru.ui.components.KSheet(title = d.month(p.date), onDismiss = { picked = null }) {
                        @Composable fun line(label: String, v: Long, strong: Boolean = false) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                            Text(t(label), Modifier.weight(1f), style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
                            Text(d.money(v), style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                fontWeight = if (strong) FontWeight.Bold else null)
                        }
                        line(if (loans) "Net worth without loans" else "Net worth", if (loans) p.withoutLoans else p.net, strong = true)
                        if (loans) line("After loans", p.net)
                        line("Assets", p.assets)
                        line("Owed", p.liabilities)
                        if (loans) line("of which loans", p.loans)
                        line("Locked", p.locked)
                    }
                }
                ChartCaption(if (loans) t("Solid: without loans · dashed: also without locked savings") else t("Dashed: without locked savings"))
            }
        }
    }
}

/** Patterns: which days of the week and which days of the period the money goes out. */
private fun LazyListScope.patternsTab(s: ReportsState, range: DateRange, act: ReportActions) {
    if (s.byWeekday.any { it.total > 0 }) item(key = "weekday") {
        val d = LocalDisplay.current
        val top = s.byWeekday.maxByOrNull { it.average }
        fun name(w: app.khutru.core.report.WeekdaySpend, style: java.time.format.TextStyle) = w.day.getDisplayName(style, dayLocale())
        KCard {
            KCardTitle(t("By day of the week"), t("Average per day"))
            ValueBars(s.byWeekday.map { it.average }, s.byWeekday.map { w -> name(w, java.time.format.TextStyle.SHORT).let { if (app.khutru.ui.i18n.Lang.nepali) it else it.take(2) } },
                MoneyColors.expense(),
                description = t("Bar chart of average spending: {0}", s.byWeekday.joinToString(", ") { name(it, java.time.format.TextStyle.FULL) + " " + barLabel(d, it.average) }),
                highlight = top?.let { s.byWeekday.indexOf(it) })
            top?.let {
                Text(t("You spend most on {0}s: {1} on an average one.", name(it, java.time.format.TextStyle.FULL), d.money(it.average / 100 * 100)),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (range.days <= 400) item(key = "daily") {
        KCard {
            KCardTitle(t("Daily spending"))
            val d = LocalDisplay.current
            SpendHeatmap(range.start, range.endInclusive, s.daily) { day ->
                act.onOpenEntries(entriesRoute(d.date(day), DateRange(day, day), TxnType.EXPENSE, person = s.personFilter))
            }
        }
    }
    if (s.byWeekday.none { it.total > 0 } && range.days > 400) item(key = "patterns-empty") {
        KCard { ChartCaption(t("Patterns need a period of a year or less.")) }
    }
}

@Composable
private fun SummaryCard(s: ReportsState, act: ReportActions) {
    val d = LocalDisplay.current
    KCard {
        KCardTitle(t("Summary"))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Income and Spent open the entries behind them.
            fun open(title: String, type: TxnType) = { s.range?.let { r -> act.onOpenEntries(entriesRoute(title, r, type, person = s.personFilter)) }; Unit }
            Metric(t("Income"), d.money(s.totals.income, compact = true), MoneyColors.income(), Modifier.weight(1f), onClick = open(t("Income"), TxnType.INCOME),
                note = entriesCount(s.totals.incomeCount))
            Metric(t("Spent"), d.money(s.totals.expense, compact = true), MoneyColors.expense(), Modifier.weight(1f), onClick = open(t("Spent"), TxnType.EXPENSE),
                note = entriesCount(s.totals.expenseCount))
            Metric(t("Left"), d.money(s.totals.net, compact = true), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
        // Lent, borrowed and bills still to pay in the period (Cashew's other totals); only those with any.
        s.owed?.takeIf { it.any }?.let { o ->
            val ink = MaterialTheme.colorScheme.onSurface
            val parts = listOf(t("Lent") to o.lent, t("Borrowed") to o.borrowed, t("Upcoming bills") to o.upcoming, t("Overdue bills") to o.overdue)
                .filter { it.second.count > 0 }
            KDivider()
            parts.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (label, v) ->
                        Metric(label, d.money(v.amount, compact = true), if (label == t("Overdue bills")) MoneyColors.expense() else ink, Modifier.weight(1f),
                            note = entriesCount(v.count))
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        s.totals.savingsRate?.let { Text(t("You kept {0} of your income", d.percent(it)), style = MaterialTheme.typography.bodyMedium) }
        // All time has nothing before it to compare with.
        if (!s.allTime) {
            val vsPrevious = change(d, s.totals.expense, s.previous.expense)
            ChartCaption((s.toDateDays?.let { t("Spending vs the previous first {0} days: {1}", it, vsPrevious) } ?: t("Spending vs the previous period: {0}", vsPrevious)) +
                (if (s.lastYear.expense > 0) " · " + t("vs a year ago: {0}", change(d, s.totals.expense, s.lastYear.expense)) else ""))
        }
        if (s.totals.adjustments != 0L) ChartCaption(t("Balance corrections: {0} (not counted as income or expense)", d.money(s.totals.adjustments)))
    }
}

private fun change(d: Display, now: Long, before: Long): String = when {
    before == 0L && now == 0L -> t("no change")
    before == 0L -> t("nothing before")
    else -> d.percent((now - before).toDouble() / before, signed = true)
}

@Composable
private fun entriesCount(n: Int): String = tCount(n, "{0} entry", "{0} entries")

@Composable
private fun Metric(label: String, value: String, color: Color, modifier: Modifier, onClick: (() -> Unit)? = null, note: String? = null) {
    Column(if (onClick == null) modifier else modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = t("See the entries"), onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, androidx.compose.ui.Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
        }
        // Shrinks to fit its third of the card, so three amounts never run into each other.
        Text(value, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold, maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))
        note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
    }
}

/** Spending by category: a labelled donut, then every category with its % and amount. Tap a category for its parts. */
@Composable
private fun CategoryCard(s: ReportsState, act: ReportActions) {
    val d = LocalDisplay.current
    val drilled = s.drillName != null
    // Spending or income; with no choice made, income shows when there is income but no spending (an income category
    // picked in the filter, say), so the card never says "no expenses" over money that came in.
    var picked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    val income = picked ?: (s.expenseSlices.isEmpty() && s.incomeSlices.isNotEmpty())
    val slices = if (income) s.incomeSlices else s.expenseSlices
    KCard {
        KCardTitle(
            when {
                drilled && income -> t("Income: {0}", s.drillName)
                drilled -> t("Spending: {0}", s.drillName)
                income -> t("Income by category")
                else -> t("Spending by category")
            },
            action = if (drilled) ({ TextButton(onClick = act.onDrillUp) { Text(t("All categories")) } }) else null,
        )
        if (s.incomeSlices.isNotEmpty() || income) {
            KChoiceChips(listOf(false to t("Spending"), true to t("Income")), income, { picked = it })
        }
        if (slices.isEmpty()) {
            ChartCaption(if (income) t("No income in this period.") else t("No expenses in this period."))
            return@KCard
        }
        val total = slices.sumOf { it.amount }
        val range = s.range
        val kind = if (income) TxnType.INCOME else TxnType.EXPENSE
        fun entries(title: String, cat: String, exact: Boolean = false) {
            if (range != null) act.onOpenEntries(entriesRoute(title, range, kind, category = cat, person = s.personFilter, exact = exact))
        }
        s.drillParent?.let { id -> KNavRow(t("All entries in {0}", s.drillName), onClick = { entries(s.drillName ?: t("Entries"), id) }) }
        fun open(sl: app.khutru.core.report.Slice) {
            val id = sl.categoryId
            when {
                // A category with parts shows them first; anything else (a part, "(general)", Uncategorised) lists its entries.
                !drilled && id != null && id in s.withChildren -> act.onDrill(id, sl.name)
                id == null -> entries(engineName(id, sl.name), NOT_SET)
                else -> entries(engineName(id, sl.name), id, exact = drilled && id == s.drillParent)
            }
        }
        LabeledDonut(slices.mapIndexed { i, sl -> DonutSlice(engineName(sl.categoryId, sl.name), sl.amount, chartColor(i)) },
            center = (if (income) t("Received") else t("Spent")) to d.money(total, compact = true),
            onSlice = { open(slices[it]) })
        ShareList(slices.mapIndexed { i, sl ->
            ShareRow(engineName(sl.categoryId, sl.name), sl.amount, sl.share, chartColor(i), onClick = { open(sl) })
        })
        s.drillParent?.let { id -> KNavRow(t("12-month report"), onClick = { act.onOpenFocus("category", id) }) }
    }
}

/** Each top category's monthly spending on one shared scale, with the amount on each bar. */
@Composable
private fun TrendSection(tr: app.khutru.core.report.Trend, act: ReportActions) {
    val d = LocalDisplay.current
    val max = tr.series.maxOf { it.values.maxOrNull() ?: 0 }.coerceAtLeast(1)
    val months = tr.periods.map { d.month(it.start).take(3) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        KCardTitle(t("Category trend"), d.month(tr.periods.first().start) + " – " + d.month(tr.periods.last().start))
        tr.series.forEach { s ->
            val name = engineName(s.key, s.name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ChartCaption(t("avg {0}", d.money(s.average / 100 * 100, compact = true)))
            }
            // A bar opens that category's entries for its month ("Other" mixes several categories, so it has none).
            val cat = if (s.key == app.khutru.core.report.Reports.OTHER) null else s.key ?: NOT_SET
            ValueBars(s.values, null, MaterialTheme.colorScheme.primary, height = 64.dp, highlight = s.values.lastIndex, scaleMax = max,
                description = t("{0} by month: {1}", name, months.zip(s.values).joinToString(", ") { (m, v) -> m + " " + barLabel(d, v) }),
                onBar = cat?.let { c -> { i -> act.onOpenEntries(entriesRoute(name + " · " + d.month(tr.periods[i].start), tr.periods[i].range, TxnType.EXPENSE, category = c)) } },
                barNames = tr.periods.map { d.month(it.start) })
        }
        Row(Modifier.fillMaxWidth()) {
            months.forEach { m ->
                Text(m, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TopTitlesSection(s: ReportsState) {
    val total = s.totals.expense.coerceAtLeast(1)
    Column {
        KCardTitle(t("Top titles"), t("Share of all spending"))
        ShareList(s.payees.mapIndexed { i, p -> ShareRow(p.name, p.amount, p.amount.toDouble() / total, chartColor(i), note = "${p.count}×") }, maxRows = 5)
    }
}

@Composable
private fun TagsSection(tags: List<TagSummary>, act: ReportActions) {
    val total = tags.sumOf { it.spent }.coerceAtLeast(1)
    Column {
        KCardTitle(t("Tags"), t("Share of tagged spending"))
        ShareList(tags.mapIndexed { i, tag ->
            ShareRow("#" + tag.name, tag.spent, tag.spent.toDouble() / total, chartColor(i),
                note = tCount(tag.count, "{0} entry", "{0} entries"), onClick = { act.onOpenTag(tag.tagId) })
        }, maxRows = 5)
    }
}

@Composable
private fun ChargesSection(s: ReportsState) {
    val d = LocalDisplay.current
    Column {
        KCardTitle(t("Bank charges"), t("This period"))
        if (s.charges.isEmpty()) ChartCaption(t("None in this range."))
        else {
            val total = s.charges.sumOf { it.amount }
            ShareList(s.charges.mapIndexed { i, sl -> ShareRow(sl.name, sl.amount, sl.amount.toDouble() / total.coerceAtLeast(1), chartColor(i)) })
            if (s.charges.size > 1) Row { Text(t("Total"), Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(d.money(total), fontWeight = FontWeight.SemiBold) }
        }
        if (s.chargesYear.isNotEmpty()) {
            ChartCaption(t("This fiscal year: {0}", s.chargesYear.joinToString(" · ") { it.name.removeSuffix("s").removeSuffix(" charge") + " " + d.money(it.amount) }) +
                " · " + t("total {0}", d.money(s.chargesYear.sumOf { it.amount })))
        }
    }
}

@Composable
private fun ExportDialog(tables: List<ReportTable>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(0) }
    var format by remember { mutableStateOf(ExportFormat.PDF) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    app.khutru.ui.components.KSheet(
        title = t("Export"),
        onDismiss = onDismiss,
        primaryLabel = if (working) t("Preparing…") else t("Share {0}", format.short),
        primaryEnabled = !working && tables.isNotEmpty(),
        onPrimary = {
            working = true
            scope.launch {
                try { Exporter.share(context, tables[selected], format); onDismiss() }
                catch (e: Exception) { error = t("Export failed: {0}", e.message) }
                finally { working = false }
            }
        },
    ) {
        // Format first (a row of tiles), then which table.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExportFormat.entries.forEach { f ->
                val on = f == format
                val cs = MaterialTheme.colorScheme
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.large)
                        .background(if (on) cs.secondaryContainer else cs.surfaceContainerHigh)
                        .selectable(on, role = Role.RadioButton) { format = f }.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(f.icon(), null, tint = if (on) cs.onSecondaryContainer else cs.onSurfaceVariant)
                    Text(f.short, style = MaterialTheme.typography.labelLarge, color = if (on) cs.onSecondaryContainer else cs.onSurface)
                }
            }
        }
        app.khutru.ui.components.KSheetOptions {
            tables.forEachIndexed { i, table ->
                if (table.rows.isNotEmpty()) app.khutru.ui.components.KSheetOption(table.title, selected == i, onClick = { selected = i },
                    detail = tCount(table.rows.size, "{0} row", "{0} rows"))
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

private val ExportFormat.short get() = when (this) {
    ExportFormat.PDF -> "PDF"; ExportFormat.XLSX -> "Excel"; ExportFormat.CSV -> "CSV"; ExportFormat.PNG -> t("Image"); ExportFormat.JSON -> "JSON"
}

private fun ExportFormat.icon() = when (this) {
    ExportFormat.PDF -> Icons.Filled.PictureAsPdf; ExportFormat.XLSX -> Icons.Filled.TableChart; ExportFormat.CSV -> Icons.Filled.Description
    ExportFormat.PNG -> Icons.Filled.Image; ExportFormat.JSON -> Icons.Filled.DataObject
}


/** A category's spending now and in the comparison period. */
data class Mover(val categoryId: String?, val name: String, val now: Long, val before: Long) { val change: Long get() = now - before }

@Composable
private fun CheckRow(title: String, date: String, amount: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ChartCaption(date)
        }
        Text(amount, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}
