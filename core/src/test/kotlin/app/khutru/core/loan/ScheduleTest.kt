package app.khutru.core.loan

import java.time.LocalDate
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScheduleTest {
    private val start = LocalDate.of(2027, 1, 1)
    private val first = LocalDate.of(2027, 2, 1)

    private fun terms(
        p: Long,
        type: InterestType = InterestType.REDUCING,
        bp: Int = 1200,
        n: Int? = 60,
        emi: Long? = null,
        comp: Compounding = Compounding.MONTHLY,
        firstDue: LocalDate = first,
    ) = LoanTerms(p, start, firstDue, type, bp, n, emi, comp, LoanDirection.BORROWED)

    private fun assertConsistent(terms: LoanTerms, s: List<Installment>) {
        assertEquals(terms.principal, s.sumOf { it.principal })
        assertEquals(0L, s.last().closingBalance)
        assertEquals(terms.principal, s.first().openingBalance)
        s.forEach {
            assertEquals(it.emi, it.principal + it.interest)
            assertEquals(it.openingBalance - it.principal, it.closingBalance)
            assertTrue(it.principal > 0)
        }
        s.zipWithNext().forEach { (a, b) -> assertEquals(a.closingBalance, b.openingBalance) }
        assertEquals((1..s.size).toList(), s.map { it.no })
    }

    @Test
    fun reducingKnownEmi() {
        val t = terms(100_000_000)
        val s = Schedule.generate(t)
        assertEquals(60, s.size)
        assertEquals(2_224_445L, s.first().emi) // 22,244.45 NPR
        assertEquals(1_000_000L, s.first().interest) // 10,000.00 NPR first month
        assertConsistent(t, s)
        // all but the last installment are equal
        assertTrue(s.dropLast(1).all { it.emi == 2_224_445L })
        assertTrue(kotlin.math.abs(s.last().emi - 2_224_445L) < 60)
    }

    @Test
    fun reducingCrossCheckAgainstDoubleFormulaAndIteration() {
        val p = 100_000_000.0
        val r = 0.01
        val n = 60
        val emiD = p * r * (1 + r).pow(n) / ((1 + r).pow(n) - 1)
        val s = Schedule.generate(terms(100_000_000))
        assertTrue(kotlin.math.abs(emiD - s.first().emi) <= 0.5 + 1e-6, "emi $emiD vs ${s.first().emi}")
        // independent: closed-form balance after k payments B_k = P(1+r)^k - emi((1+r)^k-1)/r
        for (k in listOf(1, 12, 30, 59)) {
            val b = p * (1 + r).pow(k) - emiD * ((1 + r).pow(k) - 1) / r
            assertTrue(kotlin.math.abs(b - s[k - 1].closingBalance) < 100.0, "balance k=$k $b vs ${s[k - 1].closingBalance}")
        }
        // total interest ~ n*emi - P
        val totalInterest = s.sumOf { it.interest }
        assertTrue(kotlin.math.abs(totalInterest - (n * emiD - p)) < 100.0)
        assertEquals(s.sumOf { it.emi } - 100_000_000L, totalInterest)
    }

    @Test
    fun anotherKnownFigure() {
        // 5,00,000 at 10% for 36 months -> EMI 16,133.59 (independently computed)
        val s = Schedule.generate(terms(50_000_000, bp = 1000, n = 36))
        assertEquals(1_613_359L, s.first().emi)
    }

    @Test
    fun zeroPercentLoanWithTenure() {
        for (type in InterestType.values()) {
            val t = terms(120_000_000, type = type, bp = 0, n = 12)
            val s = Schedule.generate(t)
            assertEquals(12, s.size)
            assertTrue(s.all { it.emi == 10_000_000L && it.interest == 0L })
            assertConsistent(t, s)
        }
    }

    @Test
    fun noneWithRateIgnoresRate() {
        val s = Schedule.generate(terms(1_000_000, type = InterestType.NONE, bp = 1500, n = 4))
        assertTrue(s.all { it.interest == 0L && it.emi == 250_000L })
    }

    @Test
    fun zeroPercentRoundingLastAbsorbs() {
        val t = terms(1_000_000, type = InterestType.NONE, bp = 0, n = 3)
        val s = Schedule.generate(t)
        assertEquals(listOf(333_333L, 333_333L, 333_334L), s.map { it.emi })
        assertConsistent(t, s)
    }

    @Test
    fun emiOnlyFriendLoan() {
        val t = terms(5_000_000, type = InterestType.NONE, bp = 0, n = null, emi = 500_000)
        val s = Schedule.generate(t)
        assertEquals(10, s.size)
        assertTrue(s.all { it.emi == 500_000L })
        assertConsistent(t, s)
    }

    @Test
    fun emiOnlyLastInstallmentSmaller() {
        val t = terms(5_200_000, type = InterestType.NONE, bp = 0, n = null, emi = 500_000)
        val s = Schedule.generate(t)
        assertEquals(11, s.size)
        assertEquals(200_000L, s.last().emi)
        assertConsistent(t, s)
    }

    @Test
    fun reducingWithEmiDerivesTenure() {
        // 22,244.45 EMI on the 10 lakh / 12% loan gives ~60 installments
        val t = terms(100_000_000, n = null, emi = 2_224_445)
        val s = Schedule.generate(t)
        assertTrue(s.size in 59..61, "size ${s.size}")
        assertConsistent(t, s)
        assertTrue(s.last().emi <= 2_224_445L + 1)
    }

    @Test
    fun reducingEmiTooSmallRejected() {
        // monthly interest is 10,000.00 NPR; EMI of 10,000 never reduces principal
        assertFailsWith<IllegalArgumentException> {
            Schedule.generate(terms(100_000_000, n = null, emi = 1_000_000))
        }
    }

    @Test
    fun flatWithTenure() {
        // 1,00,000 at 10% flat for 12 months: interest 10,000, EMI 9,166.67
        val t = terms(10_000_000, type = InterestType.FLAT, bp = 1000, n = 12)
        val s = Schedule.generate(t)
        assertEquals(12, s.size)
        assertEquals(1_000_000L, s.sumOf { it.interest })
        assertEquals(11_000_000L, s.sumOf { it.emi })
        assertEquals(916_666L, s.first().emi) // 833,333 + 83,333; the last installment absorbs the remainder
        assertConsistent(t, s)
    }

    @Test
    fun flatTwoYears() {
        val t = terms(10_000_000, type = InterestType.FLAT, bp = 1000, n = 24)
        val s = Schedule.generate(t)
        assertEquals(2_000_000L, s.sumOf { it.interest })
        assertConsistent(t, s)
    }

    @Test
    fun flatWithEmi() {
        // 60,000 principal, 12% flat, EMI 6,000: interest/month 600, principal/month 5,400 -> 12 installments
        val t = terms(6_000_000, type = InterestType.FLAT, bp = 1200, n = null, emi = 600_000)
        val s = Schedule.generate(t)
        assertEquals(12, s.size)
        assertTrue(s.all { it.interest == 60_000L })
        assertConsistent(t, s)
    }

    @Test
    fun compoundingChangesEffectiveRate() {
        val monthly = Schedule.generate(terms(100_000_000)).first().emi
        val quarterly = Schedule.generate(terms(100_000_000, comp = Compounding.QUARTERLY)).first().emi
        val yearly = Schedule.generate(terms(100_000_000, comp = Compounding.YEARLY)).first().emi
        assertTrue(yearly < quarterly && quarterly < monthly)
        // yearly 12%: monthly rate = 1.12^(1/12)-1
        val r = 1.12.pow(1.0 / 12) - 1
        val emiD = 100_000_000.0 * r * (1 + r).pow(60) / ((1 + r).pow(60) - 1)
        assertTrue(kotlin.math.abs(emiD - yearly) <= 1.0)
    }

    @Test
    fun monthEndClampingNoDrift() {
        val t = terms(1_000_000, type = InterestType.NONE, bp = 0, n = 14, firstDue = LocalDate.of(2027, 1, 31))
        val s = Schedule.generate(t)
        assertEquals(LocalDate.of(2027, 1, 31), s[0].dueDate)
        assertEquals(LocalDate.of(2027, 2, 28), s[1].dueDate)
        assertEquals(LocalDate.of(2027, 3, 31), s[2].dueDate)
        assertEquals(LocalDate.of(2027, 4, 30), s[3].dueDate)
        assertEquals(LocalDate.of(2027, 5, 31), s[4].dueDate)
        assertEquals(LocalDate.of(2028, 2, 29), s[13].dueDate) // leap year, still anchored on 31
    }

    @Test
    fun yearBoundary() {
        val t = terms(1_000_000, type = InterestType.NONE, bp = 0, n = 3, firstDue = LocalDate.of(2027, 11, 15))
        assertEquals(listOf("2027-11-15", "2027-12-15", "2028-01-15"), Schedule.generate(t).map { it.dueDate.toString() })
    }

    @Test
    fun validation() {
        assertFailsWith<IllegalArgumentException> { terms(0) }
        assertFailsWith<IllegalArgumentException> { terms(100, n = null, emi = null) }
        assertFailsWith<IllegalArgumentException> { terms(100, n = 0) }
        assertFailsWith<IllegalArgumentException> { terms(100, firstDue = LocalDate.of(2026, 12, 1)) }
    }
}
