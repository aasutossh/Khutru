package app.khutru.ui.home

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * Each Home card's own options (the ⋮ in Edit home), kept in the layout setting after the card's on/off flag as
 * "k=v;k=v" (see HomeLayout.encode). Only values that differ from the default are written, so a card left as it
 * comes stores nothing. Values never hold , : ; = (ids are UUIDs, lists are joined with |).
 */
internal object CardOpts {
    fun parse(s: String?): Map<String, String> =
        if (s.isNullOrBlank()) emptyMap()
        else s.split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] } }.toMap()

    fun encode(m: Map<String, String>): String = m.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun ids(s: String?): Set<String>? = s?.split('|')?.filter { it.isNotBlank() }?.toSet()
    fun ids(set: Set<String>): String = set.sorted().joinToString("|")
}

/** Which stretch of time the balance line covers. */
enum class LineTime(val key: String) { MONTH("month"), DAYS("days"), MONTHS("months"), RANGE("range") }

/**
 * Balance over time: the accounts to add up ([accounts] null = all everyday accounts) and the time it covers: this
 * month, the past [days] days, the past [months] months, or [from]..[to].
 */
data class BalanceLineOptions(
    val accounts: Set<String>? = null,
    val time: LineTime = LineTime.DAYS,
    val days: Int = 30,
    val months: Int = 6,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    fun toMap(): Map<String, String> = buildMap {
        accounts?.let { put("accts", CardOpts.ids(it)) }
        if (time != LineTime.DAYS) put("time", time.key)
        if (days != 30) put("days", days.toString())
        if (months != 6) put("months", months.toString())
        from?.let { put("from", it.toEpochDay().toString()) }
        to?.let { put("to", it.toEpochDay().toString()) }
    }

    /** The days to draw, ending today at the latest. */
    fun range(today: LocalDate, mode: CalendarMode): DateRange = when (time) {
        LineTime.MONTH -> DateRange(PeriodCalculator(mode).periodContaining(today, PeriodType.MONTH).start, today)
        LineTime.DAYS -> DateRange(today.minusDays(days.coerceAtLeast(1) - 1L), today)
        LineTime.MONTHS -> DateRange(today.minusMonths(months.coerceAtLeast(1).toLong()).plusDays(1), today)
        LineTime.RANGE -> {
            val a = from ?: today.minusDays(29); val b = minOf(to ?: today, today)
            if (b.isBefore(a)) DateRange(b, a) else DateRange(a, b)
        }
    }

    companion object {
        fun of(m: Map<String, String>) = BalanceLineOptions(
            accounts = CardOpts.ids(m["accts"]),
            time = LineTime.entries.firstOrNull { it.key == m["time"] } ?: LineTime.DAYS,
            days = m["days"]?.toIntOrNull()?.coerceIn(1, MAX_DAYS) ?: 30,
            months = m["months"]?.toIntOrNull()?.coerceIn(1, MAX_MONTHS) ?: 6,
            from = m["from"]?.toLongOrNull()?.let(LocalDate::ofEpochDay),
            to = m["to"]?.toLongOrNull()?.let(LocalDate::ofEpochDay),
        )
        const val MAX_DAYS = 3660
        const val MAX_MONTHS = 120
    }
}

/** Spending summary ("Where it went"): the period, and spending or money in. */
enum class SummaryPeriod(val key: String) { MONTH("month"), DAYS_30("30d"), YEAR("year") }

data class CategoryOptions(val period: SummaryPeriod = SummaryPeriod.MONTH, val income: Boolean = false) {
    fun toMap(): Map<String, String> = buildMap {
        if (period != SummaryPeriod.MONTH) put("period", period.key)
        if (income) put("kind", "income")
    }

    fun range(today: LocalDate, mode: CalendarMode): DateRange = when (period) {
        SummaryPeriod.MONTH -> DateRange(PeriodCalculator(mode).periodContaining(today, PeriodType.MONTH).start, today)
        SummaryPeriod.DAYS_30 -> DateRange(today.minusDays(29), today)
        SummaryPeriod.YEAR -> DateRange(PeriodCalculator(mode).periodContaining(today, PeriodType.YEAR).start, today)
    }

    companion object {
        fun of(m: Map<String, String>) = CategoryOptions(
            SummaryPeriod.entries.firstOrNull { it.key == m["period"] } ?: SummaryPeriod.MONTH, m["kind"] == "income")
    }
}

/** Recent entries: how many, and whether transfers between own accounts are left out. */
data class RecentOptions(val count: Int = 5, val hideTransfers: Boolean = false) {
    fun toMap(): Map<String, String> = buildMap {
        if (count != 5) put("count", count.toString())
        if (hideTransfers) put("transfers", "0")
    }

    companion object {
        val COUNTS = listOf(5, 10, 20)
        fun of(m: Map<String, String>) = RecentOptions(m["count"]?.toIntOrNull()?.takeIf { it in COUNTS } ?: 5, m["transfers"] == "0")
    }
}

enum class AccountSort(val key: String) { ORDER("order"), NAME("name"), BALANCE("balance") }

/** Accounts strip: which accounts ([accounts] null = all) and their order. */
data class AccountsOptions(val accounts: Set<String>? = null, val sort: AccountSort = AccountSort.ORDER) {
    fun toMap(): Map<String, String> = buildMap {
        accounts?.let { put("accts", CardOpts.ids(it)) }
        if (sort != AccountSort.ORDER) put("sort", sort.key)
    }

    companion object {
        fun of(m: Map<String, String>) = AccountsOptions(CardOpts.ids(m["accts"]),
            AccountSort.entries.firstOrNull { it.key == m["sort"] } ?: AccountSort.ORDER)
    }
}

