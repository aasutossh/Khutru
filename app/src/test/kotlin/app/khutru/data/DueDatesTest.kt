package app.khutru.data

import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.recurrence.Frequency
import app.khutru.core.recurrence.RecurrenceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DueDatesTest {
    private val today = LocalDate.of(2026, 12, 3)

    @Test fun firstRunOnlyBackfillsLastThreeMissed() {
        val rule = RecurrenceRule(Frequency.MONTHLY, anchor = LocalDate.of(2026, 1, 1))
        val dates = RecurringRepository.dueDates(rule, null, today, 0)
        assertEquals(listOf(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)), dates)
    }

    @Test fun laterRunsContinueAfterGeneratedThrough() {
        val rule = RecurrenceRule(Frequency.MONTHLY, anchor = LocalDate.of(2026, 1, 3))
        assertEquals(listOf(today), RecurringRepository.dueDates(rule, today.minusDays(1), today, 0))
        assertTrue(RecurringRepository.dueDates(rule, today, today, 0).isEmpty())
    }

    @Test fun remindWindowCreatesUpcomingEntry() {
        val rule = RecurrenceRule(Frequency.MONTHLY, anchor = LocalDate.of(2026, 1, 8))
        assertEquals(listOf(LocalDate.of(2026, 12, 8)), RecurringRepository.dueDates(rule, today, today, 7))
    }

    @Test fun bsMonthlyRentOnFirstOfEachNepaliMonth() {
        val anchor = BsDate(2082, 7, 1).toLocalDate()
        val rule = RecurrenceRule(Frequency.MONTHLY, anchor = anchor, calendar = CalendarMode.BS)
        val dates = RecurringRepository.dueDates(rule, null, BsDate(2082, 9, 1).toLocalDate(), 0)
        assertEquals(listOf(BsDate(2082, 7, 1), BsDate(2082, 8, 1), BsDate(2082, 9, 1)).map { it.toLocalDate() }, dates)
    }

    @Test fun futureAnchorGivesNothingYet() {
        val rule = RecurrenceRule(Frequency.WEEKLY, anchor = today.plusDays(10))
        assertTrue(RecurringRepository.dueDates(rule, null, today, 3).isEmpty())
    }
}
