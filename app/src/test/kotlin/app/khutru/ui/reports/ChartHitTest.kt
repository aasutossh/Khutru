package app.khutru.ui.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ChartHitTest {
    @Test fun columnCoversTheWholeWidth() {
        assertEquals(0, ChartHit.column(0f, 600f, 6))
        assertEquals(0, ChartHit.column(99.9f, 600f, 6))
        assertEquals(1, ChartHit.column(100f, 600f, 6))
        assertEquals(5, ChartHit.column(600f, 600f, 6))
        assertNull(ChartHit.column(-1f, 600f, 6))
        assertNull(ChartHit.column(601f, 600f, 6))
        assertNull(ChartHit.column(10f, 600f, 0))
    }

    @Test fun incomeBarFollowsTheHalfButSkipsAnEmptyBar() {
        assertTrue(ChartHit.incomeBar(leftHalf = true, single = false, income = 5, expense = 3))
        assertFalse(ChartHit.incomeBar(leftHalf = false, single = false, income = 5, expense = 3))
        assertFalse(ChartHit.incomeBar(leftHalf = true, single = false, income = 0, expense = 3))
        assertTrue(ChartHit.incomeBar(leftHalf = false, single = false, income = 5, expense = 0))
        assertFalse(ChartHit.incomeBar(leftHalf = true, single = true, income = 0, expense = 3))
    }

    @Test fun nearestPointRounds() {
        assertEquals(0, ChartHit.nearestPoint(0f, 100f, 5))
        assertEquals(1, ChartHit.nearestPoint(20f, 100f, 5))
        assertEquals(2, ChartHit.nearestPoint(45f, 100f, 5))
        assertEquals(4, ChartHit.nearestPoint(150f, 100f, 5))
        assertEquals(0, ChartHit.nearestPoint(80f, 100f, 1))
        assertNull(ChartHit.nearestPoint(10f, 100f, 0))
    }

    @Test fun clockAngleStartsAtTwelveAndGoesClockwise() {
        assertEquals(0f, ChartHit.clockAngle(0f, -10f), 0.01f)
        assertEquals(90f, ChartHit.clockAngle(10f, 0f), 0.01f)
        assertEquals(180f, ChartHit.clockAngle(0f, 10f), 0.01f)
        assertEquals(270f, ChartHit.clockAngle(-10f, 0f), 0.01f)
    }

    @Test fun sliceByAngle() {
        val values = listOf(50L, 25L, 25L) // 0-180, 180-270, 270-360
        assertEquals(0, ChartHit.slice(10f, values))
        assertEquals(0, ChartHit.slice(179f, values))
        assertEquals(1, ChartHit.slice(200f, values))
        assertEquals(2, ChartHit.slice(300f, values))
        assertEquals(2, ChartHit.slice(360f, values))
        assertNull(ChartHit.slice(10f, listOf(0L, 0L)))
    }

    @Test fun blockByY() {
        val tops = floatArrayOf(0f, 50f); val heights = floatArrayOf(40f, 40f)
        assertEquals(0, ChartHit.block(20f, tops, heights))
        assertNull(ChartHit.block(45f, tops, heights))
        assertEquals(1, ChartHit.block(90f, tops, heights))
        assertNull(ChartHit.block(91f, tops, heights))
    }

    @Test fun tooltipStaysInsideTheChart() {
        assertEquals(40f, ChartHit.tooltipLeft(50f, 20f, 100f), 0.01f)
        assertEquals(0f, ChartHit.tooltipLeft(5f, 20f, 100f), 0.01f)
        assertEquals(80f, ChartHit.tooltipLeft(98f, 20f, 100f), 0.01f)
        assertEquals(0f, ChartHit.tooltipLeft(50f, 150f, 100f), 0.01f) // wider than the chart: pinned left
        // Above when there is room, below when not, else pinned to the top.
        assertEquals(24f, ChartHit.tooltipTop(50f, 50f, 20f, 6f, 100f), 0.01f)
        assertEquals(16f, ChartHit.tooltipTop(10f, 10f, 20f, 6f, 100f), 0.01f)
        assertEquals(0f, ChartHit.tooltipTop(10f, 90f, 20f, 6f, 100f), 0.01f)
    }

    @Test fun heatmapCellCountsDaysFromTheFirstSunday() {
        val start = LocalDate.of(2026, 12, 1); val end = LocalDate.of(2026, 12, 31)
        val sunday = LocalDate.of(2026, 11, 29)
        assertEquals(2, ChartHit.heatmapCell(2 * 10f + 5, 5f, 10f, true, 5, sunday, start, end))
        assertEquals(-1, ChartHit.heatmapCell(5f, 5f, 10f, true, 5, sunday, start, end))
    }

    @Test fun heatmapDayInBothLayouts() {
        // 2026-12-01 is a Tuesday; the grid starts on Sunday 2026-11-29.
        val start = LocalDate.of(2026, 12, 1); val end = LocalDate.of(2026, 12, 31)
        val sunday = LocalDate.of(2026, 11, 29)
        // Calendar: weeks are rows, weekdays columns.
        assertEquals(start, ChartHit.heatmapDay(2 * 10f + 5, 5f, 10f, true, 5, sunday, start, end))
        assertEquals(LocalDate.of(2026, 12, 6), ChartHit.heatmapDay(5f, 15f, 10f, true, 5, sunday, start, end))
        assertNull(ChartHit.heatmapDay(5f, 5f, 10f, true, 5, sunday, start, end)) // 29 Nov, before the range
        assertNull(ChartHit.heatmapDay(5f, 55f, 10f, true, 5, sunday, start, end)) // past the last week
        // Contribution graph: weeks are columns, weekdays rows.
        assertEquals(start, ChartHit.heatmapDay(5f, 2 * 10f + 5, 10f, false, 5, sunday, start, end))
        assertNull(ChartHit.heatmapDay(5f, 75f, 10f, false, 5, sunday, start, end))
    }
}
