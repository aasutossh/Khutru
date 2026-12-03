package app.khutru.core.budget

import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BudgetCalculatorTest {
    private val nov = BudgetSpec(BudgetPeriod.MONTH, CalendarMode.AD, amount = 30_000_00)
    private fun d(day: Int) = LocalDate.of(2026, 11, day)

    @Test fun adMonthRangeAndEvenPace() {
        val p = BudgetCalculator.progress(nov, listOf(Spend(d(1), "food", 10_000_00), Spend(d(10), "rent", 5_000_00)), d(15))
        assertEquals(LocalDate.of(2026, 11, 1), p.range.start)
        assertEquals(LocalDate.of(2026, 11, 30), p.range.endInclusive)
        assertEquals(15_000_00, p.spent)
        assertEquals(15_000_00, p.remaining)
        assertEquals(0.5, p.elapsedFraction)
        assertEquals(15_000_00, p.expectedByNow)
        assertEquals(30_000_00, p.projected)
        assertEquals(16, p.daysLeft) // 15th..30th
        assertEquals(15_000_00 / 16, p.dailyAllowance)
        assertEquals(BudgetStatus.ON_TRACK, p.status)
    }

    @Test fun fastSpendingIsAtRiskThenOver() {
        val risk = BudgetCalculator.progress(nov, listOf(Spend(d(2), null, 20_000_00)), d(10))
        assertEquals(BudgetStatus.AT_RISK, risk.status)
        val over = BudgetCalculator.progress(nov, listOf(Spend(d(2), null, 31_000_00)), d(10))
        assertEquals(BudgetStatus.OVER, over.status)
        assertEquals(-1_000_00, over.remaining)
        assertEquals(0, over.dailyAllowance)
    }

    @Test fun earlyDaysAreNotFlagged() {
        // Day 2 of 30: projection is noise, stay ON_TRACK until 20% elapsed.
        assertEquals(BudgetStatus.ON_TRACK, BudgetCalculator.progress(nov, listOf(Spend(d(1), null, 5_000_00)), d(2)).status)
    }

    @Test fun categoryFilterAndOutOfRangeIgnored() {
        val spec = nov.copy(categoryIds = setOf("food"))
        val p = BudgetCalculator.progress(spec, listOf(
            Spend(d(3), "food", 100_00), Spend(d(3), "rent", 9_000_00), Spend(LocalDate.of(2026, 10, 31), "food", 500_00),
        ), d(20))
        assertEquals(100_00, p.spent)
        assertEquals(mapOf<String?, Long>("food" to 100_00), p.byCategory)
    }

    @Test fun bsMonthFollowsNepaliMonth() {
        val spec = BudgetSpec(BudgetPeriod.MONTH, CalendarMode.BS, amount = 1_000_00)
        val today = BsDate(2082, 8, 10).toLocalDate()
        val p = BudgetCalculator.progress(spec, emptyList(), today)
        assertEquals(BsDate(2082, 8, 1).toLocalDate(), p.range.start)
        assertEquals(BsDate(2082, 8, 1).let { it.plusMonths(1).toLocalDate().minusDays(1) }, p.range.endInclusive)
    }

    @Test fun fiscalYearStartsShrawan() {
        val spec = BudgetSpec(BudgetPeriod.FISCAL_YEAR, CalendarMode.BS, amount = 1)
        val p = BudgetCalculator.progress(spec, emptyList(), BsDate(2082, 8, 10).toLocalDate())
        assertEquals(BsDate(2082, 4, 1).toLocalDate(), p.range.start)
        assertEquals(BsDate(2083, 4, 1).toLocalDate().minusDays(1), p.range.endInclusive)
    }

    @Test fun festivalEventBeforeDuringAfter() {
        val dashain = BudgetSpec(BudgetPeriod.EVENT, CalendarMode.BS, amount = 50_000_00,
            eventStart = LocalDate.of(2027, 10, 1), eventEnd = LocalDate.of(2027, 10, 10))
        assertEquals(BudgetStatus.NOT_STARTED, BudgetCalculator.progress(dashain, emptyList(), LocalDate.of(2027, 9, 20)).status)
        val during = BudgetCalculator.progress(dashain, listOf(Spend(LocalDate.of(2027, 10, 2), "gifts", 10_000_00)), LocalDate.of(2027, 10, 5))
        assertEquals(6, during.daysLeft)
        assertEquals(BudgetStatus.ON_TRACK, during.status)
        val after = BudgetCalculator.progress(dashain, listOf(Spend(LocalDate.of(2027, 10, 2), "gifts", 10_000_00)), LocalDate.of(2027, 11, 1))
        assertEquals(BudgetStatus.ENDED, after.status)
        assertEquals(0, after.daysLeft)
    }

    @Test fun eventNeedsValidDates() {
        assertFailsWith<IllegalArgumentException> {
            BudgetCalculator.rangeFor(BudgetSpec(BudgetPeriod.EVENT, CalendarMode.AD, 1, eventStart = d(5), eventEnd = d(1)), d(1))
        }
    }

    @Test fun refundLinesReduceSpend() {
        val p = BudgetCalculator.progress(nov, listOf(Spend(d(3), "food", 1_000_00), Spend(d(4), "food", -200_00)), d(20))
        assertEquals(800_00, p.spent)
    }
}
