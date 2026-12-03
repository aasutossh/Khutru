package app.khutru.core.budget

import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.DateRange
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class BudgetPeriod {
    /** Every month (BS or AD month, per the budget's calendar). */
    MONTH,
    /** Nepal fiscal year (Shrawan–Asar) in BS, calendar year in AD. */
    FISCAL_YEAR,
    /** Fixed dates, e.g. Dashain 2082, a wedding, a trip. */
    EVENT,
}

enum class BudgetStatus { ON_TRACK, AT_RISK, OVER, NOT_STARTED, ENDED }

data class BudgetSpec(
    val period: BudgetPeriod,
    val calendar: CalendarMode,
    /** Minor units. */
    val amount: Long,
    /** Category ids counted (callers include subcategories). Empty = every expense. */
    val categoryIds: Set<String> = emptySet(),
    val eventStart: LocalDate? = null,
    val eventEnd: LocalDate? = null,
)

/** One expense line: when, which category, how much (positive minor units). Refund lines may be negative. */
data class Spend(val date: LocalDate, val categoryId: String?, val amount: Long)

data class BudgetProgress(
    val range: DateRange,
    val amount: Long,
    val spent: Long,
    /** amount - spent; negative when over. */
    val remaining: Long,
    /** Share of the budget used, 0.0 – n (can exceed 1). */
    val usedFraction: Double,
    /** Share of the period elapsed (today counted as elapsed), 0.0 – 1.0. */
    val elapsedFraction: Double,
    /** Spend expected by now at an even pace. */
    val expectedByNow: Long,
    /** Linear projection of spend at period end. */
    val projected: Long,
    /** What can be spent per remaining day (including today) to stay within budget; 0 when over. */
    val dailyAllowance: Long,
    val daysLeft: Int,
    val status: BudgetStatus,
    val byCategory: Map<String?, Long>,
)

object BudgetCalculator {
    /** Projected overspend above this ratio of the budget marks the budget AT_RISK. */
    const val RISK_RATIO = 1.0

    /** The period of [spec] that contains (or, for events, is) the one to show on [today]. */
    fun rangeFor(spec: BudgetSpec, today: LocalDate): DateRange = when (spec.period) {
        BudgetPeriod.MONTH -> PeriodCalculator(spec.calendar).periodContaining(today, PeriodType.MONTH).range
        BudgetPeriod.FISCAL_YEAR -> PeriodCalculator(spec.calendar).periodContaining(today, PeriodType.FISCAL_YEAR).range
        BudgetPeriod.EVENT -> {
            val s = requireNotNull(spec.eventStart) { "event budget needs a start date" }
            val e = requireNotNull(spec.eventEnd) { "event budget needs an end date" }
            require(!e.isBefore(s)) { "event ends before it starts" }
            DateRange(s, e)
        }
    }

    fun progress(spec: BudgetSpec, spends: List<Spend>, today: LocalDate, range: DateRange = rangeFor(spec, today)): BudgetProgress {
        val counted = spends.filter { it.date in range && (spec.categoryIds.isEmpty() || it.categoryId in spec.categoryIds) }
        val spent = counted.sumOf { it.amount }
        val totalDays = ChronoUnit.DAYS.between(range.start, range.endInclusive).toInt() + 1
        val elapsedDays = when {
            today.isBefore(range.start) -> 0
            today.isAfter(range.endInclusive) -> totalDays
            else -> ChronoUnit.DAYS.between(range.start, today).toInt() + 1
        }
        // Days still available for spending, today included.
        val daysLeft = when {
            today.isBefore(range.start) -> totalDays
            today.isAfter(range.endInclusive) -> 0
            else -> ChronoUnit.DAYS.between(today, range.endInclusive).toInt() + 1
        }
        val elapsed = elapsedDays.toDouble() / totalDays
        val remaining = spec.amount - spent
        val projected = if (elapsedDays == 0) spent else Math.round(spent.toDouble() * totalDays / elapsedDays)
        val status = when {
            today.isBefore(range.start) -> BudgetStatus.NOT_STARTED
            spent > spec.amount -> BudgetStatus.OVER
            today.isAfter(range.endInclusive) -> BudgetStatus.ENDED
            // Projections from the first few days are noise; wait for 20% of the period.
            elapsed >= 0.2 && projected > spec.amount * RISK_RATIO -> BudgetStatus.AT_RISK
            else -> BudgetStatus.ON_TRACK
        }
        return BudgetProgress(
            range = range, amount = spec.amount, spent = spent, remaining = remaining,
            usedFraction = if (spec.amount > 0) spent.toDouble() / spec.amount else 0.0,
            elapsedFraction = elapsed,
            expectedByNow = Math.round(spec.amount * elapsed),
            projected = projected,
            dailyAllowance = if (remaining > 0 && daysLeft > 0) remaining / daysLeft else 0,
            daysLeft = daysLeft,
            status = status,
            byCategory = counted.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amount } },
        )
    }
}
