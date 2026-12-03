package app.khutru.core.money

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.ConcurrentHashMap

enum class Grouping { LAKH, THOUSAND }

enum class SymbolPosition { PREFIX, SUFFIX }

/**
 * A currency definition. Amounts in this currency are `Long` minor units with [decimals] fractional digits.
 * Custom currencies are plain instances; use [Currencies.register] to make them findable by code.
 */
data class Currency(
    val code: String,
    val symbol: String,
    val decimals: Int,
    val grouping: Grouping = Grouping.THOUSAND,
    val symbolPosition: SymbolPosition = SymbolPosition.PREFIX,
    /** Whether a space separates the symbol from the number ("Rs. 1,000" vs "$1,000"). */
    val symbolSpacing: Boolean = false,
    val name: String = code,
) {
    init {
        require(code.isNotBlank()) { "Currency code must not be blank" }
        require(decimals in 0..6) { "decimals must be in 0..6, was $decimals" }
    }
}

/** Converts an exact major-unit amount to minor units (half-even); null if it does not fit in a Long. */
fun BigDecimal.toMinorUnits(currency: Currency): Long? = try {
    setScale(currency.decimals, RoundingMode.HALF_EVEN).unscaledValue().longValueExact()
} catch (e: ArithmeticException) {
    null
}

/** Minor units to an exact major-unit amount. */
fun Long.toMajorUnits(currency: Currency): BigDecimal = BigDecimal.valueOf(this, currency.decimals)

object Currencies {
    val NPR = Currency("NPR", "Rs.", 2, Grouping.LAKH, symbolSpacing = true, name = "Nepalese Rupee")
    val INR = Currency("INR", "₹", 2, Grouping.LAKH, name = "Indian Rupee")
    val PKR = Currency("PKR", "Rs", 2, Grouping.LAKH, symbolSpacing = true, name = "Pakistani Rupee")
    val BDT = Currency("BDT", "৳", 2, Grouping.LAKH, name = "Bangladeshi Taka")
    val LKR = Currency("LKR", "Rs", 2, Grouping.LAKH, symbolSpacing = true, name = "Sri Lankan Rupee")
    val USD = Currency("USD", "$", 2, name = "US Dollar")
    val EUR = Currency("EUR", "€", 2, name = "Euro")
    val GBP = Currency("GBP", "£", 2, name = "Pound Sterling")
    val AUD = Currency("AUD", "A$", 2, name = "Australian Dollar")
    val CAD = Currency("CAD", "C$", 2, name = "Canadian Dollar")
    val JPY = Currency("JPY", "¥", 0, name = "Japanese Yen")
    val CNY = Currency("CNY", "¥", 2, name = "Chinese Yuan")
    val AED = Currency("AED", "AED", 2, symbolSpacing = true, name = "UAE Dirham")
    val QAR = Currency("QAR", "QR", 2, symbolSpacing = true, name = "Qatari Riyal")
    val SAR = Currency("SAR", "SR", 2, symbolSpacing = true, name = "Saudi Riyal")
    val KWD = Currency("KWD", "KD", 3, symbolSpacing = true, name = "Kuwaiti Dinar")
    val MYR = Currency("MYR", "RM", 2, symbolSpacing = true, name = "Malaysian Ringgit")
    val KRW = Currency("KRW", "₩", 0, name = "South Korean Won")

    val builtIn: List<Currency> = listOf(
        NPR, INR, PKR, BDT, LKR, USD, EUR, GBP, AUD, CAD, JPY, CNY, AED, QAR, SAR, KWD, MYR, KRW,
    )

    private val registry = ConcurrentHashMap<String, Currency>().apply { builtIn.forEach { put(it.code, it) } }

    /** Adds or replaces a currency (e.g. a user-defined one) in the registry. */
    fun register(currency: Currency) {
        registry[currency.code.uppercase()] = currency
    }

    fun find(code: String): Currency? = registry[code.trim().uppercase()]

    fun require(code: String): Currency = find(code) ?: throw IllegalArgumentException("Unknown currency: $code")

    fun all(): List<Currency> = registry.values.sortedBy { it.code }
}
