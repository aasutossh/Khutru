package app.khutru.core.report

import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.Period
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import java.time.LocalDate
import kotlin.math.abs

// ---------- results ----------

data class CashbookRow(val entry: Entry, val delta: Long, val balance: Long)
data class Cashbook(val opening: Long, val rows: List<CashbookRow>, val closing: Long, val totalIn: Long, val totalOut: Long)

data class FlowBucket(val period: Period, val income: Long, val expense: Long) {
    val net: Long get() = income - expense
    /** Share of income kept; null when there was no income. */
    val savingsRate: Double? get() = if (income > 0) net.toDouble() / income else null
}

data class FlowTotals(val income: Long, val expense: Long, val adjustments: Long, val incomeCount: Int = 0, val expenseCount: Int = 0) {
    val net: Long get() = income - expense
    val savingsRate: Double? get() = if (income > 0) net.toDouble() / income else null
}

data class Slice(val categoryId: String?, val name: String, val amount: Long, val share: Double, val count: Int)

data class TrendSeries(val key: String?, val name: String, val values: List<Long>) {
    val total: Long get() = values.sum()
    val average: Long get() = if (values.isEmpty()) 0 else total / values.size
}
data class Trend(val periods: List<Period>, val series: List<TrendSeries>)

data class WorthPoint(val date: LocalDate, val assets: Long, val liabilities: Long, val locked: Long, val loans: Long = 0) {
    val net: Long get() = assets - liabilities
    /** Net worth leaving out what is owed on loans ([loans] is part of [liabilities]). A home loan whose house is not
     *  recorded would otherwise sink the whole figure, so screens show this first and [net] beside it. */
    val withoutLoans: Long get() = net + loans
    /** Net worth minus locked savings: money you can actually use. */
    val liquid: Long get() = net - locked
}

/** Spending from one account (cash, bank, wallet, card) over a range. */
data class AccountSpend(val accountId: String, val name: String, val amount: Long, val count: Int, val share: Double)

/** Spending on one day of the week: total, and the average per such day in the range. */
data class WeekdaySpend(val day: java.time.DayOfWeek, val total: Long, val days: Int) {
    val average: Long get() = if (days == 0) 0 else total / days
}

data class PayeeTotal(val name: String, val amount: Long, val count: Int)

data class DuplicatePair(val a: Entry, val b: Entry)
data class DataQuality(
    val uncategorised: List<Entry>,
    val possibleDuplicates: List<DuplicatePair>,
    val skippedOtherCurrency: Int,
)

data class YearSummary(
    val range: DateRange,
    val totals: FlowTotals,
    val previous: FlowTotals,
    val months: List<FlowBucket>,
    val topCategories: List<Slice>,
    val largestExpenses: List<Entry>,
    val averageMonthlyExpense: Long,
    val bestMonth: FlowBucket?,
    val worstMonth: FlowBucket?,
)

/** One block of a money-flow diagram: a category (or Other / Saved / From savings) and its amount. */
data class FlowNode(val key: String?, val name: String, val amount: Long)

/**
 * Where the money came from and where it went, for a Sankey-style diagram. Both sides add up to the same total:
 * [sources] (income categories, plus "From savings" when spending was larger) and [uses] (expense categories, plus
 * "Saved" when income was larger).
 */
data class MoneyFlow(val sources: List<FlowNode>, val uses: List<FlowNode>, val income: Long, val expense: Long) {
    val total: Long get() = sources.sumOf { it.amount }
    val saved: Long get() = (income - expense).coerceAtLeast(0)
    val fromSavings: Long get() = (expense - income).coerceAtLeast(0)
}

/** Pure report calculations. Calculation rules: docs/research-2026-12-03.md "Calculation rules". */
class Reports(private val ledger: Ledger, private val periods: PeriodCalculator) {

    /** Daybook with running balance, for one account or (null) all included accounts. */
    fun cashbook(accountId: String?, range: DateRange): Cashbook {
        val ids = accountId?.let { listOf(it) } ?: ledger.accounts.keys.toList()
        val before = range.start.minusDays(1)
        val opening = ids.sumOf { ledger.balance(it, before) }
        var bal = opening
        var tin = 0L; var tout = 0L
        val rows = ledger.entriesIn(range).filter { e -> e.accountId in ids || e.toAccountId in ids }.mapNotNull { e ->
            val d = ledger.delta(e, ids)
            if (d == 0L && e.type == EntryType.TRANSFER) return@mapNotNull null // internal transfer in an all-accounts view
            bal += d
            if (d >= 0) tin += d else tout -= d
            CashbookRow(e, d, bal)
        }
        return Cashbook(opening, rows, bal, tin, tout)
    }

