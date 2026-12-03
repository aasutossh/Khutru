package app.khutru.core.loan

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** Credit card balance view. [limit] and [owed] are minor units. available = limit - owed (negative when over limit). */
data class CreditCardStatus(val limit: Long, val owed: Long) {
    init {
        require(limit >= 0) { "limit must not be negative" }
    }

    val available: Long get() = limit - owed

    /** Utilization in percent with 2 decimals (owed / limit). 0 when there is no limit and nothing owed; 100 or more otherwise. */
    val utilizationPercent: BigDecimal
        get() = when {
            limit == 0L -> if (owed > 0) BigDecimal(100) else BigDecimal.ZERO.setScale(2)
            else -> BigDecimal(owed).multiply(BigDecimal(100)).divide(BigDecimal(limit), 2, RoundingMode.HALF_EVEN)
        }

    val isOverLimit: Boolean get() = owed > limit

    /** True if adding [expense] would push the owed amount above the limit. */
    fun wouldExceedLimit(expense: Long): Boolean = owed + expense > limit

    fun afterExpense(expense: Long): CreditCardStatus = copy(owed = owed + expense)
}

/** [start]..[end] inclusive; [end] is the statement date, [dueDate] the payment due date for that statement. */
data class StatementPeriod(val start: LocalDate, val end: LocalDate, val dueDate: LocalDate)

/** Statement/due cycle from statementDay and dueDay (1..31, clamped to month end). */
data class CreditCardCycle(val statementDay: Int, val dueDay: Int) {
    init {
        require(statementDay in 1..31 && dueDay in 1..31) { "days must be 1..31" }
    }

    /** Statement closing date in the month of [month]. */
    fun statementDate(month: LocalDate): LocalDate = clamp(month, statementDay)

    /** The statement period containing [date] (the period closes on the first statement date on or after it). */
    fun periodFor(date: LocalDate): StatementPeriod {
        val end = if (date.dayOfMonth <= minOf(statementDay, date.lengthOfMonth())) {
            statementDate(date)
        } else {
            statementDate(date.withDayOfMonth(1).plusMonths(1))
        }
        val start = statementDate(end.withDayOfMonth(1).minusMonths(1)).plusDays(1)
        return StatementPeriod(start, end, dueDateFor(end))
    }

    /** First due date strictly after the [statementDate]. */
    fun dueDateFor(statementDate: LocalDate): LocalDate {
        val sameMonth = clamp(statementDate, dueDay)
        return if (sameMonth.isAfter(statementDate)) sameMonth else clamp(statementDate.withDayOfMonth(1).plusMonths(1), dueDay)
    }

    private fun clamp(month: LocalDate, day: Int): LocalDate = month.withDayOfMonth(minOf(day, month.lengthOfMonth()))
}
