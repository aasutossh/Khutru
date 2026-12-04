package app.khutru.core.tax

/** One band of a tax schedule: income up to [upTo] (minor units, null = no limit) taxed at [bp] basis points. */
data class TaxBand(val upTo: Long?, val bp: Int)

/**
 * A Nepal individual income-tax schedule for one fiscal year. Amounts are paisa (NPR minor units).
 * The first band is the 1% Social Security Tax, waived for SSF contributors.
 */
data class TaxSchedule(
    val fiscalYear: String,
    val bands: List<TaxBand>,
    /** Retirement contributions (SSF, CIT, EPF) are deductible up to the lowest of actual, this cap, and 1/3 of income. */
    val retirementCap: Long,
    val lifeInsuranceCap: Long,
    val healthInsuranceCap: Long,
    /** Rebate on tax for women with only salary income, in basis points of the tax. */
    val femaleRebateBp: Int,
    val note: String,
    /** Couple (married, "joint") slabs where the year has them; null = one schedule for everyone. */
    val marriedBands: List<TaxBand>? = null,
    /** Premium on insurance of one's own private house: deductible up to this. */
    val houseInsuranceCap: Long = 5_000L * 100,
    /** Extra deduction for working in a remote area, by category A (most remote) to E. */
    val remoteArea: Map<Char, Long> = mapOf('A' to 50_000L * 100, 'B' to 40_000L * 100, 'C' to 30_000L * 100, 'D' to 20_000L * 100, 'E' to 10_000L * 100),
    /** Donations to approved (tax-exempt) organisations: the lowest of actual, this cap and [donationShareBp] of income. */
    val donationCap: Long = 100_000L * 100,
    val donationShareBp: Int = 500,
    /** Medical tax credit: this share of approved medical expenses, at most [medicalCreditCap]. */
    val medicalCreditBp: Int = 1500,
    val medicalCreditCap: Long = 750L * 100,
)

object NepalTaxSchedules {
    private const val LAKH = 100_000L * 100 // Rs 1 lakh in paisa

    /** Finance Act 2083 (FY 2083/84, from 1 Shrawan 2083). One schedule for single and married. */
    val FY_2083_84 = TaxSchedule(
        fiscalYear = "2083/84",
        bands = listOf(TaxBand(10 * LAKH, 100), TaxBand(15 * LAKH, 1000), TaxBand(25 * LAKH, 2000), TaxBand(40 * LAKH, 2700), TaxBand(null, 2900)),
        retirementCap = 5 * LAKH, lifeInsuranceCap = 40_000L * 100, healthInsuranceCap = 20_000L * 100, femaleRebateBp = 1000,
        note = "1% up to 10 lakh (waived with SSF), 10% to 15 lakh, 20% to 25 lakh, 27% to 40 lakh, 29% above.",
    )

    /** FY 2082/83, single filer. */
    val FY_2082_83 = TaxSchedule(
        fiscalYear = "2082/83",
        bands = listOf(TaxBand(5 * LAKH, 100), TaxBand(7 * LAKH, 1000), TaxBand(10 * LAKH, 2000), TaxBand(20 * LAKH, 3000), TaxBand(50 * LAKH, 3600), TaxBand(null, 3900)),
        retirementCap = 5 * LAKH, lifeInsuranceCap = 40_000L * 100, healthInsuranceCap = 20_000L * 100, femaleRebateBp = 1000,
        note = "Single: 1% up to 5 lakh, 10% to 7 lakh, 20% to 10 lakh, 30% to 20 lakh, 36% to 50 lakh, 39% above. " +
            "Married: 1% up to 6 lakh, 10% to 8 lakh, 20% to 11 lakh, 30% to 20 lakh, 36% to 50 lakh, 39% above.",
        marriedBands = listOf(TaxBand(6 * LAKH, 100), TaxBand(8 * LAKH, 1000), TaxBand(11 * LAKH, 2000), TaxBand(20 * LAKH, 3000), TaxBand(50 * LAKH, 3600), TaxBand(null, 3900)),
    )

    val all = listOf(FY_2083_84, FY_2082_83)

