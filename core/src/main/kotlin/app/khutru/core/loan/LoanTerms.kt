package app.khutru.core.loan

import java.time.LocalDate

enum class InterestType { NONE, FLAT, REDUCING }

enum class Compounding { MONTHLY, QUARTERLY, YEARLY }

enum class LoanDirection { LENT, BORROWED }

enum class PrepaymentMode { REDUCE_TENURE, REDUCE_EMI }

/** A floating loan's rate from [from] on (annual, basis points): until the next change, interest is charged at it. */
data class RateChange(val from: LocalDate, val annualRateBp: Int)

/**
 * Loan definition. Amounts are minor units (paisa), the rate is annual in basis points.
 *
 * Installments are monthly. Either [tenureMonths] or [emi] must be given. If both are given the
 * tenure wins and [emi] is ignored (the EMI is then derived). If only [emi] is given the number of
 * installments is derived and the last installment is smaller.
 *
 * [compounding] says how the nominal annual rate compounds; it is converted to an effective monthly
 * rate (MONTHLY: R/12, QUARTERLY: (1+R/4)^(1/3)-1, YEARLY: (1+R)^(1/12)-1). It affects REDUCING only.
 *
 * Due dates are anchored to [anchorDay] (default: day of [firstDueDate]) with month-end clamping.
 */
data class LoanTerms(
    val principal: Long,
    val startDate: LocalDate,
    val firstDueDate: LocalDate,
    val interestType: InterestType = InterestType.NONE,
    val annualRateBp: Int = 0,
    val tenureMonths: Int? = null,
    val emi: Long? = null,
    val compounding: Compounding = Compounding.MONTHLY,
    val direction: LoanDirection = LoanDirection.BORROWED,
    val anchorDay: Int = firstDueDate.dayOfMonth,
    /** Later rates of a floating loan; [annualRateBp] holds until the first. The plan itself stays at [annualRateBp]. */
    val rateChanges: List<RateChange> = emptyList(),
) {
    /** The rate interest is charged at on [date]: the last change on or before it, else the starting rate. */
    fun rateOn(date: LocalDate): Int = rateChanges.filter { !it.from.isAfter(date) }.maxByOrNull { it.from }?.annualRateBp ?: annualRateBp

    init {
        require(principal > 0) { "principal must be positive" }
        require(annualRateBp >= 0) { "annualRateBp must not be negative" }
        require(!firstDueDate.isBefore(startDate)) { "firstDueDate must not be before startDate" }
        require(anchorDay in 1..31) { "anchorDay must be 1..31" }
        require(tenureMonths != null || emi != null) { "either tenureMonths or emi is required" }
        if (tenureMonths != null) require(tenureMonths in 1..MAX_INSTALLMENTS) { "tenureMonths must be 1..$MAX_INSTALLMENTS" }
        if (emi != null) require(emi > 0) { "emi must be positive" }
    }

    /** Due date of the 1-based installment [index], no day-of-month drift. */
    fun dueDate(index: Int): LocalDate {
        require(index >= 1) { "index is 1-based" }
        val month = firstDueDate.withDayOfMonth(1).plusMonths((index - 1).toLong())
        return month.withDayOfMonth(minOf(anchorDay, month.lengthOfMonth()))
    }

    companion object {
        const val MAX_INSTALLMENTS = 1200
    }
}

data class Installment(
    val no: Int,
    val dueDate: LocalDate,
    val emi: Long,
    val principal: Long,
    val interest: Long,
    val openingBalance: Long,
    val closingBalance: Long,
)
