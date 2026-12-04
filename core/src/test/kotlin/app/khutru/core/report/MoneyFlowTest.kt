package app.khutru.core.report

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyFlowTest {
    private val day = LocalDate.of(2026, 8, 10)
    private val range = DateRange(LocalDate.of(2026, 7, 17), LocalDate.of(2027, 7, 16))
    private val cats = listOf(
        LedgerCategory("salary", null, "Salary", income = true), LedgerCategory("rent-in", null, "Rent received", income = true),
        LedgerCategory("food", null, "Food", income = false), LedgerCategory("veg", "food", "Vegetables", income = false),
        LedgerCategory("rent", null, "Rent", income = false), LedgerCategory("fun", null, "Fun", income = false),
    )
    private fun reports(vararg e: Entry) = Reports(Ledger(listOf(LedgerAccount("a", "A", "NPR")), cats, e.toList(), "NPR"), PeriodCalculator(CalendarMode.BS))
    private fun inc(id: String, cat: String, amt: Long) = Entry(id, day, EntryType.INCOME, "a", amount = amt, lines = listOf(EntryLine(cat, amt)))
    private fun exp(id: String, cat: String, amt: Long) = Entry(id, day, EntryType.EXPENSE, "a", amount = amt, lines = listOf(EntryLine(cat, amt)))

    @Test fun savingsBalanceTheTwoSides() {
        val f = reports(inc("1", "salary", 100_000), inc("2", "rent-in", 20_000), exp("3", "veg", 30_000), exp("4", "rent", 25_000))
            .moneyFlow(range)
        assertEquals(listOf("Salary" to 100_000L, "Rent received" to 20_000L), f.sources.map { it.name to it.amount })
        // Subcategories roll up into their top-level category; what is left over is saved.
        assertEquals(listOf("Food" to 30_000L, "Rent" to 25_000L, "Saved" to 65_000L), f.uses.map { it.name to it.amount })
        assertEquals(f.sources.sumOf { it.amount }, f.uses.sumOf { it.amount })
        assertEquals(65_000L, f.saved)
    }

    @Test fun overspendingDrawsOnSavingsAndSmallCategoriesGroup() {
        val f = reports(inc("1", "salary", 10_000), exp("2", "food", 9_000), exp("3", "rent", 4_000), exp("4", "fun", 500))
            .moneyFlow(range, maxUses = 2)
        assertEquals(listOf("Salary" to 10_000L, "From savings" to 3_500L), f.sources.map { it.name to it.amount })
        assertEquals(listOf("Food" to 9_000L, "Rent" to 4_000L, "Other" to 500L), f.uses.map { it.name to it.amount })
        assertEquals(f.total, f.uses.sumOf { it.amount })
    }
}
