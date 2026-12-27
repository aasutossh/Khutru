package app.khutru.core.loan

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

internal val MC: MathContext = MathContext.DECIMAL128

/** Round half-even to whole minor units. */
internal fun BigDecimal.toMinor(): Long = setScale(0, RoundingMode.HALF_EVEN).longValueExact()

object Schedule {

    /**
     * Amortization schedule. The last installment absorbs rounding so principal sums exactly to
     * the loan principal and the closing balance is 0. [firstNo] is the number of the first installment.
     */
    fun generate(terms: LoanTerms, firstNo: Int = 1): List<Installment> {
        var opening = terms.principal
        return split(terms).mapIndexed { idx, (principal, interest) ->
            val closing = opening - principal
            Installment(firstNo + idx, terms.dueDate(idx + 1), principal + interest, principal, interest, opening, closing)
                .also { opening = closing }
        }
    }

    /** Effective monthly rate as a fraction (0.01 = 1%). */
    fun monthlyRate(terms: LoanTerms, annualRateBp: Int = terms.annualRateBp): BigDecimal {
        if (terms.interestType == InterestType.NONE || annualRateBp == 0) return BigDecimal.ZERO
        val annual = BigDecimal(annualRateBp).divide(BigDecimal(10000), MC)
        return when (terms.compounding) {
            Compounding.MONTHLY -> annual.divide(BigDecimal(12), MC)
            // Fractional powers via double precision (~1e-16 relative), then back to BigDecimal.
            Compounding.QUARTERLY -> BigDecimal(Math.pow(1.0 + annual.toDouble() / 4.0, 1.0 / 3.0) - 1.0, MC)
            Compounding.YEARLY -> BigDecimal(Math.pow(1.0 + annual.toDouble(), 1.0 / 12.0) - 1.0, MC)
        }
    }

    /** (principal, interest) per installment. */
    private fun split(terms: LoanTerms): List<Pair<Long, Long>> =
        if (terms.interestType == InterestType.FLAT) flat(terms) else amortize(terms)

    private fun amortize(terms: LoanTerms): List<Pair<Long, Long>> {
        val p = terms.principal
        val rate = monthlyRate(terms)
        val n = terms.tenureMonths
        val emi: Long = if (n != null) {
            val pd = BigDecimal(p)
            if (rate.signum() == 0) {
                pd.divide(BigDecimal(n), MC).toMinor()
            } else {
                val f = BigDecimal.ONE.add(rate).pow(n, MC)
                pd.multiply(rate).multiply(f).divide(f.subtract(BigDecimal.ONE), MC).toMinor()
            }
        } else {
            terms.emi!!
        }
        val out = ArrayList<Pair<Long, Long>>()
        var opening = p
        var i = 1
        while (opening > 0) {
            require(i <= LoanTerms.MAX_INSTALLMENTS) { "EMI too small: loan would exceed ${LoanTerms.MAX_INSTALLMENTS} installments" }
            val interest = BigDecimal(opening).multiply(rate).toMinor()
            val last = (n != null && i == n) || opening + interest <= emi || emi - interest >= opening
            val principal = if (last) opening else emi - interest
            require(principal > 0) { "EMI does not cover the periodic interest" }
            out += principal to interest
            opening -= principal
            i++
        }
        return out
    }

    private fun flat(terms: LoanTerms): List<Pair<Long, Long>> {
        val p = terms.principal
        val annual = BigDecimal(terms.annualRateBp).divide(BigDecimal(10000), MC)
        val n = terms.tenureMonths
        if (n != null) {
            val total = BigDecimal(p).multiply(annual).multiply(BigDecimal(n)).divide(BigDecimal(12), MC).toMinor()
            val intPer = total / n
            val prinPer = p / n
            return List(n) { i ->
                if (i == n - 1) (p - prinPer * (n - 1)) to (total - intPer * (n - 1)) else prinPer to intPer
            }
        }
        val emi = terms.emi!!
        val intPer = BigDecimal(p).multiply(annual).divide(BigDecimal(12), MC).toMinor()
        val prinPer = emi - intPer
        require(prinPer > 0) { "EMI does not cover the periodic interest" }
        val count = (p + prinPer - 1) / prinPer
        require(count <= LoanTerms.MAX_INSTALLMENTS) { "EMI too small: loan would exceed ${LoanTerms.MAX_INSTALLMENTS} installments" }
        val n2 = count.toInt()
        return List(n2) { i -> if (i == n2 - 1) (p - prinPer * (n2 - 1)) to intPer else prinPer to intPer }
    }
}