/** Budgets card: which budgets ([budgets] null = the first few running ones). */
data class BudgetsOptions(val budgets: Set<String>? = null) {
    fun toMap(): Map<String, String> = buildMap { budgets?.let { put("ids", CardOpts.ids(it)) } }

    companion object {
        fun of(m: Map<String, String>) = BudgetsOptions(CardOpts.ids(m["ids"]))
    }
}

fun HomeLayout.balanceLine() = BalanceLineOptions.of(options(HomeWidget.BALANCE_LINE))
fun HomeLayout.categoryOptions() = CategoryOptions.of(options(HomeWidget.CATEGORIES))
fun HomeLayout.recentOptions() = RecentOptions.of(options(HomeWidget.RECENT))
fun HomeLayout.accountsOptions() = AccountsOptions.of(options(HomeWidget.ACCOUNTS))
fun HomeLayout.budgetsOptions() = BudgetsOptions.of(options(HomeWidget.BUDGETS))

/**
 * The balance line's points: [dates][i] and the balance at the end of that day, [balances][i], in [currency].
 * [accountId] is set when exactly one account is drawn (a tap then opens it).
 */
data class BalanceSeries(
    val dates: List<LocalDate>,
    val balances: List<Long>,
    val currency: String,
    val accountId: String?,
    val accountCount: Int,
    val range: DateRange,
) {
    companion object {
        const val MAX_POINTS = 120

        /** Accounts drawn by default: everyday ones (not cards, loans, locked funds or money held for others). */
        fun everyday(a: AccountEntity, home: String) = !a.archived && everydayKind(a, home)
        private fun everydayKind(a: AccountEntity, home: String) =
            a.kind == AccountKind.NORMAL && !a.locked && !a.excludeFromReports && a.currency == home

        /**
         * Running balance per day over [range] for the accounts [opts] picks: the balance before the first day
         * ([before], opening balance included) plus each day's entries in [txns] (posted, dated from the first day).
         * More than [MAX_POINTS] days are thinned to every n-th day, keeping the first and the last.
         */
        fun build(
            opts: BalanceLineOptions, accounts: List<AccountEntity>, before: Map<String, Long>, txns: List<TxnEntity>,
            home: String, range: DateRange, zone: ZoneId,
        ): BalanceSeries {
            val active = accounts.filter { !it.archived }
            // An archived account emptied into others (an account split, a closed bank) still held that money before:
            // the everyday line counts its past, so moving the money out does not show as a jump. One archived with
            // money left in it stays out, as it is set aside.
            val fromMs0 = range.start.atStartOfDay(zone).toInstant().toEpochMilli()
            val toMs0 = range.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            fun endsEmpty(a: AccountEntity): Boolean {
                val one = setOf(a.id)
                var b = before[a.id] ?: a.openingBalance
                for (t in txns) if (t.date in fromMs0 until toMs0) b += signed(t, one)
                return b == 0L
            }
            val chosen = opts.accounts?.let { ids -> active.filter { it.id in ids } }
                ?: (active.filter { everyday(it, home) } + accounts.filter { it.archived && everydayKind(it, home) && endsEmpty(it) })
            // One currency per line: the home currency when any chosen account uses it.
            val ccy = if (chosen.any { it.currency == home }) home else chosen.firstOrNull()?.currency ?: home
            val ids = chosen.filter { it.currency == ccy }.map { it.id }.toSet()
            val start = range.start
            val n = (ChronoUnit.DAYS.between(start, range.endInclusive) + 1).toInt().coerceAtLeast(1)
            if (ids.isEmpty()) return BalanceSeries(emptyList(), emptyList(), ccy, null, 0, range)
            val opening = chosen.filter { it.id in ids }.sumOf { before[it.id] ?: it.openingBalance }
            val fromMs = start.atStartOfDay(zone).toInstant().toEpochMilli()
            val toMs = range.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val deltas = LongArray(n)
            for (t in txns) {
                if (t.date < fromMs || t.date >= toMs) continue
                val delta = signed(t, ids)
                if (delta == 0L) continue
                val day = ChronoUnit.DAYS.between(start, java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate()).toInt()
                if (day in 0 until n) deltas[day] += delta
            }
            val running = LongArray(n)
            var b = opening
            for (i in 0 until n) { b += deltas[i]; running[i] = b }
            val picks = sample(n, MAX_POINTS)
            return BalanceSeries(picks.map { start.plusDays(it.toLong()) }, picks.map { running[it] }, ccy,
                ids.singleOrNull(), ids.size, range)
        }

        /** What [t] does to the total of the accounts in [ids] (a transfer between two of them does nothing). */
        fun signed(t: TxnEntity, ids: Set<String>): Long {
            var d = 0L
            if (t.accountId in ids) d += when (t.type) {
                TxnType.INCOME, TxnType.ADJUSTMENT -> t.amount
                TxnType.EXPENSE, TxnType.TRANSFER -> -t.amount
            }
            if (t.type == TxnType.TRANSFER && t.toAccountId != null && t.toAccountId in ids) d += t.toAmount ?: t.amount
            return d
        }

        /** Indices of at most [max] of [n] days, evenly spread, always the first and the last. */
        fun sample(n: Int, max: Int): List<Int> {
            if (n <= max) return (0 until n).toList()
            val step = (n - 1 + max - 2) / (max - 1) // rounded up
            val out = (0 until n step step).toMutableList()
            if (out.last() != n - 1) { if (out.size >= max) out[out.lastIndex] = n - 1 else out += n - 1 }
            return out
        }
    }
}
