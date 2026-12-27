package app.khutru.core.loan

import java.math.BigDecimal
import java.time.LocalDate

/**
 * A payment on [date]. [principal] and [interest], when given, are the split the lender actually made (as typed from
 * the bank's statement): they win over the formula, so the balance follows the bank even when its rate or day count
 * differs from the plan's.
 */
data class Payment(val date: LocalDate, val amount: Long, val principal: Long? = null, val interest: Long? = null)

/** How one payment was split. [excess] is the part above interest due plus outstanding principal. */
data class PaymentAllocation(val date: LocalDate, val amount: Long, val interest: Long, val principal: Long, val excess: Long)

data class OverdueInstallment(val installment: Installment, val amountDue: Long)

/** Totals carried over from before a prepayment re-schedule. */
data class Carry(val principalPaid: Long = 0, val interestPaid: Long = 0, val installmentsDone: Int = 0)

data class LoanState(
    val terms: LoanTerms,
    val plan: List<Installment>,
    val payments: List<Payment>,
    val asOf: LocalDate,
    val carry: Carry,
    val allocations: List<PaymentAllocation>,
    val outstandingPrincipal: Long,
    /** Interest charged on due dates and not yet paid. */
    val unpaidInterest: Long,
    val interestPaid: Long,
    val principalPaid: Long,
    val excessPaid: Long,
    /** Number of leading plan installments fully covered by cumulative payments. */
    val installmentsCovered: Int,
    val overdue: List<OverdueInstallment>,
    val arrears: Long,
    val nextDue: Installment?,
    val nextDueAmount: Long,
    /** Interest the next due date charges on what is owed now, at the rate in force then (0 when nothing is left). */
    val nextInterest: Long = 0,
) {
    val isClosed: Boolean get() = outstandingPrincipal == 0L && unpaidInterest == 0L
    val totalPaid: Long get() = payments.sumOf { it.amount }
}

/**
 * Payment tracking.
 *
 * Interest accrual basis (monthly): interest is charged once per due date on the principal outstanding
 * at that moment (REDUCING: round(outstanding * monthly rate); FLAT: the plan's fixed interest;
 * NONE: 0). Unpaid interest does not compound. Each payment settles charged-but-unpaid interest first,
 * then principal. A payment on a due date is applied after that date's charge. No interest is charged
 * for a broken period, so a mid-month prepayment reduces the principal used for the next charge.
 * Missed installments leave principal untouched, so later charges stay on the same balance and a
 * REDUCING loan keeps being charged monthly past the planned end until it is cleared.
 *
 * Overdue/arrears are measured against the planned EMIs: cumulative payments are matched against the
 * cumulative planned EMIs in order; an installment due before [asOf] and not fully matched is overdue.
 */
object LoanTracker {

