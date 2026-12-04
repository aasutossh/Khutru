package app.khutru.core.report

import app.khutru.core.calendar.DateRange
import java.time.LocalDate

/** Ledger snapshot used by reports. Callers pass POSTED, non-deleted entries only. */
enum class EntryType { EXPENSE, INCOME, TRANSFER, ADJUSTMENT }

data class EntryLine(val categoryId: String?, val amount: Long)

data class Entry(
    val id: String,
    val date: LocalDate,
    val type: EntryType,
    val accountId: String,
    val toAccountId: String? = null,
    /** Positive; ADJUSTMENT is signed. */
    val amount: Long,
    /** Destination amount of a cross-currency transfer. */
    val toAmount: Long? = null,
    val title: String = "",
    val lines: List<EntryLine> = listOf(EntryLine(null, amount)),
    val tags: Set<String> = emptySet(),
    val createdBy: String? = null,
    /** Person who spent it (expenses), if set. */
    val spentBy: String? = null,
)

data class LedgerAccount(
    val id: String,
    val name: String,
    val currency: String,
    val opening: Long = 0,
    /** Credit cards and loans taken: a negative balance is money owed. */
    val liability: Boolean = false,
    /** A loan account: what is owed on it is shown apart from net worth too ([WorthPoint.loans]). */
    val loan: Boolean = false,
    /** Share capital, FD, SSF, CIT: counted in net worth, not in spendable money. */
    val locked: Boolean = false,
    val excludeFromReports: Boolean = false,
)

data class LedgerCategory(val id: String, val parentId: String?, val name: String, val income: Boolean)

/**
 * All report inputs in one place. Only accounts in [currency] (and not excluded) take part; entries touching other
 * currencies are left out and counted in [skippedOtherCurrency], so totals are never mixed across currencies.
 */
class Ledger(
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategory>,
    entries: List<Entry>,
    val currency: String,
) {
    val accounts: Map<String, LedgerAccount> =
        accounts.filter { it.currency == currency && !it.excludeFromReports }.associateBy { it.id }
    val categories: Map<String, LedgerCategory> = categories.associateBy { it.id }

    /** Entries that touch at least one included account, sorted by date then id. */
    val entries: List<Entry> = entries
        .filter { it.accountId in this.accounts || (it.toAccountId != null && it.toAccountId in this.accounts) }
        .sortedWith(compareBy({ it.date }, { it.id }))

    val skippedOtherCurrency: Int = entries.size - this.entries.size

    /** Effect of [e] on [accountId]'s balance. */
    fun delta(e: Entry, accountId: String): Long = when {
        e.type == EntryType.TRANSFER && e.toAccountId == accountId && e.accountId == accountId -> 0
        e.type == EntryType.TRANSFER && e.toAccountId == accountId -> e.toAmount ?: e.amount
        e.accountId != accountId -> 0
        e.type == EntryType.INCOME -> e.amount
        e.type == EntryType.EXPENSE -> -e.amount
        e.type == EntryType.ADJUSTMENT -> e.amount
        else -> -e.amount // transfer out
    }

    /** Effect of [e] on the sum of [ids]; a transfer between two of them nets to zero. */
    fun delta(e: Entry, ids: Collection<String>): Long = ids.sumOf { delta(e, it) }

    /** Entry dates as epoch days, for binary search. */
    private val days: LongArray = LongArray(this.entries.size) { this.entries[it].date.toEpochDay() }

    /** Index of the first entry dated after [day]. */
    private fun after(day: Long): Int {
        var lo = 0; var hi = days.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (days[mid] <= day) lo = mid + 1 else hi = mid }
        return lo
    }

    /** Entries dated within [range] (a view, no copying). Reports use this instead of scanning every entry. */
    fun entriesIn(range: DateRange): List<Entry> =
        entries.subList(after(range.start.toEpochDay() - 1), after(range.endInclusive.toEpochDay()))

    /** Income/expense entries within [range] counted in reports. */
    fun flowsIn(range: DateRange): Sequence<Entry> = entriesIn(range).asSequence()
        .filter { (it.type == EntryType.INCOME || it.type == EntryType.EXPENSE) && it.accountId in accounts }

    /** Running balance change per account after each entry, built once: balances are then a binary search. */
    private val running: Map<String, LongArray> by lazy {
        val sums = this.accounts.keys.associateWith { LongArray(this.entries.size) }
        val totals = HashMap<String, Long>()
        this.entries.forEachIndexed { i, e ->
            for (id in listOfNotNull(e.accountId, e.toAccountId).distinct()) {
                if (id in sums) totals[id] = (totals[id] ?: 0) + delta(e, id)
            }
            for ((id, arr) in sums) arr[i] = totals[id] ?: 0
        }
        sums
    }

    fun balance(accountId: String, onOrBefore: LocalDate): Long {
        val a = accounts[accountId] ?: return 0
        val n = after(onOrBefore.toEpochDay())
        return a.opening + if (n == 0) 0 else running.getValue(accountId)[n - 1]
    }

    /** Top-level ancestor of a category (itself when top-level). */
    fun topOf(categoryId: String?): String? {
        var c = categoryId?.let { categories[it] } ?: return null
        var guard = 0
        while (c.parentId != null && guard++ < 8) c = categories[c.parentId] ?: break
        return c.id
    }

    fun name(categoryId: String?): String = categoryId?.let { categories[it]?.name } ?: "Uncategorised"

    /** Income/expense entries counted in reports: both sides must be included accounts. */
    fun flows(): Sequence<Entry> = entries.asSequence()
        .filter { (it.type == EntryType.INCOME || it.type == EntryType.EXPENSE) && it.accountId in accounts }
}
