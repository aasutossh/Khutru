package app.khutru.core.sms

/**
 * A first guess at the parts of a bank SMS, so "Teach this SMS" opens with them already marked and the user only
 * confirms or re-taps. Ranges line up with [PatternBuilder.tokens] (the date may span several tokens).
 */
data class TeachGuess(
    val amount: IntRange? = null,
    val account: IntRange? = null,
    val balance: IntRange? = null,
    val date: IntRange? = null,
    val directionWord: IntRange? = null,
    val direction: Direction? = null,
)

object SmsGuesser {
    private val RE = RegexOption.IGNORE_CASE
    private const val NUM = """[0-9](?:[0-9]|,(?=[0-9]))*(?:\.[0-9]+)?"""
    private val CURRENCY_NUM = Regex("""(?:NPR|NRs\.?|Rs\.?|रु\.?)\s*($NUM)""", RE)
    private val BALANCE = Regex(
        """\b(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|bal(?:ance)?)\b[^0-9\n]{0,15}?(?:NPR|NRs\.?|Rs\.?)?\s*($NUM)""", RE,
    )
    private const val MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*"
    private val DATE = Regex(
        """(?<![0-9])(?:[0-9]{1,2}[/-][0-9]{1,2}[/-](?:[0-9]{4}|[0-9]{2})|[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}|[0-9]{1,2}[- ]?$MONTH[- ]?(?:[0-9]{4}|[0-9]{2}))""" +
            """(?![0-9])(?:,?\s+[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?(?:\s*[ap]\.?m\.?\b)?)?""",
        RE,
    )
    private val ACCOUNT_LABEL = Regex("""\b(?:a/?c|acct?|account|card)\b(?:\s*(?:no\.?|number|ending(?:\s+with)?))?[\s.:#-]*$""", RE)

    /** Dates (with an optional time) in the message, for the "Tap the date" step. */
    fun dates(body: String): List<IntRange> = DATE.findAll(body).map { it.range }.toList()

    fun guess(body: String): TeachGuess {
        val tokens = PatternBuilder.tokens(body)
        val numbers = tokens.filter { it.kind == SmsToken.Kind.NUMBER }
        fun tokenAt(i: Int) = numbers.firstOrNull { i in it.range }?.range
        val dates = dates(body)
        fun inDate(r: IntRange) = dates.any { r.first >= it.first && r.last <= it.last }

        val balance = BALANCE.findAll(body).mapNotNull { m -> tokenAt(m.groups[1]!!.range.first) }.firstOrNull()

        val words = tokens.filter { it.kind == SmsToken.Kind.WORD && PatternBuilder.meaning(it.text) != null }
            // "Credit Card" / "Debit Card" name a card, not a direction.
            .filterNot { w -> Regex("""^\s*card\b""", RE).containsMatchIn(body.substring(w.end)) }

        val candidates = CURRENCY_NUM.findAll(body).mapNotNull { m -> tokenAt(m.groups[1]!!.range.first) }
            .filter { it != balance && !inDate(it) }.toList()
        fun distanceToWord(r: IntRange) = words.minOfOrNull { kotlin.math.abs(it.start - r.first) } ?: Int.MAX_VALUE
        val amount = candidates.minByOrNull(::distanceToWord)
            ?: numbers.filter { t ->
                t.range != balance && !inDate(t.range) && t.text.none { it in "Xx*#" } &&
                    AmountParser.parseMinor(t.text) != null && t.text.count(Char::isDigit) <= 9
            }.minByOrNull { distanceToWord(it.range) }?.range?.takeIf { words.isNotEmpty() }

        val masked = numbers.filter { t -> t.text.any { it in "Xx*#" } && t.text.count(Char::isDigit) >= 2 && t.range != amount }
        val account = masked.firstOrNull()?.range ?: numbers.firstOrNull { t ->
            t.range != amount && t.range != balance && !inDate(t.range) && t.text.count(Char::isDigit) >= 3 &&
                ACCOUNT_LABEL.containsMatchIn(body.substring(maxOf(0, t.start - 25), t.start))
        }?.range

        val word = amount?.let { a ->
            words.filter { w -> listOfNotNull(account, balance).none { it.first <= w.range.last && w.range.first <= it.last } }
                .minByOrNull { kotlin.math.abs(it.start - a.first) }
        } ?: words.firstOrNull()

        return TeachGuess(
            amount = amount,
            account = account,
            balance = balance?.takeIf { it != amount },
            date = dates.firstOrNull(),
            directionWord = word?.range,
            direction = word?.let { PatternBuilder.meaning(it.text) },
        )
    }
}
