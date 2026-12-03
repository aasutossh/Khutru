package app.khutru.core.money

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.util.TreeMap

object Fx {
    /**
     * Converts [minor] units of [from] into minor units of [to]. [rate] is how many major units of [to]
     * one major unit of [from] buys. Decimal scaling between currencies is handled; rounding is half-even.
     * Throws [ArithmeticException] if the result does not fit in a Long, [IllegalArgumentException] if rate <= 0.
     */
    fun convert(minor: Long, from: Currency, to: Currency, rate: BigDecimal): Long {
        require(rate.signum() > 0) { "rate must be positive" }
        return BigDecimal(minor).multiply(rate)
            .movePointRight(to.decimals - from.decimals)
            .setScale(0, RoundingMode.HALF_EVEN)
            .toBigIntegerExact()
            .longValueExact()
    }
}

/** 1 [from] = [rate] [to], effective from [date]. */
data class FxRate(val date: LocalDate, val from: String, val to: String, val rate: BigDecimal) {
    init {
        require(rate.signum() > 0) { "rate must be positive" }
    }
}

/** Manually entered rates. Lookups never invent a rate: a missing one is null, never 1.0. */
class FxRateBook(rates: Collection<FxRate> = emptyList()) {
    private val byPair = HashMap<Pair<String, String>, TreeMap<LocalDate, BigDecimal>>()

    init {
        // sorted by date so that, for the same date, the later entry in the input wins
        for (r in rates) {
            byPair.getOrPut(r.from.uppercase() to r.to.uppercase()) { TreeMap() }[r.date] = r.rate
        }
    }

    /**
     * Rate for [date]: the latest rate on or before it. Falls back to the inverse of the opposite pair
     * (the more recent of direct and inverse wins; direct on a tie). Same currency is 1 by identity.
     */
    fun rate(from: String, to: String, date: LocalDate): BigDecimal? {
        val f = from.uppercase()
        val t = to.uppercase()
        if (f == t) return BigDecimal.ONE
        val direct = byPair[f to t]?.floorEntry(date)
        val inverse = byPair[t to f]?.floorEntry(date)
        return when {
            direct == null && inverse == null -> null
            inverse == null -> direct!!.value
            direct == null || inverse.key > direct.key -> BigDecimal.ONE.divide(inverse.value, INVERSE_CONTEXT)
            else -> direct.value
        }
    }

    /** Converts using the rate for [date]; null if no rate is known. */
    fun convert(minor: Long, from: Currency, to: Currency, date: LocalDate): Long? {
        if (from.code.equals(to.code, ignoreCase = true)) return minor
        val r = rate(from.code, to.code, date) ?: return null
        return Fx.convert(minor, from, to, r)
    }

    private companion object {
        val INVERSE_CONTEXT = MathContext(20, RoundingMode.HALF_EVEN)
    }
}
