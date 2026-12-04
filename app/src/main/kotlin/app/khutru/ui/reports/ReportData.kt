package app.khutru.ui.reports

import app.khutru.core.calendar.DateRange
import app.khutru.core.money.Currency
import app.khutru.core.money.toMajorUnits
import app.khutru.core.report.Cashbook
import app.khutru.core.report.DataQuality
import app.khutru.core.report.Entry
import app.khutru.core.report.EntryLine
import app.khutru.core.report.EntryType
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.LedgerAccount
import app.khutru.core.report.LedgerCategory
import app.khutru.core.report.PayeeTotal
import app.khutru.core.report.ReportTable
import app.khutru.core.report.Slice
import app.khutru.core.report.WorthPoint
import app.khutru.core.report.num
import app.khutru.core.report.text
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.Display
import java.time.Instant
import java.time.ZoneId

/** Room rows -> report engine inputs. */
object LedgerMapper {
    fun account(a: AccountEntity) = LedgerAccount(
        id = a.id, name = a.name, currency = a.currency, opening = a.openingBalance,
        liability = a.kind == AccountKind.CREDIT_CARD || a.kind == AccountKind.LOAN, loan = a.kind == AccountKind.LOAN,
        locked = a.locked, excludeFromReports = a.excludeFromReports,
    )

    fun category(c: CategoryEntity) = LedgerCategory(c.id, c.parentId, c.name, c.type == CategoryType.INCOME)

    fun entry(t: TxnWithLines, zone: ZoneId): Entry {
        val x = t.txn
        val lines = t.lines.filter { !it.deleted }.map { EntryLine(it.categoryId, it.amount) }
        return Entry(
            id = x.id, date = Instant.ofEpochMilli(x.date).atZone(zone).toLocalDate(),
            type = when (x.type) {
                TxnType.EXPENSE -> EntryType.EXPENSE; TxnType.INCOME -> EntryType.INCOME
                TxnType.TRANSFER -> EntryType.TRANSFER; TxnType.ADJUSTMENT -> EntryType.ADJUSTMENT
            },
            accountId = x.accountId, toAccountId = x.toAccountId, amount = x.amount, toAmount = x.toAmount,
            title = x.title, lines = lines.ifEmpty { listOf(EntryLine(null, x.amount)) }, createdBy = x.createdBy, spentBy = x.spentBy,
        )
    }
}

/** Report results -> exportable tables. Amounts are written in major units (e.g. 1234.50). */
class TableBuilder(private val d: Display, private val ccy: Currency, private val range: DateRange) {
    private fun m(minor: Long) = num(minor.toMajorUnits(ccy))
    private val rangeNote = "Period: ${d.date(range.start)} – ${d.date(range.endInclusive)} · Currency: ${ccy.code} · Khutru"

    fun incomeExpense(b: List<FlowBucket>) = ReportTable(
        "Income vs expense", listOf("Period", "Income", "Expense", "Net", "Savings rate %"),
        b.map { listOf(text(d.month(it.period.start)), m(it.income), m(it.expense), m(it.net),
            text(it.savingsRate?.let { r -> "%.1f".format(java.util.Locale.US, r * 100) } ?: "")) },
        listOf(rangeNote),
    )

    fun categories(title: String, s: List<Slice>) = ReportTable(
        title, listOf("Category", "Amount", "Share %", "Entries"),
        s.map { listOf(text(it.name), m(it.amount), text("%.1f".format(java.util.Locale.US, it.share * 100)), text(it.count.toString())) },
        listOf(rangeNote),
    )

    fun netWorth(w: List<WorthPoint>) = ReportTable(
        "Net worth", listOf("Date", "Assets", "Liabilities", "Of which loans", "Net worth without loans", "Net worth", "Locked savings", "Liquid"),
        w.map { listOf(text(d.date(it.date)), m(it.assets), m(it.liabilities), m(it.loans), m(it.withoutLoans), m(it.net), m(it.locked), m(it.liquid)) },
        listOf(rangeNote),
    )

    fun payees(p: List<PayeeTotal>) = ReportTable(
        "Top titles", listOf("Title", "Amount", "Entries"),
        p.map { listOf(text(it.name), m(it.amount), text(it.count.toString())) }, listOf(rangeNote),
    )

    fun spentBy(p: List<app.khutru.data.PersonTotal>, names: Map<String, String>) = ReportTable(
        "Spent by", listOf("Person", "Amount"),
        p.map { listOf(text(it.personId?.let { id -> names[id] ?: "Removed person" } ?: "Not set"), m(it.amount)) }, listOf(rangeNote),
    )

    fun cashbook(title: String, cb: Cashbook, accountNames: Map<String, String>) = ReportTable(
        title, listOf("Date", "Title", "Account", "In", "Out", "Balance"),
        listOf(listOf(text(d.date(range.start)), text("Opening balance"), text(""), text(""), text(""), m(cb.opening))) +
            cb.rows.map { r ->
                val acct = accountNames[r.entry.accountId].orEmpty() +
                    (r.entry.toAccountId?.let { " → " + accountNames[it].orEmpty() } ?: "")
                listOf(text(d.date(r.entry.date)), text(r.entry.title), text(acct),
                    if (r.delta > 0) m(r.delta) else text(""), if (r.delta < 0) m(-r.delta) else text(""), m(r.balance))
            },
        listOf(rangeNote, "Total in ${d.money(cb.totalIn, ccy)} · Total out ${d.money(cb.totalOut, ccy)}"),
    )

    fun daily(map: Map<java.time.LocalDate, Long>) = ReportTable(
        "Daily spending", listOf("Date", "Spent"), map.map { (k, v) -> listOf(text(d.date(k)), m(v)) }, listOf(rangeNote),
    )

    fun quality(q: DataQuality) = ReportTable(
        "Data check", listOf("Issue", "Date", "Title", "Amount"),
        q.uncategorised.map { listOf(text("Uncategorised"), text(d.date(it.date)), text(it.title), m(it.amount)) } +
            q.possibleDuplicates.map { listOf(text("Possible duplicate"), text(d.date(it.b.date)), text(it.b.title), m(it.b.amount)) },
        listOf(rangeNote) + if (q.skippedOtherCurrency > 0) listOf("${q.skippedOtherCurrency} entries in other currencies are not included.") else emptyList(),
    )
}
