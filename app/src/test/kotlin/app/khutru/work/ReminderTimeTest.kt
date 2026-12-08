package app.khutru.work

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ReminderTimeTest {
    private val hour = 3_600_000L

    @Test fun laterTodayWaitsUntilThen() {
        assertEquals(2 * hour, ReminderWorker.delayUntil(20 * 60, LocalDateTime.of(2026, 12, 8, 18, 0)))
    }

    @Test fun passedTimeMovesToTomorrow() {
        assertEquals(23 * hour, ReminderWorker.delayUntil(20 * 60, LocalDateTime.of(2026, 12, 8, 21, 0)))
    }

    @Test fun rightNowMeansTomorrowNotATwiceRun() {
        // A run that finishes at the reminder minute books the next day, not another one a few seconds later.
        assertEquals(24 * hour - 10_000, ReminderWorker.delayUntil(20 * 60, LocalDateTime.of(2026, 12, 8, 20, 0, 10)))
    }
}
