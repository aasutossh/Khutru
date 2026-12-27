package app.khutru.data

import app.khutru.core.loan.RateChange
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * A floating loan's rate history, stored on the loan as text ("2026-12-16=739;2027-01-16=745": from that day, annual
 * basis points) so it syncs with the loan row itself. Banks in Nepal publish a new base rate every month or so; a
 * loan's rate is that base plus a fixed premium, so either figure can be typed.
 */
object LoanRates {
    fun parse(s: String?): List<RateChange> = s.orEmpty().split(';').mapNotNull { part ->
        val (d, bp) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(d.trim()) }.getOrNull() ?: return@mapNotNull null
        bp.trim().toIntOrNull()?.takeIf { it in 0..10_000 }?.let { RateChange(date, it) }
    }.sortedBy { it.from }.distinctBy { it.from }

    fun format(changes: List<RateChange>): String? =
        changes.sortedBy { it.from }.distinctBy { it.from }.joinToString(";") { "${it.from}=${it.annualRateBp}" }.ifEmpty { null }

    /** [changes] with [c] in place (one rate a day: a change on the same day replaces the old one). */
    fun put(changes: List<RateChange>, c: RateChange): List<RateChange> = (changes.filter { it.from != c.from } + c).sortedBy { it.from }

    /** "12.5" (percent, up to 2 decimals) as basis points, or null. */
    fun bp(percent: String): Int? = percent.trim().toBigDecimalOrNull()?.takeIf { it.scale() <= 2 && it.signum() >= 0 }
        ?.movePointRight(2)?.toInt()?.takeIf { it in 0..10_000 }

    fun percent(bp: Int): String = BigDecimal(bp).movePointLeft(2).stripTrailingZeros().toPlainString()

    /**
     * The yearly rate a month's [interest] on [owed] works out to (basis points), the way the app charges it: owed ×
     * rate / 12. A lender counting days comes out a little different month to month, so it is a guide, not a fact.
     */
    fun impliedBp(interest: Long, owed: Long): Int? {
        if (interest <= 0 || owed <= 0) return null
        return BigDecimal(interest).multiply(BigDecimal(120_000)).divide(BigDecimal(owed), 0, RoundingMode.HALF_UP).toInt().takeIf { it in 1..10_000 }
    }
}
