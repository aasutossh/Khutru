package app.khutru.ui.reports

import java.time.LocalDate
import kotlin.math.atan2

/** Pure hit-testing for chart taps: which bar, slice, point or day a touch at (x, y) landed on. */
object ChartHit {
    /** The column under [x] when [n] equal columns fill [width]; null outside the chart. */
    fun column(x: Float, width: Float, n: Int): Int? {
        if (n <= 0 || width <= 0f || x < 0f || x > width) return null
        return (x / (width / n)).toInt().coerceAtMost(n - 1)
    }

    /**
     * Whether a tap on an income/expense pair means the income bar: the left half of the column holds income, the
     * right half spending. A tap on a side with nothing to show goes to the other bar; [single] charts only show spending.
     */
    fun incomeBar(leftHalf: Boolean, single: Boolean, income: Long, expense: Long): Boolean = when {
        single -> false
        leftHalf -> income != 0L || expense == 0L
        else -> expense == 0L && income != 0L
    }

    /** The block whose span [tops][i] .. [tops][i] + [heights][i] holds [y]; null in a gap or outside. */
    fun block(y: Float, tops: FloatArray, heights: FloatArray): Int? {
        for (i in tops.indices) if (y >= tops[i] && y <= tops[i] + heights[i]) return i
        return null
    }

    /** The point nearest to [x] when [n] points are spread from 0 to [width] (one point sits in the middle). */
    fun nearestPoint(x: Float, width: Float, n: Int): Int? {
        if (n <= 0 || width <= 0f) return null
        if (n == 1) return 0
        return Math.round(x.coerceIn(0f, width) / width * (n - 1))
    }

    /**
     * Angle of ([dx], [dy]) from the centre in degrees, clockwise from 12 o'clock, in 0..360 (screen y grows down).
     */
    fun clockAngle(dx: Float, dy: Float): Float {
        val a = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
        return if (a < 0f) a + 360f else if (a >= 360f) a - 360f else a
    }

    /** The slice at [angle] (see [clockAngle]) when slices of [values] go clockwise from 12 o'clock; null when all are 0. */
    fun slice(angle: Float, values: List<Long>): Int? {
        val total = values.sum()
        if (total <= 0L) return null
        val at = angle / 360f * total
        var end = 0.0
        values.forEachIndexed { i, v ->
            end += v
            if (at < end) return i
        }
        return values.indexOfLast { it > 0 }
    }

    /**
     * The day under a tap on [SpendHeatmap]: in [calendar] layout weeks are rows and weekdays columns, otherwise weeks
     * are columns and weekdays rows. Days outside [start]..[end] give null.
     */
    fun heatmapDay(x: Float, y: Float, cell: Float, calendar: Boolean, weeks: Int, firstSunday: LocalDate, start: LocalDate, end: LocalDate): LocalDate? {
        if (cell <= 0f || x < 0f || y < 0f) return null
        val col = (x / cell).toInt(); val row = (y / cell).toInt()
        val (w, r) = if (calendar) row to col else col to row
        if (w >= weeks || r >= 7) return null
        val date = firstSunday.plusDays((w * 7 + r).toLong())
        return if (date.isBefore(start) || date.isAfter(end)) null else date
    }
}
