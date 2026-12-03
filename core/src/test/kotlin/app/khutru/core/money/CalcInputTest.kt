package app.khutru.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalcInputTest {
    private fun type(keys: String, decimals: Int = 2): String =
        keys.split(" ").fold("") { acc, k -> CalcInput.apply(acc, k, decimals) }

    @Test fun digitsAndDecimals() {
        assertEquals("1250.5", type("1 2 5 0 . 5"))
        assertEquals("0.25", type(". 2 5 9"))          // third decimal ignored
        assertEquals("7", type("0 7"))                  // no leading zero
        assertEquals("12", type("1 2 .", 0) .let { CalcInput.apply(it, ".", 0) })
    }

    @Test fun operatorsReplaceEachOther() {
        assertEquals("100×", type("1 0 0 + ×"))
        assertEquals("100-", type("1 0 0 . −"))         // dangling point dropped
        assertEquals("", type("+"))                     // cannot start with +
        assertEquals("-5", type("− 5"))
        assertEquals("-", type("− +"))
    }

    @Test fun equalsEvaluates() {
        assertEquals("1500", type("1 2 0 0 + 3 0 0 ="))
        assertEquals("33.33", type("1 0 0 ÷ 3 ="))
        assertEquals("250", type("1 0 0 0 ÷ 4 + ="))     // trailing operator ignored
        assertEquals("", type("1 2 C"))
        assertEquals("1", type("1 2 ⌫"))
    }

    @Test fun detectsExpressions() {
        assertTrue(CalcInput.isExpression("10+2"))
        assertFalse(CalcInput.isExpression("-10"))
        assertFalse(CalcInput.isExpression("10"))
    }
}
