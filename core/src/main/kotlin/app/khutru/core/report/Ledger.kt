package app.khutru.core.report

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
)

data class LedgerAccount(
    val id: String,
    val name: String,
    val currency: String,
    val opening: Long = 0,
    /** Credit cards and loans taken: a negative balance is money owed. */
    val liability: Boolean = false,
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

    fun balance(accountId: String, onOrBefore: LocalDate): Long {
        val a = accounts[accountId] ?: return 0
        return a.opening + entries.asSequence().takeWhile { !it.date.isAfter(onOrBefore) }.sumOf { delta(it, accountId) }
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
