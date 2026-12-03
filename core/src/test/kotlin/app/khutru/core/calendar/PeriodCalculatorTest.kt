package app.khutru.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.MonthDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PeriodCalculatorTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun bs(y: Int, m: Int, day: Int) = BsDate(y, m, day).toLocalDate()
    private fun r(a: String, b: String) = DateRange(d(a), d(b))

    private val bsCalc = PeriodCalculator(CalendarMode.BS)
    private val adCalc = PeriodCalculator(CalendarMode.AD)
    private val today = d("2026-12-03") // 17 Mangsir 2083, Thursday

    @Test fun bsPresets() {
        assertEquals(DateRange.single(today), bsCalc.resolve(RangePreset.TODAY, today))
        assertEquals(DateRange.single(d("2026-12-02")), bsCalc.resolve(RangePreset.YESTERDAY, today))
        assertEquals(r("2026-11-29", "2026-12-05"), bsCalc.resolve(RangePreset.THIS_WEEK, today))
        assertEquals(r("2026-11-22", "2026-11-28"), bsCalc.resolve(RangePreset.LAST_WEEK, today))
        // Mangsir 2083 has 29 days, Kartik 2083 has 30.
        assertEquals(DateRange(bs(2083, 8, 1), bs(2083, 8, 29)), bsCalc.resolve(RangePreset.THIS_MONTH, today))
        assertEquals(r("2026-11-17", "2026-12-15"), bsCalc.resolve(RangePreset.THIS_MONTH, today))
        assertEquals(DateRange(bs(2083, 7, 1), bs(2083, 7, 30)), bsCalc.resolve(RangePreset.LAST_MONTH, today))
        // Fiscal quarters: Shrawan-Asoj, Kartik-Poush, Magh-Chaitra, Baisakh-Asar.
        assertEquals(DateRange(bs(2083, 7, 1), bs(2083, 9, 30)), bsCalc.resolve(RangePreset.THIS_QUARTER, today))
        assertEquals(DateRange(bs(2083, 4, 1), bs(2083, 6, 31)), bsCalc.resolve(RangePreset.LAST_QUARTER, today))
        assertEquals(FiscalYear(2083, FiscalYearStart.NepalBs).range, bsCalc.resolve(RangePreset.THIS_FISCAL_YEAR, today))
        assertEquals(r("2025-07-17", "2026-07-16"), bsCalc.resolve(RangePreset.LAST_FISCAL_YEAR, today))
        assertEquals(r("2026-04-14", "2027-04-13"), bsCalc.resolve(RangePreset.THIS_YEAR, today))
        assertEquals(r("2025-04-14", "2026-04-13"), bsCalc.resolve(RangePreset.LAST_YEAR, today))
    }

    @Test fun adPresets() {
        assertEquals(r("2026-12-01", "2026-12-31"), adCalc.resolve(RangePreset.THIS_MONTH, today))
        assertEquals(r("2026-11-01", "2026-11-30"), adCalc.resolve(RangePreset.LAST_MONTH, today))
        assertEquals(r("2026-10-01", "2026-12-31"), adCalc.resolve(RangePreset.THIS_QUARTER, today))
        assertEquals(r("2026-07-01", "2026-09-30"), adCalc.resolve(RangePreset.LAST_QUARTER, today))
        assertEquals(r("2026-01-01", "2026-12-31"), adCalc.resolve(RangePreset.THIS_FISCAL_YEAR, today))
        assertEquals(r("2025-01-01", "2025-12-31"), adCalc.resolve(RangePreset.LAST_YEAR, today))
    }

    @Test fun adWithAprilFiscalYearAndMondayWeeks() {
        val calc = PeriodCalculator(CalendarMode.AD, DayOfWeek.MONDAY, FiscalYearStart.Gregorian(MonthDay.of(4, 1)))
        assertEquals(r("2026-11-30", "2026-12-06"), calc.resolve(RangePreset.THIS_WEEK, today))
        assertEquals(r("2026-10-01", "2026-12-31"), calc.resolve(RangePreset.THIS_QUARTER, today))
        assertEquals(r("2026-04-01", "2026-06-30"), calc.periodContaining(d("2026-05-10"), PeriodType.QUARTER).range)
        assertEquals(r("2026-01-01", "2026-03-31"), calc.periodContaining(d("2026-03-31"), PeriodType.QUARTER).range)
        assertEquals(r("2026-04-01", "2027-03-31"), calc.resolve(RangePreset.THIS_FISCAL_YEAR, today))
        assertEquals(r("2025-04-01", "2026-03-31"), calc.resolve(RangePreset.LAST_FISCAL_YEAR, today))
    }

    @Test fun adModeWithNepalFiscalYear() {
        val calc = PeriodCalculator(CalendarMode.AD, fiscalYearStart = FiscalYearStart.NepalBs)
        assertEquals(r("2026-07-17", "2027-07-16"), calc.resolve(RangePreset.THIS_FISCAL_YEAR, today))
        assertEquals(r("2026-10-01", "2026-12-31"), calc.resolve(RangePreset.THIS_QUARTER, today))
    }

    @Test fun bsMonthBucketsOverFiscalYear() {
        val fy = FiscalYear(2082, FiscalYearStart.NepalBs).range
        val months = bsCalc.buckets(fy, PeriodType.MONTH)
        assertEquals(12, months.size)
        assertEquals(fy.start, months.first().start)
        assertEquals(fy.endInclusive, months.last().endInclusive)
        assertEquals(fy.days, months.sumOf { bsCalc.daysIn(it) })
        assertEquals(
            listOf(31, 31, 31, 30, 29, 30, 29, 30, 30, 31, 31, 32),
            months.map { bsCalc.daysIn(it) },
        )
        for ((a, b) in months.zipWithNext()) assertEquals(a.endInclusive.plusDays(1), b.start)
        assertEquals((4..12).map { 2082 to it } + (1..3).map { 2083 to it }, months.map { it.start.toBsDate().let { b -> b.year to b.month } })
    }

    @Test fun bucketsClipAndOtherTypes() {
        val range = r("2026-11-20", "2026-12-20")
        val unclipped = bsCalc.buckets(range, PeriodType.MONTH)
        assertEquals(listOf(bs(2083, 8, 1), bs(2083, 9, 1)), unclipped.map { it.start })
        val clipped = bsCalc.buckets(range, PeriodType.MONTH, clip = true)
        assertEquals(range.start, clipped.first().start)
        assertEquals(range.endInclusive, clipped.last().endInclusive)
        assertEquals(range.days, clipped.sumOf { it.days })

        assertEquals(31, bsCalc.buckets(range, PeriodType.DAY).size)
        val weeks = bsCalc.buckets(range, PeriodType.WEEK)
        assertTrue(weeks.all { it.days == 7 && it.start.dayOfWeek == DayOfWeek.SUNDAY })
        assertEquals(6, weeks.size) // Sundays Nov 15 .. Dec 20
        assertEquals(d("2026-11-15"), weeks.first().start)
        assertEquals(1, bsCalc.buckets(range, PeriodType.FISCAL_YEAR).size)
        assertEquals(1, bsCalc.buckets(range, PeriodType.YEAR).size)
        assertEquals(4, adCalc.buckets(r("2025-01-01", "2025-12-31"), PeriodType.QUARTER).size)
    }

    @Test fun nextAndPrevious() {
        val m = bsCalc.periodContaining(today, PeriodType.MONTH)
        assertEquals(DateRange(bs(2083, 9, 1), bs(2083, 9, 30)), bsCalc.next(m).range)
        assertEquals(DateRange(bs(2083, 7, 1), bs(2083, 7, 30)), bsCalc.previous(m).range)
        val y = bsCalc.periodContaining(bs(2082, 1, 1), PeriodType.YEAR)
        assertEquals(bs(2081, 1, 1), bsCalc.previous(y).start)
    }

    @Test fun previousPeriod() {
        // Whole BS month -> previous whole BS month (different length).
        assertEquals(
            DateRange(bs(2083, 7, 1), bs(2083, 7, 30)),
            bsCalc.previousPeriod(DateRange(bs(2083, 8, 1), bs(2083, 8, 29))),
        )
        // Two whole BS months -> the two before.
        assertEquals(
            DateRange(bs(2083, 6, 1), bs(2083, 7, 30)),
            bsCalc.previousPeriod(DateRange(bs(2083, 8, 1), bs(2083, 9, 30))),
        )
        // Fiscal year -> previous fiscal year.
        assertEquals(FiscalYear(2081, FiscalYearStart.NepalBs).range, bsCalc.previousPeriod(FiscalYear(2082, FiscalYearStart.NepalBs).range))
        // Arbitrary range -> same number of days before.
        assertEquals(r("2026-11-23", "2026-12-02"), bsCalc.previousPeriod(r("2026-12-03", "2026-12-12")))
        // AD whole month February -> January.
        assertEquals(r("2026-01-01", "2026-01-31"), adCalc.previousPeriod(r("2026-02-01", "2026-02-28")))
    }

    @Test fun samePeriodLastYear() {
        // Mangsir 2083 -> Mangsir 2082.
        assertEquals(
            DateRange(bs(2082, 8, 1), bs(2082, 8, 29)),
            bsCalc.samePeriodLastYear(DateRange(bs(2083, 8, 1), bs(2083, 8, 29))),
        )
        assertEquals(r("2025-11-17", "2025-12-15"), bsCalc.samePeriodLastYear(r("2026-11-17", "2026-12-15")))
        // Whole Asar 2082 (32 days) -> whole Asar 2081 (31 days).
        assertEquals(
            DateRange(bs(2081, 3, 1), bs(2081, 3, 31)),
            bsCalc.samePeriodLastYear(DateRange(bs(2082, 3, 1), bs(2082, 3, 32))),
        )
        // Partial range ending on 32 Asar clamps to 31 Asar.
        assertEquals(
            DateRange(bs(2081, 3, 20), bs(2081, 3, 31)),
            bsCalc.samePeriodLastYear(DateRange(bs(2082, 3, 20), bs(2082, 3, 32))),
        )
        assertEquals(FiscalYear(2082, FiscalYearStart.NepalBs).range, bsCalc.samePeriodLastYear(FiscalYear(2083, FiscalYearStart.NepalBs).range))
        // AD: leap day clamps.
        assertEquals(r("2023-02-10", "2023-02-28"), adCalc.samePeriodLastYear(r("2024-02-10", "2024-02-29")))
        assertEquals(r("2023-02-01", "2023-02-28"), adCalc.samePeriodLastYear(r("2024-02-01", "2024-02-29")))
    }

    @Test fun customAndDateRange() {
        assertEquals(r("2026-01-01", "2026-01-10"), bsCalc.custom(d("2026-01-10"), d("2026-01-01")))
        assertEquals(10, r("2026-01-01", "2026-01-10").days)
        assertEquals(10, r("2026-01-01", "2026-01-10").toList().size)
        assertEquals(null, r("2026-01-01", "2026-01-10").intersect(r("2026-01-11", "2026-01-12")))
        assertFailsWith<IllegalArgumentException> { r("2026-01-02", "2026-01-01") }
    }

    @Test fun daysInBsMonthsVary() {
        val lengths = (1..12).map { bsCalc.daysIn(bsCalc.periodContaining(bs(2081, it, 1), PeriodType.MONTH)) }
        assertEquals(listOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), lengths)
    }
}
