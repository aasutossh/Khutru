package app.khutru.core.sms

import java.math.BigDecimal
import java.math.RoundingMode

object AmountParser {
    private val NUMBER = Regex("""\d+(\.\d+)?""")

    /** "1,50,000.50", "Rs. 2,000", "NPR 1,500.00" -> minor units (paisa). Returns null for junk or non-positive values. */
    fun parseMinor(raw: String, locale: AmountLocale = AmountLocale.COMMA): Long? {
        var s = raw.trim().replace(Regex("""(?i)^(?:npr|nrs\.?|rs\.?|रु\.?)"""), "").filter { !it.isWhitespace() }
        s = s.trimEnd(',', '.')
        s = when (locale) {
            AmountLocale.COMMA -> s.replace(",", "")
            AmountLocale.DOT -> s.replace(".", "").replace(',', '.')
        }
        if (!NUMBER.matches(s)) return null
        val minor = BigDecimal(s).movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        if (minor.signum() <= 0 || minor.compareTo(BigDecimal(Long.MAX_VALUE)) > 0) return null
        return minor.toLong()
    }
}
