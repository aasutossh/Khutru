package app.khutru.core.loan

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardAndSalaryTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test
    fun creditCardAvailableAndUtilization() {
        val c = CreditCardStatus(limit = 10_000_000, owed = 2_500_000)
        assertEquals(7_500_000L, c.available)
        assertEquals("25.00", c.utilizationPercent.toPlainString())
        assertFalse(c.isOverLimit)
        assertFalse(c.wouldExceedLimit(7_500_000))
        assertTrue(c.wouldExceedLimit(7_500_001))
        assertEquals(10_000_000L, c.afterExpense(7_500_000).owed)
    }

    @Test
    fun creditCardOverLimitAndZeroLimit() {
        val over = CreditCardStatus(1_000_000, 1_200_000)
        assertTrue(over.isOverLimit)
        assertEquals(-200_000L, over.available)
        assertEquals("120.00", over.utilizationPercent.toPlainString())
        assertEquals("0.00", CreditCardStatus(0, 0).utilizationPercent.toPlainString())
        assertEquals("100", CreditCardStatus(0, 5).utilizationPercent.toPlainString())
        assertFailsWith<IllegalArgumentException> { CreditCardStatus(-1, 0) }
    }

    @Test
    fun utilizationRounding() {
        assertEquals("33.33", CreditCardStatus(300, 100).utilizationPercent.toPlainString())
    }

    @Test
    fun statementPeriodAndDueDate() {
        val cycle = CreditCardCycle(statementDay = 15, dueDay = 5)
        val p = cycle.periodFor(d(2027, 3, 10))
        assertEquals(d(2027, 2, 16), p.start)
        assertEquals(d(2027, 3, 15), p.end)
        assertEquals(d(2027, 4, 5), p.dueDate) // due day earlier than statement day -> next month
        val q = cycle.periodFor(d(2027, 3, 15)) // statement day belongs to the closing period
        assertEquals(d(2027, 3, 15), q.end)
        val r = cycle.periodFor(d(2027, 3, 16))
        assertEquals(d(2027, 3, 16), r.start)
        assertEquals(d(2027, 4, 15), r.end)
    }

    @Test
    fun dueDateSameMonthWhenAfterStatement() {
        val cycle = CreditCardCycle(statementDay = 5, dueDay = 25)
        assertEquals(d(2027, 3, 25), cycle.periodFor(d(2027, 3, 1)).dueDate)
    }

    @Test
    fun cycleMonthEndClampingAndYearBoundary() {
        val cycle = CreditCardCycle(statementDay = 31, dueDay = 30)
        val feb = cycle.periodFor(d(2027, 2, 10))
        assertEquals(d(2027, 2, 28), feb.end)
        assertEquals(d(2027, 2, 1), feb.start) // previous statement was Jan 31
        assertEquals(d(2027, 3, 30), feb.dueDate)
        val dec = cycle.periodFor(d(2027, 12, 31))
        assertEquals(d(2027, 12, 31), dec.end)
        assertEquals(d(2028, 1, 30), dec.dueDate)
        val leap = CreditCardCycle(30, 31).periodFor(d(2028, 2, 20))
        assertEquals(d(2028, 2, 29), leap.end)
        assertEquals(d(2028, 3, 31), leap.dueDate)
    }

    private val ssfEmployee = DeductionRule("SSF employee 11%", DeductionShare.EMPLOYEE, "acc-ssf", percentOfBasicBp = 1100)
    private val ssfEmployer = DeductionRule("SSF employer 20%", DeductionShare.EMPLOYER, "acc-ssf", percentOfBasicBp = 2000)
    private val cit = DeductionRule("CIT", DeductionShare.EMPLOYEE, "acc-cit", fixedAmount = 500_000)

    @Test
    fun salarySplitSumsExactly() {
        val r = SalaryDeductions.split(10_000_000, listOf(ssfEmployee, ssfEmployer, cit), basic = 6_000_000)
        assertEquals(660_000L, r.lines[1].amount)
        assertEquals(1_200_000L, r.lines[2].amount)
        assertEquals(500_000L, r.lines[3].amount)
        assertEquals(2_360_000L, r.totalDeductions)
        assertEquals(7_640_000L, r.netTakeHome)
        assertEquals(SalaryLineKind.INCOME, r.lines.first().kind)
        assertEquals(SalaryLineKind.TAKE_HOME, r.lines.last().kind)
        assertEquals("acc-ssf", r.lines[1].accountId)
        assertEquals(DeductionShare.EMPLOYER, r.lines[2].share)
        val transfers = r.lines.filter { it.kind == SalaryLineKind.TRANSFER }.sumOf { it.amount }
        assertEquals(r.gross, transfers + r.lines.last().amount)
        assertEquals(r.gross, r.lines.first().amount)
    }

    @Test
    fun salaryEmployerShareOnTop() {
        // Gross Rs 1,00,000 excludes the employer's SSF 20% (Rs 12,000 on basic Rs 60,000).
        val r = SalaryDeductions.split(10_000_000, listOf(ssfEmployee, ssfEmployer, cit), basic = 6_000_000,
            employerMode = EmployerShareMode.ON_TOP)
        assertEquals(10_000_000L, r.gross)
        assertEquals(11_200_000L, r.totalIncome)
        assertEquals(11_200_000L, r.lines.first().amount)
        assertEquals(2_360_000L, r.totalDeductions)
        // Take-home only loses the employee SSF 11% and CIT, not the employer share.
        assertEquals(10_000_000L - 660_000L - 500_000L, r.netTakeHome)
        assertEquals(r.totalIncome, r.totalDeductions + r.netTakeHome)
    }

    @Test
    fun salaryRoundingHalfEven() {
        // 11% of 100.05 NPR = 11.0055 NPR = 1100.55 paisa -> 1101
        val r = SalaryDeductions.split(10_005, listOf(ssfEmployee))
        assertEquals(1_101L, r.lines[1].amount)
        assertEquals(10_005L, r.totalDeductions + r.netTakeHome)
    }

    @Test
    fun salaryNoRulesAndValidation() {
        val r = SalaryDeductions.split(5_000_000, emptyList())
        assertEquals(5_000_000L, r.netTakeHome)
        assertEquals(2, r.lines.size)
        assertFailsWith<IllegalArgumentException> { SalaryDeductions.split(100, listOf(cit)) }
        assertFailsWith<IllegalArgumentException> { DeductionRule("x", DeductionShare.EMPLOYEE, "a") }
        assertFailsWith<IllegalArgumentException> { DeductionRule("x", DeductionShare.EMPLOYEE, "a", 100, 100) }
    }
}
