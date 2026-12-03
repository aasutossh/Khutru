package app.khutru.core.money

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FxTest {
    private fun bd(s: String) = BigDecimal(s)
    private val d = { m: Int, day: Int -> LocalDate.of(2026, m, day) }

    @Test fun scalingBetweenDecimals() {
        // 100.00 USD at 133.5 = 13,350.00 NPR
        assertEquals(1_335_000, Fx.convert(10_000, Currencies.USD, Currencies.NPR, bd("133.5")))
        // 1000 JPY (0 decimals) at 0.9 = 900.00 NPR
        assertEquals(90_000, Fx.convert(1000, Currencies.JPY, Currencies.NPR, bd("0.9")))
        // 1,000.00 NPR at 0.0023 = 2.300 KWD
        assertEquals(2_300, Fx.convert(100_000, Currencies.NPR, Currencies.KWD, bd("0.0023")))
        // 1.000 KWD at 435 = 435.00 NPR
        assertEquals(43_500, Fx.convert(1000, Currencies.KWD, Currencies.NPR, bd("435")))
        // NPR -> JPY: 1,000.00 NPR at 1.1 = 1100 JPY
        assertEquals(1100, Fx.convert(100_000, Currencies.NPR, Currencies.JPY, bd("1.1")))
        assertEquals(-1_335_000, Fx.convert(-10_000, Currencies.USD, Currencies.NPR, bd("133.5")))
        assertEquals(0, Fx.convert(0, Currencies.USD, Currencies.NPR, bd("133.5")))
    }

    @Test fun halfEvenRounding() {
        assertEquals(2, Fx.convert(5, Currencies.JPY, Currencies.KRW, bd("0.5")))
        assertEquals(4, Fx.convert(7, Currencies.JPY, Currencies.KRW, bd("0.5")))
        assertEquals(-2, Fx.convert(-5, Currencies.JPY, Currencies.KRW, bd("0.5")))
        // 0.05 USD at 133.55 = 6.6775 NPR -> 6.68
        assertEquals(668, Fx.convert(5, Currencies.USD, Currencies.NPR, bd("133.55")))
        // 1 cent at 0.5 = 0.5 cent -> 0 (even), 3 cents at 0.5 = 1.5 -> 2
        assertEquals(0, Fx.convert(1, Currencies.USD, Currencies.EUR, bd("0.5")))
        assertEquals(2, Fx.convert(3, Currencies.USD, Currencies.EUR, bd("0.5")))
    }

    @Test fun rejectsNonPositiveRate() {
        assertFailsWith<IllegalArgumentException> { Fx.convert(1, Currencies.USD, Currencies.NPR, BigDecimal.ZERO) }
        assertFailsWith<IllegalArgumentException> { Fx.convert(1, Currencies.USD, Currencies.NPR, bd("-1")) }
        assertFailsWith<IllegalArgumentException> { FxRate(d(1, 1), "USD", "NPR", BigDecimal.ZERO) }
    }

    @Test fun overflowThrows() {
        assertFailsWith<ArithmeticException> { Fx.convert(Long.MAX_VALUE, Currencies.USD, Currencies.NPR, bd("2")) }
    }

    @Test fun latestRateOnOrBeforeDate() {
        val book = FxRateBook(listOf(
            FxRate(d(3, 10), "USD", "NPR", bd("135")),
            FxRate(d(3, 1), "USD", "NPR", bd("133")),
            FxRate(d(3, 20), "USD", "NPR", bd("137")),
        ))
        assertNull(book.rate("USD", "NPR", d(2, 28)))
        assertEquals(bd("133"), book.rate("USD", "NPR", d(3, 1)))
        assertEquals(bd("133"), book.rate("USD", "NPR", d(3, 9)))
        assertEquals(bd("135"), book.rate("USD", "NPR", d(3, 10)))
        assertEquals(bd("135"), book.rate("usd", "npr", d(3, 19)))
        assertEquals(bd("137"), book.rate("USD", "NPR", d(12, 31)))
    }

    @Test fun missingRateIsNullNeverOne() {
        val book = FxRateBook(listOf(FxRate(d(3, 1), "USD", "NPR", bd("133"))))
        assertNull(book.rate("EUR", "NPR", d(3, 5)))
        assertNull(book.rate("USD", "INR", d(3, 5)))
        assertNull(FxRateBook().rate("USD", "NPR", d(3, 5)))
        assertNull(book.convert(100, Currencies.EUR, Currencies.NPR, d(3, 5)))
    }

    @Test fun sameCurrencyIsIdentity() {
        val book = FxRateBook()
        assertEquals(BigDecimal.ONE, book.rate("NPR", "NPR", d(1, 1)))
        assertEquals(12_345, book.convert(12_345, Currencies.NPR, Currencies.NPR, d(1, 1)))
    }

    @Test fun inverseRate() {
        val book = FxRateBook(listOf(FxRate(d(3, 1), "NPR", "USD", bd("0.008"))))
        assertEquals(0, bd("125").compareTo(book.rate("USD", "NPR", d(3, 5))))
        assertNull(book.rate("USD", "NPR", d(2, 1)))
        // 10.00 USD via the inverse = 1,250.00 NPR
        assertEquals(125_000, book.convert(1000, Currencies.USD, Currencies.NPR, d(3, 5)))
    }

    @Test fun inverseUsesMostRecentOfDirectAndInverse() {
        val book = FxRateBook(listOf(
            FxRate(d(3, 1), "USD", "NPR", bd("130")),
            FxRate(d(3, 5), "NPR", "USD", bd("0.01")),
        ))
        assertEquals(bd("130"), book.rate("USD", "NPR", d(3, 4)))
        assertEquals(0, bd("100").compareTo(book.rate("USD", "NPR", d(3, 6))))
        // direct wins on a tie
        val tie = FxRateBook(listOf(
            FxRate(d(3, 1), "USD", "NPR", bd("130")),
            FxRate(d(3, 1), "NPR", "USD", bd("0.01")),
        ))
        assertEquals(bd("130"), tie.rate("USD", "NPR", d(3, 1)))
    }

    @Test fun laterEntryWinsOnSameDate() {
        val book = FxRateBook(listOf(
            FxRate(d(3, 1), "USD", "NPR", bd("130")),
            FxRate(d(3, 1), "USD", "NPR", bd("131")),
        ))
        assertEquals(bd("131"), book.rate("USD", "NPR", d(3, 1)))
    }

    @Test fun bookConvertUsesDateRate() {
        val book = FxRateBook(listOf(
            FxRate(d(3, 1), "USD", "NPR", bd("133")),
            FxRate(d(4, 1), "USD", "NPR", bd("140")),
        ))
        assertEquals(133_000, book.convert(1000, Currencies.USD, Currencies.NPR, d(3, 15)))
        assertEquals(140_000, book.convert(1000, Currencies.USD, Currencies.NPR, d(4, 15)))
    }
}
