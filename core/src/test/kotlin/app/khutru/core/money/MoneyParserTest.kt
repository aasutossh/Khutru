package app.khutru.core.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MoneyParserTest {
    private fun npr(s: String) = MoneyParser.parse(s, Currencies.NPR)

    @Test fun plainAndGrouped() {
        assertEquals(50_000, npr("500"))
        assertEquals(12_345_678, npr("1,23,456.78"))
        assertEquals(12_345_678, npr("123,456.78"))
        assertEquals(12_345_678, npr("1,2,3,4,5,6.78"))
        assertEquals(12_345_678, npr("123456.78"))
        assertEquals(50, npr(".5"))
        assertEquals(500, npr("5."))
        assertEquals(0, npr("0"))
    }

    @Test fun symbolsAndCodes() {
        assertEquals(12_345_600, npr("Rs. 1,23,456"))
        assertEquals(12_345_600, npr("Rs 1,23,456"))
        assertEquals(12_345_600, npr("Rs.1,23,456"))
        assertEquals(12_345_600, npr("rs. 123456"))
        assertEquals(50_000, npr("NPR 500"))
        assertEquals(50_000, npr("500 NPR"))
        assertEquals(50_000, npr("  NPR 500  "))
        assertEquals(50_000, npr("500/-"))
        assertEquals(50_000, npr("रू 500"))
        assertEquals(100_000, MoneyParser.parse("₹1,000", Currencies.INR))
        assertEquals(100_000, MoneyParser.parse("$ 1,000", Currencies.USD))
    }

    @Test fun devanagariDigits() {
        assertEquals(123_456, npr("१,२३४.५६"))
        assertEquals(12_345_600, npr("रू १,२३,४५६"))
        assertEquals(50_000, npr("Rs. ५००"))
    }

    @Test fun negatives() {
        assertEquals(-50_000, npr("-500"))
        assertEquals(-50_000, npr("−500"))
        assertEquals(-50_000, npr("-Rs. 500"))
        assertEquals(-50_000, npr("Rs. -500"))
        assertEquals(-50_000, npr("(500)"))
        assertEquals(50_000, npr("+500"))
    }

    @Test fun roundingHalfEven() {
        assertEquals(100, npr("1.005"))
        assertEquals(102, npr("1.015"))
        assertEquals(102, npr("1.0151"))
        assertEquals(101, npr("1.0149"))
        assertEquals(2, MoneyParser.parse("2.5", Currencies.JPY))
        assertEquals(4, MoneyParser.parse("3.5", Currencies.JPY))
        assertEquals(1_234, MoneyParser.parse("1.2345", Currencies.KWD))
        assertEquals(1_236, MoneyParser.parse("1.2355", Currencies.KWD))
        assertEquals(1_234_567, MoneyParser.parse("1,234.567", Currencies.KWD))
        assertEquals(-2, MoneyParser.parse("-2.5", Currencies.JPY))
    }

    @Test fun rejectsInvalid() {
        assertNull(npr(""))
        assertNull(npr("   "))
        assertNull(npr("abc"))
        assertNull(npr("Rs."))
        assertNull(npr("."))
        assertNull(npr("1.2.3"))
        assertNull(npr("12abc34"))
        assertNull(npr("5 Rs 3"))
        assertNull(npr("1e5"))
        assertNull(npr("1+2"))
    }

    @Test fun overflowIsNull() {
        assertNull(npr("99999999999999999999"))
        assertEquals(Long.MAX_VALUE, MoneyParser.parse("92233720368547758.07", Currencies.USD))
        assertNull(MoneyParser.parse("92233720368547758.08", Currencies.USD))
    }

    @Test fun roundTripsWithFormatter() {
        for (minor in listOf(0L, 1L, 99_999L, 100_000L, 12_345_678_900L, -123_450L)) {
            val text = MoneyFormatter.format(minor, Currencies.NPR)
            assertEquals(minor, npr(text), text)
            val dev = MoneyFormatter.format(minor, Currencies.NPR, FormatOptions(devanagariDigits = true))
            assertEquals(minor, npr(dev), dev)
        }
    }
}
