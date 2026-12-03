package app.khutru.core.money

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

data class FormatOptions(
    val showSymbol: Boolean = true,
    val showDecimals: Boolean = true,
    /** Drop ".00" when the fraction is all zeros ("Rs. 1,000" but "Rs. 1,000.50"). */
    val hideZeroDecimals: Boolean = false,
    /** NPR-style grouping currencies: 1.2L, 3.4Cr; others: 1.2K, 3.4M. */
    val compact: Boolean = false,
    val devanagariDigits: Boolean = false,
    /** Privacy mask: the amount is replaced by bullets, the symbol is kept. */
    val masked: Boolean = false,
)

internal object Digits {
    private const val DEVANAGARI_ZERO = '०'

    fun toDevanagari(s: String): String = buildString(s.length) {
        for (c in s) append(if (c in '0'..'9') DEVANAGARI_ZERO + (c - '0') else c)
    }

    fun fromDevanagari(s: String): String = buildString(s.length) {
        for (c in s) append(if (c in '०'..'९') '0' + (c - DEVANAGARI_ZERO) else c)
    }
}

object MoneyFormatter {
    const val MASK = "••••"

    private class Unit(val divisor: BigDecimal, val suffix: String)

    private val lakhUnits = listOf(Unit(BigDecimal("10000000"), "Cr"), Unit(BigDecimal("100000"), "L"))
    private val thousandUnits = listOf(
        Unit(BigDecimal("1000000000"), "B"),
        Unit(BigDecimal("1000000"), "M"),
        Unit(BigDecimal("1000"), "K"),
    )

    fun format(minor: Long, currency: Currency, options: FormatOptions = FormatOptions()): String {
        val abs = BigInteger.valueOf(minor).abs()
        val number = when {
            options.masked -> MASK
            options.compact -> compact(abs, currency, options)
            else -> plain(abs, currency, options)
        }
        val sign = if (minor < 0 && !options.masked) "-" else ""
        val digits = if (options.devanagariDigits && !options.masked) Digits.toDevanagari(number) else number
        if (!options.showSymbol) return sign + digits
        val gap = if (currency.symbolSpacing) " " else ""
        return when (currency.symbolPosition) {
            SymbolPosition.PREFIX -> sign + currency.symbol + gap + digits
            SymbolPosition.SUFFIX -> sign + digits + gap + currency.symbol
        }
    }

    private fun plain(abs: BigInteger, currency: Currency, options: FormatOptions): String {
        val d = currency.decimals
        val s = abs.toString().padStart(d + 1, '0')
        val intPart = group(s.dropLast(d), currency.grouping)
        val frac = s.takeLast(d)
        val showFrac = d > 0 && options.showDecimals && !(options.hideZeroDecimals && frac.all { it == '0' })
        return if (showFrac) "$intPart.$frac" else intPart
    }

    private fun compact(abs: BigInteger, currency: Currency, options: FormatOptions): String {
        val major = BigDecimal(abs, currency.decimals)
        val units = if (currency.grouping == Grouping.LAKH) lakhUnits else thousandUnits
        var idx = units.indexOfFirst { major >= it.divisor }
        if (idx < 0) return plain(abs, currency, options.copy(hideZeroDecimals = true))
        var rounded = round(major, units[idx])
        // e.g. 99.95L rounds to 100.0L, which reads better as 1Cr
        while (idx > 0 && rounded.multiply(units[idx].divisor) >= units[idx - 1].divisor) {
            idx--
            rounded = round(major, units[idx])
        }
        return rounded.stripTrailingZeros().toPlainString() + units[idx].suffix
    }

    private fun round(major: BigDecimal, unit: Unit): BigDecimal =
        major.divide(unit.divisor).setScale(1, RoundingMode.HALF_EVEN)

    internal fun group(intPart: String, grouping: Grouping): String {
        if (intPart.length <= 3) return intPart
        val head = intPart.dropLast(3)
        val tail = intPart.takeLast(3)
        val size = if (grouping == Grouping.LAKH) 2 else 3
        val parts = ArrayList<String>()
        var end = head.length
        while (end > 0) {
            val start = maxOf(0, end - size)
            parts.add(head.substring(start, end))
            end = start
        }
        parts.reverse()
        return parts.joinToString(",") + "," + tail
    }
}