    fun totals(range: DateRange): FlowTotals {
        var inc = 0L; var exp = 0L; var adj = 0L; var ni = 0; var ne = 0
        ledger.entriesIn(range).filter { it.accountId in ledger.accounts }.forEach {
            when (it.type) {
                EntryType.INCOME -> { inc += it.amount; ni++ }
                EntryType.EXPENSE -> { exp += it.amount; ne++ }
                EntryType.ADJUSTMENT -> adj += it.amount
                EntryType.TRANSFER -> Unit
            }
        }
        return FlowTotals(inc, exp, adj, ni, ne)
    }

    /**
     * Cash flow: money in minus money out, added up day by day from the first day of [range] to its last (or
     * [until], when the range runs past it). Transfers and corrections are left out.
     */
    fun runningNet(range: DateRange, until: LocalDate = range.endInclusive): List<Pair<LocalDate, Long>> {
        val end = minOf(range.endInclusive, until)
        if (end.isBefore(range.start)) return emptyList()
        val byDay = HashMap<LocalDate, Long>()
        ledger.flowsIn(DateRange(range.start, end)).forEach { e ->
            val d = when (e.type) { EntryType.INCOME -> e.amount; EntryType.EXPENSE -> -e.amount; else -> 0L }
            if (d != 0L) byDay[e.date] = (byDay[e.date] ?: 0L) + d
        }
        var run = 0L
        return generateSequence(range.start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { day ->
            run += byDay[day] ?: 0L
            day to run
        }.toList()
    }

    /**
     * The [type] period holding [today] and the [count] - 1 before it, oldest first, with money in and out for each
     * (the current one so far). Periods starting before [from] are left out, since their entries were not read.
     */
    fun periodHistory(type: PeriodType, today: LocalDate, count: Int, from: LocalDate = LocalDate.MIN): List<FlowBucket> {
        val out = ArrayList<Period>()
        var p = periods.periodContaining(today, type)
        while (out.size < count && !p.start.isBefore(from)) { out.add(p); p = periods.previous(p) }
        return out.asReversed().map { pr ->
            val t = totals(pr.range)
            FlowBucket(pr, t.income, t.expense)
        }
    }

    fun incomeExpense(range: DateRange, bucket: PeriodType): List<FlowBucket> =
        periods.buckets(range, bucket, clip = true).map { p ->
            val t = totals(p.range)
            FlowBucket(p, t.income, t.expense)
        }

    /**
     * Category totals. With [parentId] null, subcategories roll up into their top-level category; otherwise only the
     * parent and its children are listed (the parent's own lines appear as "<name> (general)").
     */
    fun categoryBreakdown(range: DateRange, income: Boolean, parentId: String? = null): List<Slice> {
        val type = if (income) EntryType.INCOME else EntryType.EXPENSE
        val sums = LinkedHashMap<String?, Pair<Long, Int>>()
        ledger.flowsIn(range).filter { it.type == type }.forEach { e ->
            e.lines.forEach { l ->
                val key: String? = if (parentId == null) ledger.topOf(l.categoryId) else when {
                    l.categoryId == parentId -> parentId
                    l.categoryId != null && ledger.categories[l.categoryId]?.parentId == parentId -> l.categoryId
                    else -> return@forEach
                }
                val (a, n) = sums[key] ?: (0L to 0)
                sums[key] = (a + l.amount) to (n + 1)
            }
        }
        val total = sums.values.sumOf { it.first }.takeIf { it != 0L } ?: 1L
        return sums.map { (k, v) ->
            val name = if (parentId != null && k == parentId) ledger.name(k) + " (general)" else ledger.name(k)
            Slice(k, name, v.first, v.first.toDouble() / total, v.second)
        }.sortedByDescending { it.amount }
    }

    /** Top [topN] categories per period; the rest are summed into "Other". */
    fun categoryTrend(range: DateRange, bucket: PeriodType, income: Boolean = false, topN: Int = 5): Trend {
        val ps = periods.buckets(range, bucket, clip = true)
        val ranked = categoryBreakdown(range, income).map { it.categoryId }
        val top = ranked.take(topN).toSet()
        val keys: List<String?> = ranked.take(topN) + if (ranked.size > topN) listOf(OTHER) else emptyList()
        // Each period's breakdown once (not once per series): a five-year range is 60 months.
        val perPeriod = ps.map { p -> categoryBreakdown(p.range, income) }
        val series = keys.map { key ->
            TrendSeries(key, if (key == OTHER) "Other" else ledger.name(key), perPeriod.map { slices ->
                slices.filter { s -> if (key == OTHER) s.categoryId !in top else s.categoryId == key }.sumOf { it.amount }
            })
        }
        return Trend(ps, series)
    }

    /** Net worth at the end of each bucket (or at [range] end for a single point). */
    fun netWorth(range: DateRange, bucket: PeriodType): List<WorthPoint> =
        periods.buckets(range, bucket, clip = true).map { worthAt(it.endInclusive) }

    fun worthAt(date: LocalDate): WorthPoint {
        var assets = 0L; var liab = 0L; var locked = 0L; var loans = 0L
        ledger.accounts.values.forEach { a ->
            val b = ledger.balance(a.id, date)
            if (b >= 0) assets += b else liab += -b
            if (a.locked && b > 0) locked += b
            if (a.loan && b < 0) loans += -b
        }
        return WorthPoint(date, assets, liab, locked, loans)
    }

    fun balanceHistory(accountId: String, range: DateRange, bucket: PeriodType): List<Pair<LocalDate, Long>> =
        periods.buckets(range, bucket, clip = true).map { it.endInclusive to ledger.balance(accountId, it.endInclusive) }

    /** Expense per day, for the calendar heatmap. Days without spend are absent. */
    fun dailySpend(range: DateRange): Map<LocalDate, Long> =
        ledger.flowsIn(range).filter { it.type == EntryType.EXPENSE }
            .groupBy { it.date }.mapValues { (_, v) -> v.sumOf { it.amount } }.toSortedMap()

    /** Expenses by the account they were paid from, largest first. */
    fun spendByAccount(range: DateRange): List<AccountSpend> {
        val sums = HashMap<String, Pair<Long, Int>>()
        ledger.flowsIn(range).filter { it.type == EntryType.EXPENSE }.forEach { e ->
            val (a, n) = sums[e.accountId] ?: (0L to 0); sums[e.accountId] = (a + e.amount) to (n + 1)
        }
        val total = sums.values.sumOf { it.first }.coerceAtLeast(1)
        return sums.map { (id, v) -> AccountSpend(id, ledger.accounts[id]?.name ?: "Account", v.first, v.second, v.first.toDouble() / total) }
            .sortedByDescending { it.amount }
    }

    /** Expenses by day of week (Sunday first, as on Nepali calendars), with the average per such day in [range]. */
    fun spendByWeekday(range: DateRange): List<WeekdaySpend> {
        val totals = LongArray(7)
        ledger.flowsIn(range).filter { it.type == EntryType.EXPENSE }.forEach { totals[it.date.dayOfWeek.value % 7] += it.amount }
        val counts = IntArray(7)
        var d = range.start
        while (!d.isAfter(range.endInclusive)) { counts[d.dayOfWeek.value % 7]++; d = d.plusDays(1) }
        return (0 until 7).map { i -> WeekdaySpend(java.time.DayOfWeek.of(if (i == 0) 7 else i), totals[i], counts[i]) }
    }

    /** One category (with its subcategories) month by month; [parentId] null = all spending. */
    fun categoryMonthly(range: DateRange, categoryId: String?, bucket: PeriodType = PeriodType.MONTH): List<Pair<Period, Long>> =
        periods.buckets(range, bucket, clip = true).map { p ->
            p to ledger.flowsIn(p.range).filter { it.type == EntryType.EXPENSE }.sumOf { e ->
                e.lines.filter { l -> categoryId == null || l.categoryId == categoryId || ledger.topOf(l.categoryId) == categoryId ||
                    (l.categoryId != null && ledger.categories[l.categoryId]?.parentId == categoryId) }.sumOf { it.amount }
            }
        }

    /** Money in and out of one category (and its subcategories) per period: for categories used both ways. */
    fun categoryFlow(range: DateRange, categoryId: String, bucket: PeriodType = PeriodType.MONTH): List<FlowBucket> {
        fun inCat(id: String?) = id == categoryId || ledger.topOf(id) == categoryId || (id != null && ledger.categories[id]?.parentId == categoryId)
        return periods.buckets(range, bucket, clip = true).map { p ->
            var inc = 0L; var exp = 0L
            ledger.flowsIn(p.range).forEach { e ->
                val sum = e.lines.filter { inCat(it.categoryId) }.sumOf { it.amount }
                when (e.type) { EntryType.INCOME -> inc += sum; EntryType.EXPENSE -> exp += sum; else -> Unit }
            }
            FlowBucket(p, inc, exp)
        }
    }

    /** Top titles within one category (and its subcategories): its expenses, or its income with [income]. */
    fun topTitlesIn(range: DateRange, categoryId: String, limit: Int = 8, income: Boolean = false): List<PayeeTotal> {
        fun inCat(id: String?) = id == categoryId || ledger.topOf(id) == categoryId || (id != null && ledger.categories[id]?.parentId == categoryId)
        val type = if (income) EntryType.INCOME else EntryType.EXPENSE
        return ledger.flowsIn(range).filter { e -> e.type == type && e.title.isNotBlank() && e.lines.any { inCat(it.categoryId) } }
            .groupBy { it.title.trim().lowercase().replace(SPACES, " ") }
            .map { (_, v) -> PayeeTotal(v.first().title.trim(), v.sumOf { e -> e.lines.filter { inCat(it.categoryId) }.sumOf { it.amount } }, v.size) }
            .sortedByDescending { it.amount }.take(limit)
    }

    /** Spend by payee/title, case- and space-insensitive. */
    fun topPayees(range: DateRange, limit: Int = 20, income: Boolean = false): List<PayeeTotal> {
        val type = if (income) EntryType.INCOME else EntryType.EXPENSE
        return ledger.flowsIn(range).filter { it.type == type && it.title.isNotBlank() }
            .groupBy { it.title.trim().lowercase().replace(SPACES, " ") }
            .map { (_, v) -> PayeeTotal(v.first().title.trim(), v.sumOf { it.amount }, v.size) }
            .sortedByDescending { it.amount }.take(limit)
    }

    fun tagTotals(range: DateRange): Map<String, Long> {
        val out = HashMap<String, Long>()
        ledger.flowsIn(range).filter { it.type == EntryType.EXPENSE }.forEach { e ->
            e.tags.forEach { t -> out[t] = (out[t] ?: 0) + e.amount }
        }
        return out
    }

    /**
     * Uncategorised income/expense and likely duplicates: same account, type and amount within [windowDays] days
     * (e.g. one SMS entered by hand and again from the inbox).
     */
    fun dataQuality(range: DateRange, windowDays: Long = 1): DataQuality {
        val flows = ledger.flowsIn(range).toList()
        val uncategorised = flows.filter { e -> e.lines.any { it.categoryId == null } }
        val dups = mutableListOf<DuplicatePair>()
        flows.groupBy { Triple(it.accountId, it.type, it.amount) }.values.forEach { group ->
            val sorted = group.sortedBy { it.date }
            for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                if (abs(sorted[j].date.toEpochDay() - sorted[i].date.toEpochDay()) <= windowDays) dups += DuplicatePair(sorted[i], sorted[j])
                else break
            }
        }
        return DataQuality(uncategorised, dups, ledger.skippedOtherCurrency)
    }

