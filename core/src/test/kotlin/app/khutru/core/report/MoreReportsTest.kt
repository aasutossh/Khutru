package app.khutru.core.report

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MoreReportsTest {
    private val cats = listOf(LedgerCategory("food", null, "Food", false), LedgerCategory("veg", "food", "Vegetables", false),
        LedgerCategory("rent", null, "Rent", false))
    private val accounts = listOf(LedgerAccount("cash", "Cash", "NPR"), LedgerAccount("bank", "Bank", "NPR"))
    private fun exp(id: String, day: LocalDate, acc: String, cat: String, amt: Long, title: String = "") =
        Entry(id, day, EntryType.EXPENSE, acc, amount = amt, title = title, lines = listOf(EntryLine(cat, amt)))
    // 2026-11-01 is a Sunday.
    private val sun = LocalDate.of(2026, 11, 1)
    private val r = Reports(Ledger(accounts, cats, listOf(
        exp("1", sun, "cash", "veg", 300, "Veg market"), exp("2", sun.plusDays(7), "cash", "veg", 100, "veg market"),
        exp("3", sun.plusDays(1), "bank", "rent", 20_000, "Rent"), exp("4", sun.plusDays(35), "cash", "food", 600, "Momo"),
    ), "NPR"), PeriodCalculator(CalendarMode.AD))
    private val range = DateRange(sun, sun.plusDays(41))

    @Test fun paidFromAccounts() {
        val a = r.spendByAccount(range)
        assertEquals(listOf("Bank" to 20_000L, "Cash" to 1_000L), a.map { it.name to it.amount })
        assertEquals(3, a[1].count)
    }

    @Test fun weekdaysAverageOverTheDaysInRange() {
        val w = r.spendByWeekday(range)
        assertEquals(DayOfWeek.SUNDAY, w.first().day)
        // Six Sundays in the range: 300 + 100 + 600 spent on them.
        assertEquals(6, w.first().days)
        assertEquals(1_000L, w.first().total)
        assertEquals(20_000L, w.first { it.day == DayOfWeek.MONDAY }.total)
    }

    @Test fun categoryMonthlyIncludesSubcategories() {
        val m = r.categoryMonthly(range, "food")
        assertEquals(listOf(400L, 600L), m.map { it.second })
        assertEquals(listOf("Veg market" to 400L, "Momo" to 600L).sortedByDescending { it.second },
            r.topTitlesIn(range, "food").map { it.name to it.amount })
    }
}
