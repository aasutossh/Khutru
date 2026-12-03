package app.khutru.core.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ForecastTest {
    private val today = LocalDate.of(2026, 12, 3)
    private fun e(day: Int, amt: Long) = ForecastEvent(today.plusDays(day.toLong()), amt, "x", ForecastSource.RECURRING)

    @Test fun projectsRunningBalanceAndTotals() {
        val r = Forecast.project(10_000, today, 30, listOf(e(5, -3_000), e(10, 50_000), e(12, -20_000), e(40, -99_999)))
        assertEquals(31, r.days.size)
        assertEquals(37_000, r.end)
        assertEquals(50_000, r.totalIn); assertEquals(23_000, r.totalOut)
        assertEquals(7_000, r.lowest.balance); assertEquals(today.plusDays(5), r.lowest.date)
        assertEquals(listOf(7_000L, 57_000L, 37_000L), r.timeline.map { it.second })
        assertNull(r.firstNegative)
    }

    @Test fun overdueCountsTodayAndSameDayIncomeFirst() {
        val r = Forecast.project(1_000, today, 10, listOf(e(-3, -500), e(2, -5_000), e(2, 6_000)))
        assertEquals(500, r.days[0].balance)
        assertEquals(listOf(500L, 6_500L, 1_500L), r.timeline.map { it.second })
        assertEquals(500, r.lowest.balance)
    }

    @Test fun reportsFirstNegativeDay() {
        val r = Forecast.project(1_000, today, 10, listOf(e(4, -2_500), e(8, 5_000)))
        assertEquals(today.plusDays(4), r.firstNegative?.date)
        assertEquals(-1_500, r.lowest.balance)
    }
}