    /** Money flow over [range]: top [maxSources] income and [maxUses] expense categories, the rest as "Other". */
    fun moneyFlow(range: DateRange, maxSources: Int = 4, maxUses: Int = 6): MoneyFlow {
        fun nodes(slices: List<Slice>, max: Int): List<FlowNode> {
            val positive = slices.filter { it.amount > 0 }
            val top = positive.take(max).map { FlowNode(it.categoryId, it.name, it.amount) }
            val rest = positive.drop(max).sumOf { it.amount }
            return if (rest > 0) top + FlowNode(OTHER, "Other", rest) else top
        }
        val income = categoryBreakdown(range, income = true)
        val expense = categoryBreakdown(range, income = false)
        val inc = income.sumOf { it.amount }.coerceAtLeast(0); val exp = expense.sumOf { it.amount }.coerceAtLeast(0)
        val sources = nodes(income, maxSources) + if (exp > inc) listOf(FlowNode(FROM_SAVINGS, "From savings", exp - inc)) else emptyList()
        val uses = nodes(expense, maxUses) + if (inc > exp) listOf(FlowNode(SAVED, "Saved", inc - exp)) else emptyList()
        return MoneyFlow(sources, uses, inc, exp)
    }

    /** Year in review for a fiscal (or any) year range. */
    fun yearSummary(range: DateRange): YearSummary {
        val months = incomeExpense(range, PeriodType.MONTH)
        val activeMonths = months.filter { it.income != 0L || it.expense != 0L }
        return YearSummary(
            range = range,
            totals = totals(range),
            previous = totals(periods.previousPeriod(range)),
            months = months,
            topCategories = categoryBreakdown(range, income = false).take(5),
            largestExpenses = ledger.flowsIn(range).filter { it.type == EntryType.EXPENSE }
                .sortedByDescending { it.amount }.take(5).toList(),
            averageMonthlyExpense = if (activeMonths.isEmpty()) 0 else activeMonths.sumOf { it.expense } / activeMonths.size,
            bestMonth = activeMonths.maxByOrNull { it.net },
            worstMonth = activeMonths.minByOrNull { it.net },
        )
    }

    companion object {
        /** Key of the "Other" series in a trend. */
        const val OTHER = "\u0000other"
        /** Built once: a Regex per entry made a long range slow. */
        private val SPACES = Regex("""\s+""")
        const val SAVED = "\u0000saved"
        const val FROM_SAVINGS = "\u0000fromSavings"
    }
}
