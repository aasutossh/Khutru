package app.khutru.core.calendar

import java.time.LocalDate
import java.time.MonthDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FiscalYearTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun nepalFyFromAdDate() {
        val fy = FiscalYear.of(d("2025-12-01"))
        assertEquals("2082/83", fy.label)
        assertEquals(2082, fy.startYear)
        assertEquals(d("2025-07-17"), fy.start) // 1 Shrawan 2082
        assertEquals(d("2026-07-16"), fy.endInclusive) // 32 Asar 2083 is the last day
        assertEquals(BsDate(2083, 3, 32), fy.endInclusive.toBsDate())
        assertEquals(365, fy.lengthInDays)
    }

    @Test fun nepalFyBoundaries() {
        assertEquals("2081/82", FiscalYear.of(BsDate(2082, 3, 32)).label)
        assertEquals("2082/83", FiscalYear.of(BsDate(2082, 4, 1)).label)
        assertEquals("2081/82", FiscalYear.of(BsDate(2082, 1, 1)).label)
        assertEquals("2081/82", FiscalYear.of(d("2025-07-16")).label)
        assertEquals("2082/83", FiscalYear.of(d("2025-07-17")).label)
        assertEquals("2083/84", FiscalYear.of(d("2026-12-03")).label)
        assertEquals("2099/00", FiscalYear(2099, FiscalYearStart.NepalBs).label)
        assertEquals("2000/01", FiscalYear.of(BsDate(2000, 5, 1)).label)
    }

    @Test fun nepalFyNavigationIsContiguous() {
        var fy = FiscalYear(1970, FiscalYearStart.NepalBs)
        while (fy.startYear < 2099) {
            val next = fy.next()
            assertEquals(fy.endInclusive.plusDays(1), next.start)
            assertEquals(fy, next.previous())
            fy = next
        }
        assertFailsWith<IllegalArgumentException> { FiscalYear(2100, FiscalYearStart.NepalBs) }
        assertFailsWith<IllegalArgumentException> { FiscalYear.of(BsDate(1970, 3, 1)) }
    }

    @Test fun containsAndRange() {
        val fy = FiscalYear(2082, FiscalYearStart.NepalBs)
        assertTrue(d("2025-07-17") in fy)
        assertTrue(d("2026-07-16") in fy)
        assertFalse(d("2026-07-17") in fy)
        assertEquals(DateRange(fy.start, fy.endInclusive), fy.range)
    }

    @Test fun gregorianCalendarYear() {
        val fy = FiscalYear.of(d("2025-06-30"), FiscalYearStart.Gregorian.CALENDAR_YEAR)
        assertEquals("2025", fy.label)
        assertEquals(d("2025-01-01"), fy.start)
        assertEquals(d("2025-12-31"), fy.endInclusive)
    }

    @Test fun gregorianAprilStart() {
        val cfg = FiscalYearStart.Gregorian(MonthDay.of(4, 1))
        val fy = FiscalYear.of(d("2026-03-31"), cfg)
        assertEquals("2025/26", fy.label)
        assertEquals(d("2025-04-01"), fy.start)
        assertEquals(d("2026-03-31"), fy.endInclusive)
        assertEquals("2026/27", FiscalYear.of(d("2026-04-01"), cfg).label)
        assertEquals("1999/00", FiscalYear(1999, cfg).label)
    }

    @Test fun gregorianOddStart() {
        val cfg = FiscalYearStart.Gregorian(MonthDay.of(7, 16))
        val fy = FiscalYear.of(d("2025-07-15"), cfg)
        assertEquals(d("2024-07-16"), fy.start)
        assertEquals(d("2025-07-15"), fy.endInclusive)
        assertFailsWith<IllegalArgumentException> { FiscalYearStart.Gregorian(MonthDay.of(2, 29)) }
    }
}
