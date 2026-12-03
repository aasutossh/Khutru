package app.khutru.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BsCalendarTest {
    private fun d(s: String) = LocalDate.parse(s)

    // Anchors cross-checked against nepali-date-converter, bikram-sambat, nepali-datetime and
    // nepalicalendar.rat32.com (Information Department based calendar).
    private val anchors = listOf(
        BsDate(1970, 1, 1) to d("1913-04-13"),
        BsDate(2000, 1, 1) to d("1943-04-14"),
        BsDate(2027, 12, 31) to d("1971-04-13"),
        BsDate(2045, 9, 10) to d("1988-12-24"),
        BsDate(2050, 6, 15) to d("1993-10-01"),
        BsDate(2062, 2, 1) to d("2005-05-14"),
        BsDate(2063, 4, 1) to d("2006-07-17"),
        BsDate(2070, 1, 1) to d("2013-04-14"),
        BsDate(2081, 1, 1) to d("2024-04-13"),
        BsDate(2081, 4, 1) to d("2024-07-16"),
        BsDate(2082, 1, 1) to d("2025-04-14"),
        BsDate(2082, 4, 1) to d("2025-07-17"),
        BsDate(2082, 4, 15) to d("2025-07-31"),
        BsDate(2083, 1, 1) to d("2026-04-14"),
        BsDate(2083, 8, 17) to d("2026-12-03"),
        BsDate(2090, 12, 30) to d("2034-04-13"),
    )

    @Test fun anchorsBothWays() {
        for ((bs, ad) in anchors) {
            assertEquals(ad, bs.toLocalDate(), "BS $bs -> AD")
            assertEquals(bs, BsDate.fromLocalDate(ad), "AD $ad -> BS")
        }
    }

    @Test fun weekdays() {
        assertEquals(DayOfWeek.WEDNESDAY, BsDate(2000, 1, 1).dayOfWeek)
        assertEquals(DayOfWeek.SATURDAY, BsDate(2081, 1, 1).dayOfWeek)
        assertEquals(DayOfWeek.MONDAY, BsDate(2082, 1, 1).dayOfWeek)
        assertEquals(DayOfWeek.THURSDAY, BsDate(2083, 8, 17).dayOfWeek)
    }

    @Test fun roundTripEveryDayInRange() {
        var expected = BsDate.MIN
        var epochDay = BsDate.MIN.toEpochDay()
        val lastEpochDay = BsDate.MAX.toEpochDay()
        var count = 0
        while (epochDay <= lastEpochDay) {
            val date = LocalDate.ofEpochDay(epochDay)
            val bs = date.toBsDate()
            assertEquals(expected, bs, "AD $date")
            assertEquals(date, bs.toLocalDate())
            count++
            epochDay++
            expected = if (expected == BsDate.MAX) expected else nextDay(expected)
        }
        val totalDays = (BsCalendar.MIN_YEAR..BsCalendar.MAX_YEAR).sumOf { BsCalendar.daysInYear(it) }
        assertEquals(totalDays, count)
    }

    private fun nextDay(d: BsDate): BsDate = when {
        d.day < d.lengthOfMonth() -> BsDate(d.year, d.month, d.day + 1)
        d.month < 12 -> BsDate(d.year, d.month + 1, 1)
        else -> BsDate(d.year + 1, 1, 1)
    }

    @Test fun supportedRange() {
        assertEquals(1970, BsCalendar.MIN_YEAR)
        assertEquals(2100, BsCalendar.MAX_YEAR)
        assertEquals(d("1913-04-13"), BsCalendar.MIN_AD)
        assertEquals(BsDate.MAX.toLocalDate(), BsCalendar.MAX_AD)
        assertTrue(BsCalendar.isSupported(d("2025-01-01")))
        assertTrue(!BsCalendar.isSupported(d("1913-04-12")))
        assertTrue(!BsCalendar.isSupported(BsCalendar.MAX_AD.plusDays(1)))
        assertFailsWith<IllegalArgumentException> { d("1913-04-12").toBsDate() }
        assertFailsWith<IllegalArgumentException> { BsCalendar.MAX_AD.plusDays(1).toBsDate() }
    }

    @Test fun monthLengthsAreSane() {
        for (y in BsCalendar.MIN_YEAR..BsCalendar.MAX_YEAR) {
            val lengths = (1..12).map { BsCalendar.daysInMonth(y, it) }
            assertTrue(lengths.all { it in 29..32 }, "$y $lengths")
            // 2096 is 364 days in both sources that cover it (documented anomaly in BsCalendar).
            val expectedLengths = if (y == 2096) 364..364 else 365..366
            assertTrue(BsCalendar.daysInYear(y) in expectedLengths, "$y ${BsCalendar.daysInYear(y)}")
            // Baisakh 1 always falls on AD April 12..15.
            val newYear = BsDate(y, 1, 1).toLocalDate()
            assertEquals(4, newYear.monthValue)
            assertTrue(newYear.dayOfMonth in 12..15, "$y -> $newYear")
        }
    }

    @Test fun knownMonthLengths() {
        assertEquals(listOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), (1..12).map { BsCalendar.daysInMonth(2082, it) })
        assertEquals(listOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), (1..12).map { BsCalendar.daysInMonth(2081, it) })
        // 2062 Baisakh/Jestha = 30/32 (majority of sources and rat32), not 31/31.
        assertEquals(30, BsCalendar.daysInMonth(2062, 1))
        assertEquals(32, BsCalendar.daysInMonth(2062, 2))
    }

    @Test fun invalidDates() {
        assertFailsWith<IllegalArgumentException> { BsDate(2082, 0, 1) }
        assertFailsWith<IllegalArgumentException> { BsDate(2082, 13, 1) }
        assertFailsWith<IllegalArgumentException> { BsDate(2082, 1, 0) }
        assertFailsWith<IllegalArgumentException> { BsDate(2082, 4, 32) } // Shrawan 2082 has 31 days
        assertFailsWith<IllegalArgumentException> { BsDate(1969, 12, 1) }
        assertFailsWith<IllegalArgumentException> { BsDate(2101, 1, 1) }
        assertFailsWith<IllegalArgumentException> { BsCalendar.daysInMonth(2101, 1) }
    }

    @Test fun arithmetic() {
        val d = BsDate(2082, 3, 32)
        assertEquals(BsDate(2082, 4, 1), d.plusDays(1))
        assertEquals(BsDate(2082, 3, 31), d.plusDays(-1))
        assertEquals(BsDate(2082, 4, 31), d.plusMonths(1)) // clamped
        assertEquals(BsDate(2083, 3, 32), d.plusMonths(12))
        assertEquals(BsDate(2081, 12, 31), BsDate(2082, 1, 31).plusMonths(-1))
        assertEquals(BsDate(2081, 3, 31), d.plusYears(-1)) // 2081 Asar has 31 days
        assertEquals(1, BsDate(2082, 1, 1).dayOfYear)
        assertEquals(365, BsDate(2082, 12, 30).dayOfYear)
        assertEquals(BsDate(2082, 12, 30), BsDate(2082, 12, 1).lastDayOfMonth())
        assertTrue(BsDate(2082, 1, 2) > BsDate(2082, 1, 1))
        assertTrue(BsDate(2081, 12, 30) < BsDate(2082, 1, 1))
    }

    @Test fun parseAndToString() {
        assertEquals("2082-04-15", BsDate(2082, 4, 15).toString())
        assertEquals(BsDate(2082, 4, 15), BsDate.parse("2082-04-15"))
        assertEquals(BsDate(2082, 4, 15), BsDate.parse("२०८२/०४/१५"))
        assertFailsWith<IllegalArgumentException> { BsDate.parse("2082-04") }
        assertFailsWith<IllegalArgumentException> { BsDate.parse("2082-xx-01") }
    }
}
