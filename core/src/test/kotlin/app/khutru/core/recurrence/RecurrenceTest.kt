package app.khutru.core.recurrence

import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.toBsDate
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecurrenceTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun bs(y: Int, m: Int, day: Int) = BsDate(y, m, day).toLocalDate()

    @Test fun dailyEveryDay() {
        val r = RecurrenceRule(Frequency.DAILY, anchor = d("2025-01-30"))
        assertEquals(
            listOf(d("2025-01-30"), d("2025-01-31"), d("2025-02-01")),
            Recurrence.occurrences(r, d("2025-01-01"), d("2025-02-01")),
        )
    }

    @Test fun customDaysEveryTenDaysSkipsAheadWithoutDrift() {
        val r = RecurrenceRule(Frequency.CUSTOM_DAYS, anchor = d("2025-01-01"), interval = 10)
        assertEquals(listOf(d("2025-03-02"), d("2025-03-12")), Recurrence.occurrences(r, d("2025-02-25"), d("2025-03-15")))
        assertEquals(d("2025-01-11"), Recurrence.nextAfter(r, d("2025-01-01")))
        assertEquals(d("2025-01-01"), Recurrence.nextAfter(r, d("2024-06-01")))
        assertEquals(d("2025-01-21"), Recurrence.nextAfter(r, d("2025-01-12")))
    }

    @Test fun dailyWithCountAndFromAfterAnchor() {
        val r = RecurrenceRule(Frequency.DAILY, anchor = d("2025-01-01"), interval = 2, count = 3)
        // occurrences: Jan 1, 3, 5
        assertEquals(listOf(d("2025-01-03"), d("2025-01-05")), Recurrence.occurrences(r, d("2025-01-02"), d("2025-12-31")))
        assertNull(Recurrence.nextAfter(r, d("2025-01-05")))
    }

    @Test fun monthlyAdClampsWithoutDrift() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-01-31"))
        assertEquals(
            listOf(d("2025-01-31"), d("2025-02-28"), d("2025-03-31"), d("2025-04-30"), d("2025-05-31")),
            Recurrence.occurrences(r, d("2025-01-01"), d("2025-05-31")),
        )
        assertEquals(d("2024-02-29"), Recurrence.nextAfter(r.copy(anchor = d("2024-01-31")), d("2024-01-31")))
        assertEquals(d("2025-03-31"), Recurrence.nextAfter(r, d("2025-02-28")))
    }

    @Test fun monthlyIntervalThree() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-11-30"), interval = 3)
        assertEquals(
            listOf(d("2025-11-30"), d("2026-02-28"), d("2026-05-30"), d("2026-08-30")),
            Recurrence.occurrences(r, d("2025-01-01"), d("2026-09-01")),
        )
    }

    @Test fun monthlyBsKeepsBsDayAndClampsDay32() {
        // 2082 Asar has 32 days; an anchor on 32 Asar clamps in shorter months and returns to 32 when possible.
        val anchor = BsDate(2082, 3, 32)
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = anchor.toLocalDate(), calendar = CalendarMode.BS)
        val got = Recurrence.series(r).take(14).map { it.toBsDate() }.toList()
        assertEquals(anchor, got[0])
        for ((k, date) in got.withIndex()) {
            val expectedMonth = anchor.plusMonths(k.toLong())
            assertEquals(expectedMonth.year to expectedMonth.month, date.year to date.month)
            assertEquals(minOf(32, date.lengthOfMonth()), date.day, "occurrence $k = $date")
        }
        // Shrawan 2082 has 31 days, and 2083 Asar has 32 again: back on day 32, no drift.
        assertEquals(BsDate(2082, 4, 31), got[1])
        assertEquals(BsDate(2083, 3, 32), got[12])
    }

    @Test fun monthlyBsOn15th() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = bs(2082, 1, 15), calendar = CalendarMode.BS)
        val got = Recurrence.occurrences(r, bs(2082, 1, 1), bs(2082, 12, 30)).map { it.toBsDate() }
        assertEquals((1..12).map { BsDate(2082, it, 15) }, got)
    }

    @Test fun monthlyBsDiffersFromAd() {
        val anchor = bs(2082, 4, 1)
        val bsRule = RecurrenceRule(Frequency.MONTHLY, anchor = anchor, calendar = CalendarMode.BS)
        val adRule = bsRule.copy(calendar = CalendarMode.AD)
        assertEquals(BsDate(2082, 5, 1).toLocalDate(), Recurrence.nextAfter(bsRule, anchor))
        assertEquals(anchor.plusMonths(1), Recurrence.nextAfter(adRule, anchor))
    }

    @Test fun yearlyAdLeapDay() {
        val r = RecurrenceRule(Frequency.YEARLY, anchor = d("2024-02-29"))
        assertEquals(
            listOf(d("2024-02-29"), d("2025-02-28"), d("2026-02-28"), d("2027-02-28"), d("2028-02-29")),
            Recurrence.occurrences(r, d("2024-01-01"), d("2028-12-31")),
        )
    }

    @Test fun yearlyBsFestival() {
        // A yearly BS rule stays on the same BS date even though the AD date moves.
        val r = RecurrenceRule(Frequency.YEARLY, anchor = bs(2080, 1, 1), calendar = CalendarMode.BS)
        val got = Recurrence.occurrences(r, d("2023-01-01"), d("2026-12-31"))
        assertEquals(listOf(bs(2080, 1, 1), bs(2081, 1, 1), bs(2082, 1, 1), bs(2083, 1, 1)), got)
        assertEquals(d("2024-04-13"), got[1])
        assertEquals(d("2025-04-14"), got[2])
    }

    @Test fun yearlyBsStopsAtEndOfTable() {
        val r = RecurrenceRule(Frequency.YEARLY, anchor = bs(2098, 1, 1), calendar = CalendarMode.BS)
        assertEquals(3, Recurrence.series(r).count())
        assertNull(Recurrence.nextAfter(r, bs(2100, 1, 1)))
    }

    @Test fun weeklyDefaultsToAnchorWeekday() {
        val r = RecurrenceRule(Frequency.WEEKLY, anchor = d("2025-01-01")) // Wednesday
        assertEquals(
            listOf(d("2025-01-01"), d("2025-01-08"), d("2025-01-15")),
            Recurrence.occurrences(r, d("2024-12-01"), d("2025-01-20")),
        )
    }

    @Test fun weeklyByWeekdaysEveryTwoWeeks() {
        // Anchor Wed 2025-01-01; Sunday-start week is Dec 29 .. Jan 4. Mon+Fri every 2 weeks.
        val r = RecurrenceRule(
            Frequency.WEEKLY, anchor = d("2025-01-01"), interval = 2,
            weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
        )
        assertEquals(
            listOf(d("2025-01-03"), d("2025-01-13"), d("2025-01-17"), d("2025-01-27"), d("2025-01-31")),
            Recurrence.occurrences(r, d("2024-12-01"), d("2025-02-01")),
        )
    }

    @Test fun weeklyWeekStartChangesBiweeklyGrouping() {
        // Anchor Sat 2025-01-04, weekdays Sun+Sat, every 2 weeks.
        val base = RecurrenceRule(
            Frequency.WEEKLY, anchor = d("2025-01-04"), interval = 2,
            weekdays = setOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY),
        )
        // Sunday-start weeks: anchor week Dec 29..Jan 4 -> Jan 4, then Jan 12..18 -> Jan 12, Jan 18.
        assertEquals(
            listOf(d("2025-01-04"), d("2025-01-12"), d("2025-01-18")),
            Recurrence.occurrences(base, d("2025-01-01"), d("2025-01-20")),
        )
        // Monday-start weeks: anchor week Dec 30..Jan 5 -> Jan 4, Jan 5, then Jan 13..19 -> Jan 18, Jan 19.
        assertEquals(
            listOf(d("2025-01-04"), d("2025-01-05"), d("2025-01-18"), d("2025-01-19")),
            Recurrence.occurrences(base.copy(weekStart = DayOfWeek.MONDAY), d("2025-01-01"), d("2025-01-20")),
        )
    }

    @Test fun weeklyCountIncludesOnlyFromAnchor() {
        val r = RecurrenceRule(
            Frequency.WEEKLY, anchor = d("2025-01-01"), count = 3,
            weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        )
        assertEquals(listOf(d("2025-01-01"), d("2025-01-06"), d("2025-01-08")), Recurrence.series(r).toList())
    }

    @Test fun endDateIsInclusive() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-01-15"), endDate = d("2025-04-15"))
        assertEquals(4, Recurrence.series(r).count())
        assertNull(Recurrence.nextAfter(r, d("2025-04-15")))
        assertEquals(d("2025-04-15"), Recurrence.nextAfter(r, d("2025-04-14")))
    }

    @Test fun countLimitsMonthly() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-01-15"), count = 2)
        assertEquals(listOf(d("2025-01-15"), d("2025-02-15")), Recurrence.occurrences(r, d("2020-01-01"), d("2030-01-01")))
    }

    @Test fun nothingBeforeAnchor() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-06-10"))
        assertTrue(Recurrence.occurrences(r, d("2025-01-01"), d("2025-06-09")).isEmpty())
        assertEquals(d("2025-06-10"), Recurrence.nextAfter(r, d("2000-01-01")))
        assertTrue(Recurrence.occurrences(r, d("2025-07-01"), d("2025-06-01")).isEmpty())
    }

    @Test fun deterministicRepeatedCalls() {
        val r = RecurrenceRule(Frequency.MONTHLY, anchor = bs(2081, 2, 31), calendar = CalendarMode.BS, interval = 2)
        val a = Recurrence.occurrences(r, d("2024-01-01"), d("2030-01-01"))
        val b = Recurrence.occurrences(r, d("2024-01-01"), d("2030-01-01"))
        assertEquals(a, b)
        // nextAfter chained equals the series.
        var cur = a.first()
        for (expected in a.drop(1)) {
            cur = Recurrence.nextAfter(r, cur)!!
            assertEquals(expected, cur)
        }
    }

    @Test fun invalidRules() {
        assertFailsWith<IllegalArgumentException> { RecurrenceRule(Frequency.DAILY, anchor = d("2025-01-01"), interval = 0) }
        assertFailsWith<IllegalArgumentException> { RecurrenceRule(Frequency.DAILY, anchor = d("2025-01-01"), count = 0) }
        assertFailsWith<IllegalArgumentException> {
            RecurrenceRule(Frequency.DAILY, anchor = d("2025-01-01"), endDate = d("2024-12-31"))
        }
        assertFailsWith<IllegalArgumentException> {
            RecurrenceRule(Frequency.MONTHLY, anchor = d("2025-01-01"), weekdays = setOf(DayOfWeek.MONDAY))
        }
        assertFailsWith<IllegalArgumentException> {
            RecurrenceRule(Frequency.MONTHLY, anchor = d("1900-01-01"), calendar = CalendarMode.BS)
        }
    }
}
