package app.khutru.core.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MoneyFormatterTest {
    private fun npr(major: Long, opts: FormatOptions = FormatOptions()) =
        MoneyFormatter.format(major * 100, Currencies.NPR, opts)

    @Test fun lakhEdgeCases() {
        assertEquals("Rs. 0.00", npr(0))
        assertEquals("Rs. 999.00", npr(999))
        assertEquals("Rs. 1,000.00", npr(1000))
        assertEquals("Rs. 99,999.00", npr(99999))
        assertEquals("Rs. 1,00,000.00", npr(100000))
        assertEquals("Rs. 1,00,00,000.00", npr(10_000_000))
        assertEquals("Rs. 12,34,56,789.00", npr(123_456_789))
    }

    @Test fun lakhWithMinorUnits() {
        assertEquals("Rs. 0.01", MoneyFormatter.format(1, Currencies.NPR))
        assertEquals("Rs. 12,34,56,789.00", MoneyFormatter.format(12_345_678_900, Currencies.NPR))
        assertEquals("Rs. 1,234.56", MoneyFormatter.format(123_456, Currencies.NPR))
    }

    @Test fun thousandGrouping() {
        assertEquals("$123,456,789.00", MoneyFormatter.format(12_345_678_900, Currencies.USD))
        assertEquals("$100,000.00", MoneyFormatter.format(10_000_000, Currencies.USD))
        assertEquals("$999.99", MoneyFormatter.format(99_999, Currencies.USD))
    }

    @Test fun negatives() {
        assertEquals("-Rs. 1,234.50", MoneyFormatter.format(-123_450, Currencies.NPR))
        assertEquals("-Rs. 1,00,000.00", npr(-100000))
        assertEquals("-$0.05", MoneyFormatter.format(-5, Currencies.USD))
        assertEquals("-1,234.50", MoneyFormatter.format(-123_450, Currencies.NPR, FormatOptions(showSymbol = false)))
        assertEquals("Rs. 92,23,37,20,36,85,47,758.07", MoneyFormatter.format(Long.MAX_VALUE, Currencies.NPR))
        // Long.MIN_VALUE has no positive counterpart in Long; must not overflow
        assertEquals("-$92,233,720,368,547,758.08", MoneyFormatter.format(Long.MIN_VALUE, Currencies.USD))
    }

    @Test fun threeDecimalKwd() {
        assertEquals("KD 1,234.567", MoneyFormatter.format(1_234_567, Currencies.KWD))
        assertEquals("KD 0.005", MoneyFormatter.format(5, Currencies.KWD))
        assertEquals("-KD 0.050", MoneyFormatter.format(-50, Currencies.KWD))
        assertEquals("KD 1,000", MoneyFormatter.format(1_000_000, Currencies.KWD, FormatOptions(hideZeroDecimals = true)))
    }

    @Test fun zeroDecimalCurrencies() {
        assertEquals("¥1,234,567", MoneyFormatter.format(1_234_567, Currencies.JPY))
        assertEquals("¥0", MoneyFormatter.format(0, Currencies.JPY))
        assertEquals("-₩1,000", MoneyFormatter.format(-1000, Currencies.KRW))
        assertEquals("¥1,234,567", MoneyFormatter.format(1_234_567, Currencies.JPY, FormatOptions(showDecimals = false)))
    }

    @Test fun inrAndSymbolSpacing() {
        assertEquals("₹1,00,000.00", MoneyFormatter.format(10_000_000, Currencies.INR))
        assertEquals("AED 5.00", MoneyFormatter.format(500, Currencies.AED))
        assertEquals("£5.00", MoneyFormatter.format(500, Currencies.GBP))
    }

    @Test fun suffixSymbolCustomCurrency() {
        val xof = Currency("XOF", "CFA", 0, Grouping.THOUSAND, SymbolPosition.SUFFIX, symbolSpacing = true)
        assertEquals("1,000 CFA", MoneyFormatter.format(1000, xof))
        assertEquals("-1,000 CFA", MoneyFormatter.format(-1000, xof))
        assertEquals("•••• CFA", MoneyFormatter.format(1000, xof, FormatOptions(masked = true)))
    }

    @Test fun decimalOptions() {
        assertEquals("Rs. 1,000", npr(1000, FormatOptions(hideZeroDecimals = true)))
        assertEquals("Rs. 1,000.50", MoneyFormatter.format(100_050, Currencies.NPR, FormatOptions(hideZeroDecimals = true)))
        assertEquals("Rs. 1,234", MoneyFormatter.format(123_456, Currencies.NPR, FormatOptions(showDecimals = false)))
        assertEquals("1,000.00", npr(1000, FormatOptions(showSymbol = false)))
    }

    @Test fun compactNpr() {
        val c = FormatOptions(compact = true)
        assertEquals("Rs. 1.2L", MoneyFormatter.format(12_000_000, Currencies.NPR, c))
        assertEquals("Rs. 3.4Cr", MoneyFormatter.format(3_400_000_000, Currencies.NPR, c))
        assertEquals("Rs. 1L", npr(100000, c))
        assertEquals("Rs. 1Cr", npr(10_000_000, c))
        assertEquals("Rs. 99,999", npr(99999, c))
        assertEquals("Rs. 0", npr(0, c))
        assertEquals("-Rs. 2.5L", npr(-250000, c))
        // 99.95L rounds to 100.0L, promoted to 1Cr
        assertEquals("Rs. 1Cr", npr(9_995_000, c))
        assertEquals("Rs. 99.9L", npr(9_990_000, c))
        assertEquals("Rs. 1,234.50", MoneyFormatter.format(123_450, Currencies.NPR, c))
    }

    @Test fun compactOthers() {
        val c = FormatOptions(compact = true)
        assertEquals("$1.2K", MoneyFormatter.format(120_000, Currencies.USD, c))
        assertEquals("$3.4M", MoneyFormatter.format(340_000_000, Currencies.USD, c))
        assertEquals("$999", MoneyFormatter.format(99_900, Currencies.USD, c))
        assertEquals("$1M", MoneyFormatter.format(99_995_000, Currencies.USD, c))
        assertEquals("$2.5B", MoneyFormatter.format(250_000_000_000, Currencies.USD, c))
        assertEquals("¥1.5K", MoneyFormatter.format(1500, Currencies.JPY, c))
        assertEquals("KD 1.2K", MoneyFormatter.format(1_200_000, Currencies.KWD, c))
    }

    @Test fun devanagariDigits() {
        val o = FormatOptions(devanagariDigits = true)
        assertEquals("Rs. १,२३४.५६", MoneyFormatter.format(123_456, Currencies.NPR, o))
        assertEquals("-Rs. १२,३४,५६७.००", MoneyFormatter.format(-123_456_700, Currencies.NPR, o))
        assertEquals("Rs. १.२L", MoneyFormatter.format(12_000_000, Currencies.NPR, o.copy(compact = true)))
        assertEquals("०१२३४५६७८९", Digits.toDevanagari("0123456789"))
    }

    @Test fun privacyMask() {
        val m = FormatOptions(masked = true)
        assertEquals("Rs. ••••", npr(1234, m))
        assertEquals("Rs. ••••", npr(-1234, m))
        assertEquals("$••••", MoneyFormatter.format(5, Currencies.USD, m))
        assertEquals("••••", npr(1, m.copy(showSymbol = false)))
    }

    @Test fun registryLookup() {
        assertEquals(Currencies.NPR, Currencies.find("npr"))
        assertEquals(Grouping.LAKH, Currencies.require("LKR").grouping)
        assertEquals(3, Currencies.require("KWD").decimals)
        assertNull(Currencies.find("ZZZ"))
        assertEquals(Currencies.builtIn.size, Currencies.builtIn.map { it.code }.toSet().size)
        for (code in listOf("NPR", "INR", "PKR", "BDT", "LKR", "USD", "EUR", "GBP", "AUD", "CAD", "JPY", "CNY", "AED", "QAR", "SAR", "KWD", "MYR", "KRW")) {
            assertNotNull(Currencies.find(code), code)
        }
        for (code in listOf("NPR", "INR", "PKR", "BDT", "LKR")) assertEquals(Grouping.LAKH, Currencies.require(code).grouping)
        assertEquals(Grouping.THOUSAND, Currencies.USD.grouping)
    }

    @Test fun customCurrencyRegistration() {
        val c = Currency("TST", "T", 4, Grouping.LAKH)
        Currencies.register(c)
        assertEquals(c, Currencies.find("tst"))
        assertEquals("T1,00,000.0000", MoneyFormatter.format(1_000_000_000, c))
    }
}
