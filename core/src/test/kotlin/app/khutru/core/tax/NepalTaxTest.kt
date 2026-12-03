package app.khutru.core.tax

import org.junit.Assert.assertEquals
import org.junit.Test

class NepalTaxTest {
    private val s = NepalTaxSchedules.FY_2083_84
    private fun rs(x: Long) = x * 100

    @Test fun slabs2083() {
        // 18 lakh, no deductions: 1% of 10L + 10% of 5L + 20% of 3L = 10,000 + 50,000 + 60,000.
        assertEquals(rs(120_000), NepalTax.compute(TaxInput(rs(1_800_000)), s).annualTax)
        // Top band: 50 lakh -> 10k + 50k + 200k + 405k + 29% of 10L (290k).
        assertEquals(rs(955_000), NepalTax.compute(TaxInput(rs(5_000_000)), s).annualTax)
    }

    @Test fun ssfWaivesFirstBandAndRetirementIsCapped() {
        // 12 lakh with 3 lakh SSF: deduction capped at min(3L, 5L, 4L) = 3L -> taxable 9L, all in 1% band, waived.
        val r = NepalTax.compute(TaxInput(rs(1_200_000), retirementContributions = rs(300_000), ssfContributor = true), s)
        assertEquals(rs(900_000), r.taxableIncome); assertEquals(0, r.annualTax)
        // Cap at 1/3 of income.
        assertEquals(rs(200_000), NepalTax.compute(TaxInput(rs(600_000), retirementContributions = rs(400_000)), s).retirementDeduction)
        // Cap at 5 lakh.
        assertEquals(rs(500_000), NepalTax.compute(TaxInput(rs(3_000_000), retirementContributions = rs(900_000)), s).retirementDeduction)
    }

    @Test fun insuranceAndFemaleRebate() {
        val r = NepalTax.compute(TaxInput(rs(1_800_000), lifeInsurancePremium = rs(60_000), healthInsurancePremium = rs(10_000), female = true), s)
        assertEquals(rs(50_000), r.insuranceDeduction)
        // Taxable 17.5L: 10k + 50k + 50k = 110k; 10% rebate -> 99k.
        assertEquals(rs(99_000), r.annualTax)
    }

    @Test fun withholdingRespreadsRemainingTax() {
        assertEquals(rs(10_000), NepalTax.monthlyWithholding(rs(120_000), 0, 12))
        // After 4 months at 10k, a raise makes the year 168k: 128k left over 8 months = 16k.
        assertEquals(rs(16_000), NepalTax.monthlyWithholding(rs(168_000), rs(40_000), 8))
        assertEquals(0, NepalTax.monthlyWithholding(rs(30_000), rs(40_000), 3))
    }
}
