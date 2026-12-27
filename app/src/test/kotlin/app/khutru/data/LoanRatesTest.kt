package app.khutru.data

import app.khutru.core.loan.RateChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LoanRatesTest {
    private val a = RateChange(LocalDate.of(2026, 12, 16), 739)
    private val b = RateChange(LocalDate.of(2027, 1, 16), 745)

    @Test fun roundTripsSortedAndOnePerDay() {
        val text = LoanRates.format(listOf(b, a))
        assertEquals("2026-12-16=739;2027-01-16=745", text)
        assertEquals(listOf(a, b), LoanRates.parse(text))
        assertEquals(listOf(a.copy(annualRateBp = 750), b), LoanRates.put(listOf(a, b), a.copy(annualRateBp = 750)))
        assertNull(LoanRates.format(emptyList()))
    }

    @Test fun badPartsAreSkipped() {
        assertEquals(listOf(a), LoanRates.parse("junk;2026-12-16=739;2026-13-01=700;2027-01-01=abc"))
        assertEquals(emptyList<RateChange>(), LoanRates.parse(null))
    }

    @Test fun percentsAndImpliedRate() {
        assertEquals(739, LoanRates.bp("7.39"))
        assertEquals(300, LoanRates.bp("3"))
        assertNull(LoanRates.bp("7.391"))
        assertNull(LoanRates.bp("-1"))
        assertEquals("7.39", LoanRates.percent(739))
        assertEquals("3", LoanRates.percent(300))
        // 8,623 interest on 14,36,720 owed: 8623 × 12 / 1436720 = 7.20%.
        assertEquals(720, LoanRates.impliedBp(862_300, 143_672_000))
        assertNull(LoanRates.impliedBp(0, 100))
    }
}