    fun evaluate(
        terms: LoanTerms,
        payments: List<Payment>,
        asOf: LocalDate,
        carry: Carry = Carry(),
    ): LoanState {
        val plan = Schedule.generate(terms, carry.installmentsDone + 1)
        val pays = payments.filter { it.amount > 0 && !it.date.isAfter(asOf) }.sortedBy { it.date }
        val extend = terms.interestType != InterestType.FLAT

        var outstanding = terms.principal
        var unpaid = 0L
        var interestPaid = 0L
        var principalPaid = 0L
        var excess = 0L
        val allocations = ArrayList<PaymentAllocation>()

        fun apply(p: Payment) {
            // A recorded split is the lender's own: its interest settles whatever interest was charged so far (the
            // lender's figure stands for the formula's), its principal comes off the balance.
            val recorded = p.principal != null && p.interest != null
            val toInterest = if (recorded) p.interest!! else minOf(p.amount, unpaid)
            val toPrincipal = if (recorded) minOf(p.principal!!, outstanding) else minOf(p.amount - toInterest, outstanding)
            if (recorded) unpaid = 0
            val over = p.amount - toInterest - toPrincipal
            if (!recorded) unpaid -= toInterest
            outstanding -= toPrincipal
            interestPaid += toInterest
            principalPaid += toPrincipal
            excess += over
            allocations += PaymentAllocation(p.date, p.amount, toInterest, toPrincipal, over)
        }

        /** Interest due date [n] charges: REDUCING on what is owed then, at the rate in force that day. */
        fun charge(n: Int): Long = when (terms.interestType) {
            InterestType.REDUCING -> BigDecimal(outstanding).multiply(Schedule.monthlyRate(terms, terms.rateOn(terms.dueDate(n)))).toMinor()
            InterestType.FLAT -> plan.getOrNull(n - 1)?.interest ?: 0L
            InterestType.NONE -> 0L
        }

        var pi = 0
        var i = 1
        while (true) {
            val due = if (i <= plan.size || (extend && outstanding > 0)) terms.dueDate(i) else null
            val charge = due != null && !due.isAfter(asOf)
            while (pi < pays.size && (!charge || pays[pi].date.isBefore(due))) apply(pays[pi++])
            if (!charge) break
            unpaid += charge(i)
            i++
        }
        val nextInterest = if (outstanding > 0) charge(i) else 0L

        val paid = pays.sumOf { it.amount }
        var cumulative = 0L
        var covered = 0
        val overdue = ArrayList<OverdueInstallment>()
        var nextDue: Installment? = null
        var nextDueAmount = 0L
        for ((idx, inst) in plan.withIndex()) {
            cumulative += inst.emi
            val remaining = cumulative - paid
            if (remaining <= 0) {
                covered = idx + 1
                continue
            }
            val amountDue = minOf(inst.emi, remaining)
            if (inst.dueDate.isBefore(asOf)) {
                overdue += OverdueInstallment(inst, amountDue)
            } else if (nextDue == null) {
                nextDue = inst
                nextDueAmount = amountDue
            }
        }

        return LoanState(
            terms = terms,
            plan = plan,
            payments = pays,
            asOf = asOf,
            carry = carry,
            allocations = allocations,
            outstandingPrincipal = outstanding,
            unpaidInterest = unpaid,
            interestPaid = interestPaid + carry.interestPaid,
            principalPaid = principalPaid + carry.principalPaid,
            excessPaid = excess,
            installmentsCovered = covered,
            overdue = overdue,
            arrears = overdue.sumOf { it.amountDue },
            nextDue = nextDue,
            nextDueAmount = nextDueAmount,
            nextInterest = nextInterest,
        )
    }

    /**
     * Applies an extra payment on [date] (interest first, then principal) and re-schedules the rest.
     * REDUCE_TENURE keeps the regular EMI and shortens the loan; REDUCE_EMI keeps the number of
     * remaining installments (those due after [date]) and lowers the EMI. Installments continue
     * numbering. FLAT loans are re-flattened on the new outstanding principal.
     *
     * The amount must at least clear charged-but-unpaid interest. If it clears everything the returned
     * state is closed with an empty plan.
     */
    fun applyPrepayment(state: LoanState, amount: Long, date: LocalDate, mode: PrepaymentMode): LoanState {
        require(amount > 0) { "prepayment must be positive" }
        require(!state.isClosed) { "loan is already closed" }
        require(state.payments.none { it.date.isAfter(date) }) { "prepayment date is before existing payments" }
        val after = evaluate(state.terms, state.payments + Payment(date, amount), date, state.carry)
        require(after.unpaidInterest == 0L) { "prepayment must cover unpaid interest of ${after.unpaidInterest}" }
        if (after.outstandingPrincipal == 0L) return after

        val terms = state.terms
        var nextIndex = 1
        while (!terms.dueDate(nextIndex).isAfter(date)) nextIndex++
        val dueBefore = minOf(nextIndex - 1, state.plan.size)
        val remainingCount = maxOf(1, state.plan.size - dueBefore)
        val regularEmi = state.plan.first().emi
        val newTerms = terms.copy(
            principal = after.outstandingPrincipal,
            startDate = date,
            firstDueDate = terms.dueDate(nextIndex),
            anchorDay = terms.anchorDay,
            tenureMonths = if (mode == PrepaymentMode.REDUCE_EMI) remainingCount else null,
            emi = if (mode == PrepaymentMode.REDUCE_TENURE) regularEmi else null,
        )
        val carry = Carry(after.principalPaid, after.interestPaid, state.carry.installmentsDone + dueBefore)
        return evaluate(newTerms, emptyList(), date, carry)
    }
}
