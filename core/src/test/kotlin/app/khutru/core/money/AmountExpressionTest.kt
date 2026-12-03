package app.khutru.core.money

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AmountExpressionTest {
    private fun value(expr: String): BigDecimal {
        val r = AmountExpression.evaluate(expr)
        assertIs<ExprResult.Success>(r, "$expr -> $r")
        return r.value
    }

    private fun assertValue(expected: String, expr: String) {
        val v = value(expr)
        assertEquals(0, BigDecimal(expected).compareTo(v), "$expr = $v, expected $expected")
    }

    private fun assertError(expr: String): ExprResult.Error {
        val r = AmountExpression.evaluate(expr)
        assertIs<ExprResult.Error>(r, "$expr -> $r")
        return r
    }

    private fun minor(expr: String, c: Currency = Currencies.NPR): Long? =
        (AmountExpression.evaluate(expr) as ExprResult.Success).toMinor(c)

    @Test fun arithmetic() {
        assertValue("5", "2+3")
        assertValue("5", "2×3−1")
        assertValue("5", "2*3-1")
        assertValue("2.5", "10/4")
        assertValue("2.5", "10 ÷ 4")
        assertValue("14", "2+3*4")
        assertValue("20", "(2+3)*4")
        assertValue("9", "(1+2)*3")
        assertValue("-3", "-5+2")
        assertValue("7", "5- -2")
        assertValue("5", "+5")
        assertValue("6", "12/2/1")
        assertValue("3", "((1+2))")
        assertValue("5", "  2 +  3 ")
    }

    @Test fun decimalsAreExact() {
        assertValue("0.3", "0.1+0.2")
        assertValue("1250.75", "1,000.50+250.25")
        assertValue("0.5", ".5")
        assertValue("15", "१२+३")
    }

    @Test fun percentages() {
        assertValue("1356", "1200+13%")
        assertValue("1080", "1200-10%")
        assertValue("20", "200*10%")
        assertValue("0.5", "50%")
        assertValue("121", "100+10%+10%")
        assertValue("110", "100+(10%)*100")
        assertValue("0.01", "1%")
        assertValue("1200", "1000+20%")
        assertValue("5", "(50+50)*5%")
    }

    @Test fun conversionToMinorUnits() {
        assertEquals(135_600, minor("1200+13%"))
        assertEquals(33, minor("1/3"))
        assertEquals(67, minor("2/3"))
        assertEquals(12, minor("0.125"))
        assertEquals(14, minor("0.135"))
        assertEquals(100, minor("1/3*3"))
        assertEquals(2, minor("5/2", Currencies.JPY))
        assertEquals(4, minor("7/2", Currencies.JPY))
        assertEquals(333, minor("1/3", Currencies.KWD))
        assertEquals(-250, minor("-2.5"))
    }

    @Test fun conversionOverflowIsNull() {
        assertNull(minor("99999999999999999999"))
    }

    @Test fun errorsAreResultsNotExceptions() {
        assertError("")
        assertError("   ")
        assertError("+")
        assertError("2+")
        assertError("2+*3")
        assertError("*3")
        assertError("(1+2")
        assertError("1+2)")
        assertError("()")
        assertError("abc")
        assertError("1.2.3")
        assertError("2 3")
        assertError(".")
        assertError("5%%%x")
        assertEquals("Division by zero", assertError("1/0").message)
        assertEquals("Division by zero", assertError("1/(2-2)").message)
        assertEquals(2, assertError("1/0").position)
        assertEquals(2, assertError("1+x").position)
    }

    @Test fun deepNestingIsAnErrorNotACrash() {
        assertError("(".repeat(5000) + "1" + ")".repeat(5000))
        assertError("-".repeat(5000) + "1")
    }
}
