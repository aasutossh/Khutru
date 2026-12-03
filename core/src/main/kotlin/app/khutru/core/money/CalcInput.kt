package app.khutru.core.money

import java.math.RoundingMode

/**
 * Key handling for the amount calculator keypad. The expression keeps the display symbols (× ÷ and ASCII -, +), which
 * [AmountExpression] accepts.
 */
object CalcInput {
    const val CLEAR = "C"
    const val BACK = "⌫"
    const val EQUALS = "="
    val OPERATORS = listOf("+", "−", "×", "÷")
    private const val OPS = "+-×÷"
    private const val MAX_LEN = 40

    fun isExpression(expr: String): Boolean = expr.drop(1).any { it in OPS }

    /** Applies one key; [decimals] caps digits after the point (the currency's minor digits). */
    fun apply(cur: String, key: String, decimals: Int = 2): String = when (key) {
        CLEAR -> ""
        BACK -> cur.dropLast(1)
        EQUALS -> evaluate(cur, decimals) ?: cur
        "." -> {
            val last = lastNumber(cur)
            when {
                decimals == 0 || '.' in last -> cur
                last.isEmpty() -> cur + "0."
                else -> cur + "."
            }
        }
        in OPERATORS -> {
            val op = if (key == "−") "-" else key
            val trimmed = cur.trimEnd('.')
            when {
                trimmed.isEmpty() -> if (op == "-") "-" else cur        // only a minus sign may start an amount
                trimmed == "-" -> trimmed                                 // "-" then "+" keeps the sign
                trimmed.last() in OPS -> trimmed.dropLast(1) + op         // a second operator replaces the first
                else -> trimmed + op
            }
        }
        else -> {
            if (key.length != 1 || !key[0].isDigit() || cur.length >= MAX_LEN) cur
            else {
                val last = lastNumber(cur)
                when {
                    '.' in last && last.substringAfter('.').length >= decimals -> cur // no more decimals than the currency has
                    last == "0" -> cur.dropLast(1) + key                              // no leading zeros
                    else -> cur + key
                }
            }
        }
    }

    /** Plain result of an expression ("1200+300" → "1500"), or null when it does not evaluate. */
    fun evaluate(expr: String, decimals: Int = 2): String? {
        if (expr.isBlank()) return null
        val r = AmountExpression.evaluate(expr.trimEnd { it in OPS || it == '.' }) as? ExprResult.Success ?: return null
        return r.value.setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    private fun lastNumber(cur: String) = cur.takeLastWhile { it.isDigit() || it == '.' }
}
