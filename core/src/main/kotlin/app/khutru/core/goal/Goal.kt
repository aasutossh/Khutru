package app.khutru.core.goal

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How far a savings goal has come, and what it still needs. Amounts in minor units. */
data class GoalProgress(
    val saved: Long,
    val target: Long,
    /** 0..1, for the bar. */
    val fraction: Float,
    /** Still to save; 0 once reached. */
    val remaining: Long,
    val reached: Boolean,
    /** Whole months to the target date (at least 1 while it is ahead); null without a date or once it has passed. */
    val monthsLeft: Int?,
    /** What to put aside each month to reach the target on time; null without a date, once reached, or overdue. */
    val perMonth: Long?,
    /** The target date has passed and the goal is not reached. */
    val overdue: Boolean,
)

object Goals {
    /** [roundTo]: the monthly amount is rounded up to a multiple of this (100 = whole rupees in paisa). */
    fun progress(saved: Long, target: Long, today: LocalDate, targetDate: LocalDate?, roundTo: Long = 1): GoalProgress {
        val have = saved.coerceAtLeast(0)
        val reached = target > 0 && have >= target
        val remaining = (target - have).coerceAtLeast(0)
        val fraction = if (target <= 0) 0f else (have.toDouble() / target).coerceIn(0.0, 1.0).toFloat()
        val ahead = targetDate != null && !targetDate.isBefore(today)
        // Whole months, rounded down so the monthly amount is enough by the date; the last part-month counts as one.
        val months = if (ahead) ChronoUnit.MONTHS.between(today, targetDate).toInt().coerceAtLeast(1) else null
        val step = roundTo.coerceAtLeast(1)
        val perMonth = if (months != null && !reached) ((remaining + months - 1) / months + step - 1) / step * step else null
        return GoalProgress(have, target, fraction, remaining, reached, months, perMonth,
            overdue = targetDate != null && targetDate.isBefore(today) && !reached)
    }
}
