package app.khutru.core.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalsTest {
    private val today = LocalDate.of(2026, 12, 9)

    @Test fun halfwayWithThreeMonthsLeft() {
        val p = Goals.progress(saved = 50_000_00, target = 100_000_00, today = today, targetDate = LocalDate.of(2027, 3, 9))
        assertEquals(0.5f, p.fraction)
        assertEquals(50_000_00L, p.remaining)
        assertEquals(3, p.monthsLeft)
        // Rounded up to the paisa so three payments cover it.
        assertEquals(16_666_67L, p.perMonth)
        assertFalse(p.reached); assertFalse(p.overdue)
    }

    @Test fun roundsUpToWholeRupees() {
        val p = Goals.progress(50_000_00, 250_000_00, today, LocalDate.of(2027, 6, 9), roundTo = 100)
        assertEquals(33_334_00L, p.perMonth)
    }

    @Test fun partMonthRoundsDownSoTheMoneyIsThereInTime() {
        val p = Goals.progress(0, 30_000_00, today, LocalDate.of(2027, 3, 25))
        assertEquals(3, p.monthsLeft)
        assertEquals(10_000_00L, p.perMonth)
    }

    @Test fun dateThisMonthAsksForEverythingNow() {
        val p = Goals.progress(10_000_00, 30_000_00, today, LocalDate.of(2026, 12, 20))
        assertEquals(1, p.monthsLeft)
        assertEquals(20_000_00L, p.perMonth)
    }

    @Test fun reachedNeedsNothingMore() {
        val p = Goals.progress(120_000_00, 100_000_00, today, LocalDate.of(2027, 6, 1))
        assertTrue(p.reached)
        assertEquals(1f, p.fraction)
        assertEquals(0L, p.remaining)
        assertNull(p.perMonth)
    }

    @Test fun passedDateIsOverdue() {
        val p = Goals.progress(10_00, 100_00, today, LocalDate.of(2026, 11, 1))
        assertTrue(p.overdue)
        assertNull(p.monthsLeft); assertNull(p.perMonth)
    }

    @Test fun noDateNoPace() {
        val p = Goals.progress(10_00, 100_00, today, null)
        assertNull(p.perMonth); assertFalse(p.overdue)
    }

    @Test fun overdrawnAccountCountsAsNothingSaved() {
        val p = Goals.progress(-5_000_00, 100_00, today, null)
        assertEquals(0f, p.fraction)
        assertEquals(100_00L, p.remaining)
    }
}
