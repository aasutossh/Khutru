package app.khutru.core.money

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

sealed class ExprResult {
    /** [value] is the exact result; use [toMinor] to round it to the currency's minor units. */
    data class Success(val value: BigDecimal) : ExprResult() {
        /** Half-even rounding to the currency decimals; null if it does not fit in a Long. */
        fun toMinor(currency: Currency): Long? = value.toMinorUnits(currency)
    }

    /** [position] is the 0-based character index in the input where the problem was found. */
    data class Error(val message: String, val position: Int) : ExprResult()
}

/**
 * Calculator for the amount field: + - × ÷ * / parentheses, decimals and percentages.
 * "1200+13%" means 1200 + 13% of 1200; elsewhere "n%" is n/100 ("200*10%" = 20).
 */
object AmountExpression {
    fun evaluate(expr: String): ExprResult = try {
        ExprResult.Success(Parser(Digits.fromDevanagari(expr)).parseAll())
    } catch (e: Parser.Fail) {
        ExprResult.Error(e.message, e.position)
    }

    private const val MAX_DEPTH = 64
    private val DIV_CONTEXT = MathContext(34, RoundingMode.HALF_EVEN)
    private val HUNDRED = BigDecimal(100)

    private class Parser(private val s: String) {
        class Fail(override val message: String, val position: Int) : Exception(message)

        private var i = 0

        private fun fail(msg: String, pos: Int = i): Nothing = throw Fail(msg, pos)

        private fun skipWs() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun peek(): Char? {
            skipWs()
            return s.getOrNull(i)
        }

        fun parseAll(): BigDecimal {
            if (peek() == null) fail("Empty expression")
            val v = expr(0)
            val c = peek()
            if (c != null) fail(if (c == ')') "Unbalanced ')'" else "Unexpected '$c'")
            return v
        }

        private fun expr(depth: Int): BigDecimal {
            var (left, _) = term(depth)
            while (true) {
                val op = peek()
                if (op != '+' && op != '-' && op != '−' && op != '–') return left
                i++
                val (right, isPercent) = term(depth)
                val operand = if (isPercent) left.multiply(right) else right
                left = if (op == '+') left.add(operand) else left.subtract(operand)
            }
        }

        /** Returns the value and whether the term is a bare percentage like "13%". */
        private fun term(depth: Int): Pair<BigDecimal, Boolean> {
            var (left, pure) = factor(depth)
            while (true) {
                val op = peek()
                when (op) {
                    '*', '×' -> {
                        i++
                        left = left.multiply(factor(depth).first)
                    }
                    '/', '÷' -> {
                        i++
                        val pos = i
                        val right = factor(depth).first
                        if (right.signum() == 0) fail("Division by zero", pos)
                        left = left.divide(right, DIV_CONTEXT)
                    }
                    else -> return left to pure
                }
                pure = false
            }
        }

        private fun factor(depth: Int): Pair<BigDecimal, Boolean> {
            if (depth > MAX_DEPTH) fail("Expression too deeply nested")
            val c = peek() ?: fail("Unexpected end of expression", s.length)
            var value: BigDecimal
            when {
                c == '-' || c == '−' || c == '–' -> {
                    i++
                    return factor(depth + 1).first.negate() to false
                }
                c == '+' -> {
                    i++
                    return factor(depth + 1).first to false
                }
                c == '(' -> {
                    i++
                    value = expr(depth + 1)
                    if (peek() != ')') fail("Missing ')'", s.length.coerceAtMost(i))
                    i++
                }
                c.isDigit() || c == '.' -> value = number()
                else -> fail("Unexpected '$c'")
            }
            var percent = false
            while (peek() == '%') {
                i++
                value = value.divide(HUNDRED)
                percent = true
            }
            return value to percent
        }

        private fun number(): BigDecimal {
            val start = i
            var dot = false
            val sb = StringBuilder()
            while (i < s.length) {
                val ch = s[i]
                if (ch in '0'..'9') sb.append(ch)
                else if (ch == ',') { /* thousands separator */ }
                else if (ch == '.' && !dot) { dot = true; sb.append(ch) }
                else break
                i++
            }
            if (sb.none { it in '0'..'9' }) fail("Invalid number", start)
            return BigDecimal(sb.toString().let { if (it.endsWith(".")) it + "0" else it })
        }
    }
}
