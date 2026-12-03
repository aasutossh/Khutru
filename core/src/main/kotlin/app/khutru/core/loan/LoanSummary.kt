package app.khutru.core.loan

import java.time.LocalDate

data class LoanSummary(
    val totalInterest: Long,
    val totalPayable: Long,
    val paidPrincipal: Long,
    val remainingPrincipal: Long,
    val paidInterest: Long,
    val remainingInterest: Long,
    val payoffDate: LocalDate?,
) {
    companion object {
        /** Summary of the plan alone (nothing paid yet). */
        fun ofSchedule(schedule: List<Installment>): LoanSummary {
            val interest = schedule.sumOf { it.interest }
            val principal = schedule.sumOf { it.principal }
            return LoanSummary(interest, principal + interest, 0, principal, 0, interest, schedule.lastOrNull()?.dueDate)
        }

        /**
         * Summary after payments. Remaining interest = charged-but-unpaid interest plus the planned
         * interest of installments due after the evaluation date (a plan-based projection: with arrears
         * on a REDUCING loan the real remaining interest is somewhat higher). Includes totals carried
         * over from prepayment re-schedules. Payoff date is the last planned due date, or the last
         * payment date once closed.
         */
        fun of(state: LoanState): LoanSummary {
            val closed = state.isClosed
            val futureInterest = if (closed) 0L else state.plan.filter { it.dueDate.isAfter(state.asOf) }.sumOf { it.interest }
            val remainingInterest = state.unpaidInterest + futureInterest
            val totalInterest = state.interestPaid + remainingInterest
            return LoanSummary(
                totalInterest = totalInterest,
                totalPayable = state.principalPaid + state.outstandingPrincipal + totalInterest,
                paidPrincipal = state.principalPaid,
                remainingPrincipal = state.outstandingPrincipal,
                paidInterest = state.interestPaid,
                remainingInterest = remainingInterest,
                payoffDate = if (closed) state.payments.lastOrNull()?.date ?: state.asOf else state.plan.lastOrNull()?.dueDate,
            )
        }
    }
}
