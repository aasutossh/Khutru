package app.khutru.ui.reports

import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnLineEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.txn.NOT_SET
import org.junit.Assert.assertEquals
import org.junit.Test

class EntriesFilterTest {
    private fun acc(id: String, ccy: String = "NPR", excluded: Boolean = false) = AccountEntity(id = id, ownerId = "u", name = id, kind = AccountKind.NORMAL,
        subtype = AccountSubtype.BANK, currency = ccy, openingBalance = 0, excludeFromReports = excluded, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun cat(id: String, parent: String? = null) = CategoryEntity(id = id, ownerId = "u", parentId = parent, name = id, type = CategoryType.EXPENSE,
        createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun line(txn: String, cat: String?, amt: Long, deleted: Boolean = false) = TxnLineEntity(id = "$txn-$cat-$amt", txnId = txn, categoryId = cat, amount = amt,
        deleted = deleted, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun t(id: String, amt: Long, vararg lines: Pair<String?, Long>, by: String? = null, acct: String = "bank", to: String? = null,
                  type: TxnType = TxnType.EXPENSE) = TxnWithLines(
        TxnEntity(id = id, type = type, accountId = acct, toAccountId = to, amount = amt, date = 1000, spentBy = by,
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u"),
        lines.map { (c, a) -> line(id, c, a) })

    private val accs = listOf(acc("bank"), acc("cash"), acc("usd", "USD"), acc("theirs", excluded = true))
    private val cats = listOf(cat("food"), cat("groceries", "food"), cat("dining", "food"), cat("rent"))
    private val txns = listOf(
        t("1", 500, "groceries" to 500L, by = "mom"),
        t("2", 300, "dining" to 300L),
        t("3", 1000, "food" to 400L, "rent" to 600L, by = "me", acct = "cash"),
        t("4", 200, "rent" to 200L, by = "me"),
        t("5", 100, null to 100L),
        t("6", 50),
        t("7", 999, "gone" to 999L, acct = "cash"),
        t("8", 999, "groceries" to 999L, acct = "usd"),
        t("9", 999, "groceries" to 999L, acct = "theirs"),
        t("10", 5000, type = TxnType.INCOME, by = "me"),
        t("11", 700, acct = "bank", to = "cash", type = TxnType.TRANSFER),
    )

    private fun run(q: EntriesQuery) = EntriesFilter.apply(txns, q, cats, accs, "NPR").map { it.t.txn.id to it.counted }

    @Test fun categoryIncludesSubcategoriesAndCountsOnlyItsLines() {
        val r = run(EntriesQuery(TxnType.EXPENSE, category = "food"))
        assertEquals(listOf("1" to 500L, "2" to 300L, "3" to 400L), r)
        assertEquals(1200L, r.sumOf { it.second })
    }

    @Test fun exactCategoryLeavesOutSubcategories() {
        assertEquals(listOf("3" to 400L), run(EntriesQuery(TxnType.EXPENSE, category = "food", exact = true)))
    }

    @Test fun notSetCategoryMeansUncategorised() {
        // No lines, a null line, or a category that no longer exists: all "Uncategorised" in the reports.
        assertEquals(listOf("5" to 100L, "6" to 50L, "7" to 999L), run(EntriesQuery(TxnType.EXPENSE, category = NOT_SET)))
    }

    @Test fun personNotSetIsExpensesWithoutAPerson() {
        assertEquals(listOf("2", "5", "6", "7"), run(EntriesQuery(person = NOT_SET)).map { it.first })
        assertEquals(listOf("3" to 1000L, "4" to 200L), run(EntriesQuery(TxnType.EXPENSE, person = "me")))
    }

    @Test fun accountMatchesEitherSideAndExcludedAccountsAreLeftOut() {
        assertEquals(listOf("3" to 1000L, "7" to 999L), run(EntriesQuery(TxnType.EXPENSE, account = "cash")))
        assertEquals(listOf("3", "7", "11"), run(EntriesQuery(account = "cash")).map { it.first })
        assertEquals(emptyList<Pair<String, Long>>(), run(EntriesQuery(TxnType.EXPENSE, account = "theirs")))
    }

    @Test fun typeTotalsMatchReportTotals() {
        assertEquals(listOf("10" to 5000L), run(EntriesQuery(TxnType.INCOME)))
        assertEquals(500L + 300 + 1000 + 200 + 100 + 50 + 999, run(EntriesQuery(TxnType.EXPENSE)).sumOf { it.second })
    }
}
