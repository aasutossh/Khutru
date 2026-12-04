package app.khutru.core.tax

import kotlin.test.Test
import kotlin.test.assertEquals

class TaxDeductionsTest {
    private val lakh = 100_000L * 100
    private val fy83 = NepalTaxSchedules.FY_2083_84
    private val fy82 = NepalTaxSchedules.FY_2082_83

    @Test fun houseInsuranceIsCappedAtFiveThousand() {
        val r = NepalTax.compute(TaxInput(annualIncome = 20 * lakh, houseInsurancePremium = 12_000L * 100), fy83)
        assertEquals(5_000L * 100, r.insuranceDeduction)
        assertEquals(20 * lakh - 5_000L * 100, r.taxableIncome)
    }

    @Test fun remoteAreaDeductionByCategory() {
        assertEquals(50_000L * 100, NepalTax.compute(TaxInput(annualIncome = 12 * lakh, remoteArea = 'A'), fy83).remoteDeduction)
        assertEquals(10_000L * 100, NepalTax.compute(TaxInput(annualIncome = 12 * lakh, remoteArea = 'e'), fy83).remoteDeduction)
    }

    @Test fun donationsTakeTheLowestOfActualFivePercentAndOneLakh() {
        // 5% of 12 lakh = 60,000 < 1 lakh given.
        assertEquals(60_000L * 100, NepalTax.compute(TaxInput(annualIncome = 12 * lakh, donations = 1 * lakh), fy83).donationDeduction)
        // 5% of 30 lakh = 1.5 lakh, so the 1 lakh cap applies.
        assertEquals(1 * lakh, NepalTax.compute(TaxInput(annualIncome = 30 * lakh, donations = 2 * lakh), fy83).donationDeduction)
        assertEquals(20_000L * 100, NepalTax.compute(TaxInput(annualIncome = 30 * lakh, donations = 20_000L * 100), fy83).donationDeduction)
    }

    @Test fun medicalCreditComesOffTheTax() {
        val without = NepalTax.compute(TaxInput(annualIncome = 15 * lakh), fy83)
        val with = NepalTax.compute(TaxInput(annualIncome = 15 * lakh, medicalExpenses = 40_000L * 100), fy83)
        // 15% of 40,000 = 6,000, capped at 750.
        assertEquals(750L * 100, with.medicalCredit)
        assertEquals(without.annualTax - 750L * 100, with.annualTax)
    }

    @Test fun marriedSlabsOnlyWhereTheYearHasThem() {
        val single = NepalTax.compute(TaxInput(annualIncome = 9 * lakh), fy82).annualTax
        val married = NepalTax.compute(TaxInput(annualIncome = 9 * lakh, married = true), fy82).annualTax
        // Single: 5L@1% + 2L@10% + 2L@20% = 5,000 + 20,000 + 40,000. Married: 6L@1% + 2L@10% + 1L@20% = 6,000 + 20,000 + 20,000.
        assertEquals(65_000L * 100, single)
        assertEquals(46_000L * 100, married)
        assertEquals(NepalTax.compute(TaxInput(annualIncome = 9 * lakh), fy83).annualTax,
            NepalTax.compute(TaxInput(annualIncome = 9 * lakh, married = true), fy83).annualTax)
    }
}
