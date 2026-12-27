package app.khutru.core.loan

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoanTrackerTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    // 1,00,000 NPR at 12% reducing for 12 months, due on the 1st from 2027-02-01.
    private val terms = LoanTerms(
        10_000_000, d(2027, 1, 1), d(2027, 2, 1), InterestType.REDUCING, 1200, 12, null,
        Compounding.MONTHLY, LoanDirection.BORROWED,
    )
    private val plan = Schedule.generate(terms)

    @Test
    fun onTimePaymentsMatchPlan() {
        val pays = plan.take(5).map { Payment(it.dueDate, it.emi) }
        val s = LoanTracker.evaluate(terms, pays, d(2027, 6, 15))
        assertEquals(plan[4].closingBalance, s.outstandingPrincipal)
        assertEquals(plan.take(5).sumOf { it.interest }, s.interestPaid)
        assertEquals(plan.take(5).sumOf { it.principal }, s.principalPaid)
        assertEquals(0L, s.unpaidInterest)
        assertTrue(s.overdue.isEmpty())
        assertEquals(0L, s.arrears)
        assertEquals(5, s.installmentsCovered)
        assertEquals(plan[5], s.nextDue) // due 2027-07-01
        assertEquals(plan[5].emi, s.nextDueAmount)
    }

    @Test
    fun paymentsSplitInterestFirst() {
        val s = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 2, 1), plan[0].emi)), d(2027, 2, 1))
        val a = s.allocations.single()
        assertEquals(plan[0].interest, a.interest)
        assertEquals(plan[0].principal, a.principal)
        assertEquals(0L, a.excess)
    }

    @Test
    fun fullPlanPaidClosesLoan() {
        val pays = plan.map { Payment(it.dueDate, it.emi) }
        val s = LoanTracker.evaluate(terms, pays, d(2028, 3, 1))
        assertTrue(s.isClosed)
        assertEquals(0L, s.outstandingPrincipal)
        assertNull(s.nextDue)
        assertEquals(plan.sumOf { it.interest }, s.interestPaid)
        val sum = LoanSummary.of(s)
        assertEquals(d(2028, 1, 1), sum.payoffDate)
        assertEquals(0L, sum.remainingInterest)
        assertEquals(plan.sumOf { it.emi }, sum.totalPayable)
    }

    @Test
    fun missedPaymentIsOverdue() {
        // pays installments 1 and 3, misses 2; evaluated after installment 3 is due
        val pays = listOf(Payment(d(2027, 2, 1), plan[0].emi), Payment(d(2027, 4, 1), plan[2].emi))
        val s = LoanTracker.evaluate(terms, pays, d(2027, 4, 2))
        // two EMIs paid in total: installments 1 and 2 are covered by cumulative amount, 3 is overdue
        assertEquals(2, s.installmentsCovered)
        assertEquals(listOf(3), s.overdue.map { it.installment.no })
        assertEquals(plan[2].emi, s.arrears)
        // outstanding is higher than plan because instalment-2 principal was never paid on time
        assertTrue(s.outstandingPrincipal > plan[2].closingBalance)
        assertEquals(10_000_000L, s.principalPaid + s.outstandingPrincipal)
        // the second payment went to the two unpaid interest charges first
        assertTrue(s.allocations[1].interest > plan[2].interest)
    }

    @Test
    fun nothingPaidAllOverdue() {
        val s = LoanTracker.evaluate(terms, emptyList(), d(2027, 4, 15))
        assertEquals(listOf(1, 2, 3), s.overdue.map { it.installment.no })
        assertEquals(plan.take(3).sumOf { it.emi }, s.arrears)
        assertEquals(10_000_000L, s.outstandingPrincipal)
        // interest charged each month on the unchanged balance: 3 x 1,000.00
        assertEquals(300_000L, s.unpaidInterest)
        assertEquals(plan[3], s.nextDue)
    }

    @Test
    fun dueTodayIsNotOverdue() {
        val s = LoanTracker.evaluate(terms, emptyList(), d(2027, 2, 1))
        assertTrue(s.overdue.isEmpty())
        assertEquals(plan[0], s.nextDue)
    }

    @Test
    fun partialPaymentLeavesShortfall() {
        val half = plan[0].emi / 2
        val s = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 2, 1), half)), d(2027, 2, 20))
        assertEquals(1, s.overdue.size)
        assertEquals(plan[0].emi - half, s.arrears)
        // half the EMI covers the 1,000.00 interest charge, the rest reduces principal
        assertEquals(plan[0].interest, s.interestPaid)
        assertEquals(half - plan[0].interest, s.principalPaid)
        assertEquals(0L, s.unpaidInterest)
    }

    @Test
    fun overpaymentIsReportedAsExcess() {
        val s = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 2, 1), 20_000_000)), d(2027, 2, 1))
        assertTrue(s.isClosed)
        assertEquals(20_000_000L - plan[0].interest - 10_000_000L, s.excessPaid)
    }

    @Test
    fun paymentsAfterAsOfIgnored() {
        val s = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 3, 1), plan[0].emi)), d(2027, 2, 1))
        assertEquals(0L, s.principalPaid)
    }

    @Test
    fun zeroPercentFriendLoanTracking() {
        val t = LoanTerms(5_000_000, d(2027, 1, 1), d(2027, 2, 1), InterestType.NONE, 0, null, 500_000)
        val s = LoanTracker.evaluate(t, listOf(Payment(d(2027, 2, 1), 500_000), Payment(d(2027, 3, 1), 500_000)), d(2027, 3, 5))
        assertEquals(4_000_000L, s.outstandingPrincipal)
        assertEquals(0L, s.interestPaid)
        assertEquals(2, s.installmentsCovered)
        assertEquals(3, s.nextDue?.no)
    }

    @Test
    fun flatTracking() {
        val t = LoanTerms(10_000_000, d(2027, 1, 1), d(2027, 2, 1), InterestType.FLAT, 1000, 12)
        val p = Schedule.generate(t)
        val s = LoanTracker.evaluate(t, p.take(3).map { Payment(it.dueDate, it.emi) }, d(2027, 4, 15))
        assertEquals(p.take(3).sumOf { it.interest }, s.interestPaid)
        assertEquals(p[2].closingBalance, s.outstandingPrincipal)
    }

    @Test
    fun reducingKeepsChargingPastPlannedEnd() {
        val t = LoanTerms(1_000_000, d(2027, 1, 1), d(2027, 2, 1), InterestType.REDUCING, 1200, 2)
        val s = LoanTracker.evaluate(t, emptyList(), d(2027, 6, 1))
        // charged for Feb, Mar, Apr, May, Jun on an unchanged balance
        assertEquals(5 * 10_000L, s.unpaidInterest)
    }

    @Test
    fun prepaymentReduceTenure() {
        val pays = plan.take(3).map { Payment(it.dueDate, it.emi) }
        val before = LoanTracker.evaluate(terms, pays, d(2027, 4, 10))
        val after = LoanTracker.applyPrepayment(before, 3_000_000, d(2027, 4, 10), PrepaymentMode.REDUCE_TENURE)
        assertEquals(plan[2].closingBalance - 3_000_000, after.outstandingPrincipal)
        assertEquals(plan[0].emi, after.plan.first().emi)
        assertTrue(after.plan.size < 9, "remaining ${after.plan.size}")
        assertEquals(4, after.plan.first().no)
        assertEquals(d(2027, 5, 1), after.plan.first().dueDate)
        assertEquals(0L, after.plan.last().closingBalance)
        // totals carried over
        assertEquals(plan.take(3).sumOf { it.principal } + 3_000_000, after.principalPaid)
        assertEquals(plan.take(3).sumOf { it.interest }, after.interestPaid)
        // less total interest than the original plan
        val summary = LoanSummary.of(after)
        assertTrue(summary.totalInterest < plan.sumOf { it.interest })
        assertEquals(10_000_000L, summary.paidPrincipal + summary.remainingPrincipal)
    }

    @Test
    fun prepaymentReduceEmi() {
        val pays = plan.take(3).map { Payment(it.dueDate, it.emi) }
        val before = LoanTracker.evaluate(terms, pays, d(2027, 4, 10))
        val after = LoanTracker.applyPrepayment(before, 3_000_000, d(2027, 4, 10), PrepaymentMode.REDUCE_EMI)
        assertEquals(9, after.plan.size)
        assertTrue(after.plan.first().emi < plan[0].emi)
        assertEquals(d(2028, 1, 1), after.plan.last().dueDate) // same maturity
        assertEquals(0L, after.plan.last().closingBalance)
        assertTrue(LoanSummary.of(after).totalInterest < plan.sumOf { it.interest })
    }

    @Test
    fun prepaymentThenContinuePaying() {
        val pays = plan.take(3).map { Payment(it.dueDate, it.emi) }
        val before = LoanTracker.evaluate(terms, pays, d(2027, 4, 10))
        val after = LoanTracker.applyPrepayment(before, 3_000_000, d(2027, 4, 10), PrepaymentMode.REDUCE_EMI)
        val s = LoanTracker.evaluate(after.terms, after.plan.map { Payment(it.dueDate, it.emi) }, d(2028, 2, 1), after.carry)
        assertTrue(s.isClosed)
        assertEquals(10_000_000L, s.principalPaid)
    }

    @Test
    fun prepaymentClearsLoan() {
        val before = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 2, 1), plan[0].emi)), d(2027, 2, 10))
        val after = LoanTracker.applyPrepayment(before, 20_000_000, d(2027, 2, 10), PrepaymentMode.REDUCE_TENURE)
        assertTrue(after.isClosed)
        assertTrue(after.plan.isEmpty() || after.outstandingPrincipal == 0L)
    }

    @Test
    fun prepaymentMustCoverUnpaidInterest() {
        val before = LoanTracker.evaluate(terms, emptyList(), d(2027, 3, 5)) // 2 months unpaid interest
        assertFailsWith<IllegalArgumentException> {
            LoanTracker.applyPrepayment(before, 100_000, d(2027, 3, 5), PrepaymentMode.REDUCE_EMI)
        }
        val ok = LoanTracker.applyPrepayment(before, 1_000_000, d(2027, 3, 5), PrepaymentMode.REDUCE_EMI)
        assertEquals(10_000_000L - (1_000_000L - 200_000L), ok.outstandingPrincipal)
    }

    @Test
    fun prepaymentFlatReflattens() {
        val t = LoanTerms(10_000_000, d(2027, 1, 1), d(2027, 2, 1), InterestType.FLAT, 1000, 12)
        val p = Schedule.generate(t)
        val before = LoanTracker.evaluate(t, p.take(2).map { Payment(it.dueDate, it.emi) }, d(2027, 3, 10))
        val after = LoanTracker.applyPrepayment(before, 2_000_000, d(2027, 3, 10), PrepaymentMode.REDUCE_EMI)
        assertEquals(10, after.plan.size)
        assertEquals(after.outstandingPrincipal, after.plan.sumOf { it.principal })
        assertTrue(after.plan.sumOf { it.interest } < p.drop(2).sumOf { it.interest })
    }

    @Test
    fun summaryOfSchedule() {
        val sum = LoanSummary.ofSchedule(plan)
        assertEquals(plan.sumOf { it.interest }, sum.totalInterest)
        assertEquals(10_000_000L + sum.totalInterest, sum.totalPayable)
        assertEquals(d(2028, 1, 1), sum.payoffDate)
        assertEquals(10_000_000L, sum.remainingPrincipal)
    }

    @Test
    fun summaryMidLoan() {
        val s = LoanTracker.evaluate(terms, plan.take(6).map { Payment(it.dueDate, it.emi) }, d(2027, 7, 10))
        val sum = LoanSummary.of(s)
        assertEquals(plan.take(6).sumOf { it.interest }, sum.paidInterest)
        assertEquals(plan.drop(6).sumOf { it.interest }, sum.remainingInterest)
        assertEquals(plan.sumOf { it.interest }, sum.totalInterest)
        assertEquals(plan[5].closingBalance, sum.remainingPrincipal)
        assertNotNull(sum.payoffDate)
    }

    @Test
    fun rateChangeAppliesFromItsDayOn() {
        // From 2027-03-15 the rate is 15%: the 1 Mar charge stays at 12%, the 1 Apr one is at 15%.
        val floating = terms.copy(rateChanges = listOf(RateChange(d(2027, 3, 15), 1500)))
        assertEquals(1200, floating.rateOn(d(2027, 3, 14)))
        assertEquals(1500, floating.rateOn(d(2027, 3, 15)))
        val pays = plan.take(2).map { Payment(it.dueDate, it.emi) }
        val s = LoanTracker.evaluate(floating, pays, d(2027, 3, 20))
        assertEquals(plan[1].closingBalance, s.outstandingPrincipal)
        // Next charge (1 Apr): what is owed × 15% / 12.
        assertEquals(java.math.BigDecimal(plan[1].closingBalance).multiply(java.math.BigDecimal("0.0125")).setScale(0, java.math.RoundingMode.HALF_EVEN).toLong(),
            s.nextInterest)
    }

    @Test
    fun recordedSplitWinsOverTheFormula() {
        // The bank took 1,200 interest (formula: 1,000) and 8,000 principal: the balance follows the bank.
        val s = LoanTracker.evaluate(terms, listOf(Payment(d(2027, 2, 1), 920_000, principal = 800_000, interest = 120_000)), d(2027, 2, 2))
        assertEquals(10_000_000 - 800_000, s.outstandingPrincipal)
        assertEquals(0L, s.unpaidInterest)
        assertEquals(120_000L, s.interestPaid)
    }
}
