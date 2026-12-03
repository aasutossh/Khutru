package app.khutru.core.report

import java.time.LocalDate

enum class ForecastSource { DUE, RECURRING, LOAN, CARD_BILL, SALARY }

/** A future money movement for the liquid accounts. [amount] is signed minor units (negative = money out). */
data class ForecastEvent(val date: LocalDate, val amount: Long, val label: String, val source: ForecastSource)

data class ForecastDay(val date: LocalDate, val balance: Long)

data class ForecastResult(
    val start: Long,
    val days: List<ForecastDay>,
    /** Events in date order with the balance right after each. */
    val timeline: List<Pair<ForecastEvent, Long>>,
    val lowest: ForecastDay,
    val end: Long,
    val totalIn: Long,
    val totalOut: Long,
) {
    /** First day the balance goes below zero, if any. */
    val firstNegative: ForecastDay? get() = days.firstOrNull { it.balance < 0 }
}

object Forecast {
    /**
     * Projects [start] (today's liquid balance) through [today]..[today]+[horizonDays]. Events dated before today
     * (overdue) are counted on today; events after the horizon are dropped. Same-day events apply money-in first, so a
     * salary and rent on one day do not show a false dip.
     */
    fun project(start: Long, today: LocalDate, horizonDays: Int, events: List<ForecastEvent>): ForecastResult {
        require(horizonDays >= 0)
        val end = today.plusDays(horizonDays.toLong())
        val inRange = events.filter { !it.date.isAfter(end) }
            .map { if (it.date.isBefore(today)) it.copy(date = today) else it }
            .sortedWith(compareBy<ForecastEvent>({ it.date }, { -it.amount }))
        var bal = start
        val timeline = inRange.map { e -> bal += e.amount; e to bal }
        val byDay = inRange.groupBy { it.date }.mapValues { (_, v) -> v.sumOf { it.amount } }
        var running = start
        val days = (0..horizonDays).map { i ->
            val d = today.plusDays(i.toLong())
            running += byDay[d] ?: 0
            ForecastDay(d, running)
        }
        // Lowest includes intra-day dips between events of the same day only when money-out exceeds money-in; since
        // money-in applies first, the end-of-day balance is the right minimum.
        val lowest = (listOf(ForecastDay(today, start)) + days).minBy { it.balance }
        return ForecastResult(start, days, timeline, lowest, running,
            inRange.filter { it.amount > 0 }.sumOf { it.amount }, -inRange.filter { it.amount < 0 }.sumOf { it.amount })
    }
}
