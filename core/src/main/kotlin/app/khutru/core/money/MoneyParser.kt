package app.khutru.core.money

import java.math.BigDecimal

object MoneyParser {
    // [sign] [currency junk] [sign] number [junk]; junk = letters, currency symbols, '.', '/' and '-' (as in "500/-")
    private val pattern = Regex("""^([-−+]?)(?:[\p{L}\p{M}\p{Sc}]+\.?)?([-−+]?)(\d+(?:\.\d*)?|\.\d+)[\p{L}\p{M}\p{Sc}./\-]*$""")
    private val noise = Regex("""[\s  ,]""")

    /**
     * Parses user-typed money text ("Rs. 1,23,456.78", "NPR 500", "₹1,000", "१,२३४.५६") into minor units.
     * Extra decimals are rounded half-even. Returns null for text that is not a plain amount
     * or does not fit in a Long.
     */
    fun parse(text: String, currency: Currency): Long? {
        var s = Digits.fromDevanagari(text).replace(noise, "")
        var negative = false
        if (s.startsWith("(") && s.endsWith(")")) {
            negative = true
            s = s.substring(1, s.length - 1)
        }
        val m = pattern.matchEntire(s) ?: return null
        if (m.groupValues[1] in NEGATIVE || m.groupValues[2] in NEGATIVE) negative = true
        val value = BigDecimal(m.groupValues[3].let { if (it.endsWith(".")) it + "0" else it })
        return (if (negative) value.negate() else value).toMinorUnits(currency)
    }

    private val NEGATIVE = setOf("-", "−")
}
