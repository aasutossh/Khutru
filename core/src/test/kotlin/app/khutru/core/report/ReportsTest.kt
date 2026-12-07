package app.khutru.core.report

import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReportsTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    private val accounts = listOf(
        LedgerAccount("cash", "Cash", "NPR", opening = 5_000_00),
        LedgerAccount("bank", "NIC", "NPR", opening = 100_000_00),
        LedgerAccount("card", "Card", "NPR", liability = true),
        LedgerAccount("ssf", "SSF", "NPR", opening = 50_000_00, locked = true),
        LedgerAccount("usd", "USD", "USD", opening = 100_00),
    )
    private val categories = listOf(
        LedgerCategory("food", null, "Food", false),
        LedgerCategory("veg", "food", "Vegetables", false),
        LedgerCategory("rest", "food", "Restaurants", false),
        LedgerCategory("rent", null, "Rent", false),
        LedgerCategory("salary", null, "Salary", true),
    )
    private val entries = listOf(
        Entry("1", d(10, 1), EntryType.INCOME, "bank", amount = 80_000_00, title = "Salary", lines = listOf(EntryLine("salary", 80_000_00))),
        Entry("2", d(10, 2), EntryType.EXPENSE, "bank", amount = 20_000_00, title = "Landlord", lines = listOf(EntryLine("rent", 20_000_00))),
        Entry("3", d(10, 5), EntryType.EXPENSE, "cash", amount = 1_500_00, title = "Bhatbhateni",
            lines = listOf(EntryLine("veg", 1_000_00), EntryLine("food", 500_00))),
        Entry("4", d(10, 5), EntryType.TRANSFER, "bank", "cash", amount = 10_000_00, title = "ATM"),
        Entry("5", d(11, 3), EntryType.EXPENSE, "card", amount = 3_000_00, title = "bhatbhateni ", lines = listOf(EntryLine("rest", 3_000_00))),
        Entry("6", d(11, 3), EntryType.EXPENSE, "card", amount = 3_000_00, title = "Bhatbhateni", lines = listOf(EntryLine(null, 3_000_00))),
        Entry("7", d(11, 4), EntryType.ADJUSTMENT, "cash", amount = -200_00, title = "Balance correction", lines = listOf(EntryLine(null, -200_00))),
        Entry("8", d(11, 10), EntryType.EXPENSE, "usd", amount = 10_00),
    )
    private val ledger = Ledger(accounts, categories, entries, "NPR")
    private val r = Reports(ledger, PeriodCalculator(CalendarMode.AD))
    private val octNov = DateRange(d(10, 1), d(11, 30))

    @Test fun otherCurrencyIsLeftOut() {
        assertEquals(1, ledger.skippedOtherCurrency)
        assertTrue("usd" !in ledger.accounts)
    }

    @Test fun totalsExcludeTransfersAndKeepAdjustmentsApart() {
        val t = r.totals(octNov)
        assertEquals(80_000_00, t.income)
        assertEquals(27_500_00, t.expense)
        assertEquals(-200_00, t.adjustments)
        assertEquals(52_500_00, t.net)
        assertEquals(1, t.incomeCount)
        assertEquals(4, t.expenseCount)
    }

    @Test fun runningNetAddsUpInMinusOutByDay() {
        val run = r.runningNet(DateRange(d(10, 1), d(10, 31)), until = d(10, 5))
        assertEquals(listOf(80_000_00L, 60_000_00L, 60_000_00L, 60_000_00L, 58_500_00L), run.map { it.second })
        assertEquals(d(10, 5), run.last().first)
        assertTrue(r.runningNet(DateRange(d(10, 1), d(10, 31)), until = d(9, 1)).isEmpty())
    }

    @Test fun periodHistoryListsEarlierPeriodsOldestFirst() {
        val h = r.periodHistory(PeriodType.MONTH, d(11, 20), 3)
        assertEquals(listOf(d(9, 1), d(10, 1), d(11, 1)), h.map { it.period.start })
        assertEquals(listOf(0L, 21_500_00L, 6_000_00L), h.map { it.expense })
        assertEquals(80_000_00L, h[1].income)
        // Periods before the entries that were read are left out.
        assertEquals(2, r.periodHistory(PeriodType.MONTH, d(11, 20), 3, from = d(10, 1)).size)
    }

    @Test fun incomeExpenseByMonth() {
        val b = r.incomeExpense(octNov, PeriodType.MONTH)
        assertEquals(2, b.size)
        assertEquals(80_000_00, b[0].income); assertEquals(21_500_00, b[0].expense)
        assertEquals(0, b[1].income); assertEquals(6_000_00, b[1].expense)
        assertEquals<Double?>(null, b[1].savingsRate)
    }

    @Test fun cashbookForOneAccountHasRunningBalance() {
        val cb = r.cashbook("cash", DateRange(d(10, 1), d(10, 31)))
        assertEquals(5_000_00, cb.opening)
        assertEquals(listOf(-1_500_00L, 10_000_00L), cb.rows.map { it.delta })
        assertEquals(13_500_00, cb.closing)
    }

    @Test fun cashbookForAllAccountsHidesInternalTransfers() {
        val cb = r.cashbook(null, DateRange(d(10, 1), d(10, 31)))
        assertTrue(cb.rows.none { it.entry.type == EntryType.TRANSFER })
        assertEquals(155_000_00, cb.opening)
        assertEquals(155_000_00 + 80_000_00 - 20_000_00 - 1_500_00, cb.closing)
    }

    @Test fun breakdownRollsUpAndDrillsDown() {
        val top = r.categoryBreakdown(octNov, income = false)
        assertEquals(listOf("rent", "food", null), top.map { it.categoryId })
        assertEquals(4_500_00, top.first { it.categoryId == "food" }.amount)
        val inFood = r.categoryBreakdown(octNov, income = false, parentId = "food")
        assertEquals(mapOf<String?, Long>("rest" to 3_000_00L, "veg" to 1_000_00L, "food" to 500_00L), inFood.associate { it.categoryId to it.amount })
        assertEquals("Food (general)", inFood.first { it.categoryId == "food" }.name)
        assertEquals(1.0, top.sumOf { it.share }, 1e-9)
    }

    @Test fun trendHasOtherBucket() {
        val t = r.categoryTrend(octNov, PeriodType.MONTH, topN = 1)
        assertEquals(listOf("Rent", "Other"), t.series.map { it.name })
        assertEquals(listOf(20_000_00L, 0L), t.series[0].values)
        assertEquals(listOf(1_500_00L, 6_000_00L), t.series[1].values)
    }

    @Test fun netWorthSplitsLiabilitiesAndLocked() {
        val w = r.worthAt(d(11, 30))
        // cash 5000-1500+10000-200 = 13300; bank 100000+80000-20000-10000 = 150000; ssf 50000; card -6000
        assertEquals(13_300_00 + 150_000_00 + 50_000_00, w.assets)
        assertEquals(6_000_00, w.liabilities)
        assertEquals(50_000_00, w.locked)
        assertEquals(w.net - 50_000_00, w.liquid)
        // A card is a liability but not a loan, so it stays in the figure without loans.
        assertEquals(0L, w.loans)
        assertEquals(w.net, w.withoutLoans)
    }

    @Test fun netWorthWithoutLoansLeavesOutOnlyLoanDebt() {
        val accts = listOf(LedgerAccount("bank", "Bank", "NPR", opening = 100_000_00),
            LedgerAccount("card", "Card", "NPR", opening = -5_000_00, liability = true),
            LedgerAccount("home", "Home loan", "NPR", opening = -2_500_000_00, liability = true, loan = true),
            LedgerAccount("lent", "Lent to Hari", "NPR", opening = 20_000_00, liability = true, loan = true))
        val w = Reports(Ledger(accts, categories, emptyList(), "NPR"), PeriodCalculator(CalendarMode.BS)).worthAt(d(11, 30))
        assertEquals(2_500_000_00L, w.loans)
        assertEquals(100_000_00L + 20_000_00 - 5_000_00 - 2_500_000_00, w.net)
        assertEquals(100_000_00L + 20_000_00 - 5_000_00, w.withoutLoans)
    }

    @Test fun payeesMergeCaseAndSpaces() {
        val p = r.topPayees(octNov)
        assertEquals(listOf("Landlord", "Bhatbhateni"), p.map { it.name })
        assertEquals(7_500_00, p[1].amount)
        assertEquals(3, p[1].count)
    }

    @Test fun dataQualityFindsUncategorisedAndDuplicates() {
        val q = r.dataQuality(octNov)
        assertEquals(listOf("6"), q.uncategorised.map { it.id })
        assertEquals(listOf("5" to "6"), q.possibleDuplicates.map { it.a.id to it.b.id })
        assertEquals(1, q.skippedOtherCurrency)
    }

    @Test fun yearSummaryInBsFiscalYear() {
        val bs = Reports(ledger, PeriodCalculator(CalendarMode.BS))
        val fy = PeriodCalculator(CalendarMode.BS).periodContaining(d(11, 1), PeriodType.FISCAL_YEAR).range
        assertEquals(BsDate(2083, 4, 1).toLocalDate(), fy.start)
        val y = bs.yearSummary(fy)
        assertEquals(12, y.months.size)
        assertEquals(80_000_00, y.totals.income)
        assertEquals("2", y.largestExpenses.first().id)
        assertEquals(27_500_00 / 2, y.averageMonthlyExpense) // two BS months with activity
    }

    // ---------- export ----------

    private val table = ReportTable("Expenses: Oct/Nov", listOf("Category", "Amount"), listOf(
        listOf(text("Food, misc"), num(BigDecimal("4500.00"))),
        listOf(text("=HYPERLINK(\"x\")"), num(BigDecimal("1.5"))),
        listOf(text("खाना <&>"), num(BigDecimal("-20"))),
    ), notes = listOf("Generated by Khutru"))

    @Test fun csvQuotesAndDefusesFormulas() {
        val s = CsvExport.toBytes(table).toString(Charsets.UTF_8).removePrefix("﻿")
        val lines = s.split("\r\n")
        assertEquals("Category,Amount", lines[0])
        assertEquals("\"Food, misc\",4500.00", lines[1])
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\",1.5", lines[2])
        assertEquals("खाना <&>,-20", lines[3])
    }

    @Test fun xlsxIsAValidWorkbook() {
        val parts = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(XlsxExport.toBytes(table))).use { z ->
            generateSequence { z.nextEntry }.forEach { e -> parts[e.name] = z.readBytes() }
        }
        assertTrue(parts.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/styles.xml")))
        val f = DocumentBuilderFactory.newInstance()
        parts.filterKeys { it.endsWith(".xml") || it.endsWith(".rels") }.forEach { (_, b) -> f.newDocumentBuilder().parse(ByteArrayInputStream(b)) }
        val sheet = parts.getValue("xl/worksheets/sheet1.xml").toString(Charsets.UTF_8)
        assertTrue("<v>4500.00</v>" in sheet)
        assertTrue("खाना &lt;&amp;&gt;" in sheet)
        assertTrue("Generated by Khutru" in sheet)
        assertEquals("Expenses  Oct Nov", Regex("""sheet name="([^"]+)"""").find(parts.getValue("xl/workbook.xml").toString(Charsets.UTF_8))!!.groupValues[1])
    }

    @Test fun columnNames() {
        assertEquals(listOf("A", "Z", "AA", "AZ", "BA"), listOf(0, 25, 26, 51, 52).map(XlsxExport::colName))
    }
}