    /** Schedule for a fiscal year label like "2083/84"; the latest known one for later years. */
    fun forYear(label: String): TaxSchedule = all.firstOrNull { it.fiscalYear == label } ?: all.first()
}

data class TaxInput(
    /** Salary for the whole year, including employer contributions paid on top and bonuses. */
    val annualIncome: Long,
    /** SSF (employee + employer), CIT and EPF for the year. */
    val retirementContributions: Long = 0,
    val lifeInsurancePremium: Long = 0,
    val healthInsurancePremium: Long = 0,
    val ssfContributor: Boolean = false,
    val female: Boolean = false,
    /** Yearly premium on insuring one's own house. */
    val houseInsurancePremium: Long = 0,
    /** Remote-area category of the workplace, 'A' (most remote) to 'E', or null. */
    val remoteArea: Char? = null,
    /** Donations to approved organisations in the year. */
    val donations: Long = 0,
    /** Approved medical expenses in the year (for the medical tax credit). */
    val medicalExpenses: Long = 0,
    /** Use the couple slabs where the year has them. */
    val married: Boolean = false,
)

data class TaxBandResult(val band: TaxBand, val from: Long, val taxable: Long, val tax: Long)

data class TaxResult(
    val annualIncome: Long,
    val retirementDeduction: Long,
    val insuranceDeduction: Long,
    val taxableIncome: Long,
    val bands: List<TaxBandResult>,
    val rebate: Long,
    val annualTax: Long,
    val remoteDeduction: Long = 0,
    val donationDeduction: Long = 0,
    val medicalCredit: Long = 0,
)

object NepalTax {
    fun compute(input: TaxInput, s: TaxSchedule): TaxResult {
        val income = input.annualIncome.coerceAtLeast(0)
        val retirement = minOf(input.retirementContributions.coerceAtLeast(0), s.retirementCap, income / 3)
        val insurance = minOf(input.lifeInsurancePremium.coerceAtLeast(0), s.lifeInsuranceCap) +
            minOf(input.healthInsurancePremium.coerceAtLeast(0), s.healthInsuranceCap) +
            minOf(input.houseInsurancePremium.coerceAtLeast(0), s.houseInsuranceCap)
        val remote = input.remoteArea?.let { s.remoteArea[it.uppercaseChar()] } ?: 0
        val adjusted = (income - retirement - insurance - remote).coerceAtLeast(0)
        // Donations: the lowest of what was given, the cap, and a share of income after the other deductions.
        val donation = minOf(input.donations.coerceAtLeast(0), s.donationCap, adjusted * s.donationShareBp / 10_000)
        val taxable = (adjusted - donation).coerceAtLeast(0)
        var from = 0L
        val bands = if (input.married) s.marriedBands ?: s.bands else s.bands
        val rows = bands.mapIndexed { i, b ->
            val top = b.upTo ?: Long.MAX_VALUE
            val inBand = (minOf(taxable, top) - from).coerceAtLeast(0)
            val waived = i == 0 && input.ssfContributor
            val tax = if (waived) 0 else Math.round(inBand * b.bp / 10_000.0)
            TaxBandResult(b, from, inBand, tax).also { from = top }
        }.filter { it.taxable > 0 }
        val gross = rows.sumOf { it.tax }
        val rebate = if (input.female) Math.round(gross * s.femaleRebateBp / 10_000.0) else 0
        // Medical tax credit comes off the tax itself, never below zero.
        val medical = minOf(input.medicalExpenses.coerceAtLeast(0) * s.medicalCreditBp / 10_000, s.medicalCreditCap, gross - rebate)
        return TaxResult(income, retirement, insurance, taxable, rows, rebate, gross - rebate - medical, remote, donation, medical)
    }

    /**
     * Tax to withhold this month so the year's tax is spread over the months left, given what was withheld already.
     * Re-running it each month absorbs increments and bonuses: the remaining tax is re-spread.
     */
    fun monthlyWithholding(annualTax: Long, withheldSoFar: Long, monthsLeft: Int): Long =
        if (monthsLeft <= 0) (annualTax - withheldSoFar).coerceAtLeast(0)
        else ((annualTax - withheldSoFar).coerceAtLeast(0) + monthsLeft - 1) / monthsLeft
}
