package app.khutru.core.sms

/** One piece of a message the user can tap: a number-ish run ("1,500.00", "0123XXXX4567"), a word, or punctuation. */
data class SmsToken(val start: Int, val end: Int, val text: String, val kind: Kind) {
    enum class Kind { NUMBER, WORD, OTHER }
    val range: IntRange get() = start until end
}

/**
 * What the user marked in a sample message ("Teach this SMS"). Ranges are character ranges in the body.
 * [direction] is what the sample means (money out = DEBIT); [directionWord], when marked, is the word that says so,
 * and lets the taught pattern read the opposite messages too ("debited" also reads "credited").
 */
data class TeachMarks(
    val amount: IntRange,
    val direction: Direction,
    val account: IntRange? = null,
    val balance: IntRange? = null,
    val directionWord: IntRange? = null,
    /** The date (and time) in the message, if marked: it becomes the `date` group, so entries get that date. */
    val date: IntRange? = null,
    /** Date entries by when the SMS arrived instead (stored as [SmsPattern.useArrivalTime]). */
    val useArrivalTime: Boolean = false,
)

enum class TeachProblem {
    /** Sent from an ordinary phone number: anyone can send those, so they are never matched by a pattern. */
    PHONE_SENDER,
    /** An OTP, offer or reminder: such messages are dropped before any pattern runs. */
    NOISE,
    /** A marked amount or balance is not a number. */
    NOT_A_NUMBER,
    /** Two marks cover the same text. */
    OVERLAP,
    /** The built pattern did not read its own sample back (should not happen; guards against regex surprises). */
    NO_MATCH,
}

sealed interface TeachResult {
    data class Ok(val pattern: SmsPattern) : TeachResult
    data class Failed(val problem: TeachProblem) : TeachResult
}

/** How a taught pattern does on other messages from the same sender: [matched] of [total] were read by it. */
data class TeachCheck(val total: Int, val matched: List<Match>, val missed: List<Pair<String, String>>) {
    data class Match(val sender: String, val body: String, val parsed: ParsedTxn)
}

/**
 * Builds an [SmsPattern] from one sample message and what the user tapped in it, so nobody types a regex.
 *
 * The text around the marks is kept as literal anchors, but parts that change from message to message are made
 * flexible: other numbers, dates and references become `\S+?` / `[0-9,.]+`, month and weekday names any word,
 * runs of spaces `\s+`, and free text after "Remarks:" (and similar labels) becomes the `remarks` group. Marked
 * spans become named groups (amount, account, balance, direction). The sender id becomes an anchored,
 * case-insensitive regex with operator prefixes ("AD-") ignored. Taught patterns never post by themselves.
 */
object PatternBuilder {

    // ---- tokens for the tap-to-mark screen ----

    private val CHUNK = Regex("""\S+""")
    /** A number, an amount with commas and decimals, or a masked account ("0123XXXX4567", "XXXX4567", "##4118"). */
    private val NUMBER_RUN = Regex("""(?:(?<![A-Za-z])[Xx*#]+(?=[0-9Xx*#]*[0-9]))?[0-9](?:[0-9Xx*#]|,(?=[0-9]))*(?:\.[0-9]+)?""")
    private val WORD_RUN = Regex("""[\p{L}\p{M}]+|[^\p{L}\p{M}]+""")

    fun tokens(body: String): List<SmsToken> {
        val out = ArrayList<SmsToken>()
        for (chunk in CHUNK.findAll(body)) {
            val base = chunk.range.first
            var pos = 0
            val text = chunk.value
            fun words(until: Int) {
                if (until <= pos) return
                for (w in WORD_RUN.findAll(text.substring(pos, until))) {
                    val kind = if (w.value.first().isLetter()) SmsToken.Kind.WORD else SmsToken.Kind.OTHER
                    out += SmsToken(base + pos + w.range.first, base + pos + w.range.last + 1, w.value, kind)
                }
            }
            for (n in NUMBER_RUN.findAll(text)) {
                words(n.range.first)
                out += SmsToken(base + n.range.first, base + n.range.last + 1, n.value, SmsToken.Kind.NUMBER)
                pos = n.range.last + 1
            }
            words(text.length)
        }
        return out
    }

    // ---- direction words ----

    /** Each word and its usual opposite; a marked word reads both. */
    private val OPPOSITE: Map<String, String> = listOf(
        "debited" to "credited", "debit" to "credit", "dr" to "cr", "withdrawn" to "deposited", "withdrawal" to "deposit",
        "deducted" to "added", "sent" to "received", "paid" to "received", "transferred" to "received", "spent" to "refunded",
    ).flatMap { (a, b) -> listOf(a to b, b to a) }.toMap().toMutableMap().apply { this["received"] = "sent" }

    /** Words safe to pick by themselves (no "credit" of "Credit Card", no "cr" of crore). */
    private val SUGGESTABLE = mapOf(
        "debited" to Direction.DEBIT, "withdrawn" to Direction.DEBIT, "deducted" to Direction.DEBIT,
        "credited" to Direction.CREDIT, "deposited" to Direction.CREDIT,
    )

    /** The word saying [direction] nearest to [near] (the amount), if the message has one; not inside [taken]. */
    fun suggestDirectionWord(body: String, direction: Direction, near: IntRange?, taken: List<IntRange> = emptyList()): IntRange? =
        tokens(body).filter { it.kind == SmsToken.Kind.WORD && SUGGESTABLE[it.text.lowercase()] == direction }
            .map { it.range }.filter { r -> taken.none { overlaps(it, r) } }
            .minByOrNull { r -> if (near == null) r.first else kotlin.math.abs(r.first - near.first) }

    fun opposite(word: String): String? = OPPOSITE[word.lowercase()]

    private val MEANING: Map<String, Direction> =
        listOf("debited", "debit", "dr", "withdrawn", "withdrawal", "deducted", "sent", "paid", "transferred", "spent")
            .associateWith { Direction.DEBIT } +
            listOf("credited", "credit", "cr", "deposited", "deposit", "added", "received", "refunded").associateWith { Direction.CREDIT }

    /** What a direction word usually means ("debited" = money out), or null for other words. */
    fun meaning(word: String): Direction? = MEANING[word.lowercase()]

    // ---- sender ----

    private val OPERATOR_PREFIX = Regex("""^[A-Za-z]{2}-(?=.{3,})""")
    private val DIGIT_PREFIX = Regex("""^[0-9]+[-_ ]*(?=.*[A-Za-z])""")

    /** "AD-NABIL" -> "NABIL", "VM-NICASIA" -> "NICASIA"; ids are otherwise kept as sent. */
    fun senderCore(sender: String): String = sender.trim().replace(DIGIT_PREFIX, "").replace(OPERATOR_PREFIX, "").trim()

    /** Matches the sender id with or without an operator or digit prefix; spaces, "_" and "-" are interchangeable. */
    fun senderRegex(sender: String): String {
        val core = senderCore(sender)
        val body = buildString {
            for (ch in core) append(if (ch == ' ' || ch == '_' || ch == '-') "[-_ ]?" else escape(ch.toString()))
        }
        return "^(?:[0-9]+[-_ ]?|[a-z]{2}-)?$body$"
    }

    private val NOISE_SUFFIX = Regex("""(?:[\s_-]+(?:alerts?|sms|info|notify|txn))+$""", RegexOption.IGNORE_CASE)

    /** A bundled pattern's institution when one knows the sender (so accounts still match), else the tidied sender id. */
    fun institutionFor(sender: String, known: List<SmsPattern>): String {
        known.firstOrNull { p -> p.senderRegex?.let { runCatching { it.toRegex(RegexOption.IGNORE_CASE).containsMatchIn(sender) }.getOrNull() } == true }
            ?.let { return it.institution }
        val core = senderCore(sender).replace(NOISE_SUFFIX, "").replace(Regex("[_-]+"), " ").trim()
        return core.ifEmpty { sender.trim() }
    }

    // ---- building ----

    private enum class Mark(val group: String, val sub: String) {
        AMOUNT("amount", AMOUNT_RE), ACCOUNT("account", "[0-9Xx*#]+"), BALANCE("balance", AMOUNT_RE), DIRECTION("direction", ""), DATE("date", ""),
    }

    private const val AMOUNT_RE = "[0-9,]+(?:\\.[0-9]+)?"

    /**
     * Builds the pattern and checks it reads [body] back to the marked amount and direction. [id] must be unique
     * among the user's patterns; [institution] defaults to [institutionFor] over the bundled patterns.
     */
    fun build(
        id: String,
        sender: String,
        body: String,
        marks: TeachMarks,
        institution: String? = null,
        receivedAt: Long = System.currentTimeMillis(),
    ): TeachResult {
        if (SmsParser.isPhoneNumber(sender)) return TeachResult.Failed(TeachProblem.PHONE_SENDER)
        if (SmsParser.isNoise(body)) return TeachResult.Failed(TeachProblem.NOISE)
        fun inside(r: IntRange) = r.first >= 0 && r.last < body.length && !r.isEmpty()
        val spans = listOfNotNull(
            marks.amount to Mark.AMOUNT, marks.account?.let { it to Mark.ACCOUNT },
            marks.balance?.let { it to Mark.BALANCE }, marks.directionWord?.let { it to Mark.DIRECTION },
            marks.date?.let { it to Mark.DATE },
        ).sortedBy { it.first.first }
        if (spans.any { !inside(it.first) }) return TeachResult.Failed(TeachProblem.OVERLAP)
        if (spans.zipWithNext().any { (a, b) -> overlaps(a.first, b.first) }) return TeachResult.Failed(TeachProblem.OVERLAP)
        val amount = AmountParser.parseMinor(body.substring(marks.amount)) ?: return TeachResult.Failed(TeachProblem.NOT_A_NUMBER)
        if (marks.balance != null && AmountParser.parseMinor(body.substring(marks.balance)) == null) return TeachResult.Failed(TeachProblem.NOT_A_NUMBER)
        if (marks.account != null && body.substring(marks.account).none(Char::isDigit)) return TeachResult.Failed(TeachProblem.NOT_A_NUMBER)

        var words: Map<String, Direction> = emptyMap()
        val regex = StringBuilder()
        val state = LiteralState()
        var pos = 0
        spans.forEachIndexed { i, (range, mark) ->
            literal(body.substring(pos, range.first), regex, state, beforeMark = true)
            when (mark) {
                Mark.DATE -> regex.append("(?<date>").append(dateShape(body.substring(range))).append(')')
                Mark.DIRECTION -> {
                    val word = body.substring(range).lowercase()
                    val other = opposite(word)
                    words = buildMap {
                        put(word, marks.direction)
                        if (other != null) put(other, if (marks.direction == Direction.DEBIT) Direction.CREDIT else Direction.DEBIT)
                    }
                    regex.append("(?<direction>").append(words.keys.joinToString("|") { escape(it) }).append(")")
                }
                else -> {
                    regex.append("(?<").append(mark.group).append('>').append(mark.sub).append(')')
                    if (mark == Mark.AMOUNT) state.afterAmount = true
                }
            }
            pos = range.last + 1
            if (i == spans.lastIndex) literal(body.substring(pos), regex, state, beforeMark = false)
        }

        val pattern = SmsPattern(
            id = id,
            institution = institution ?: institutionFor(sender, runCatching { PatternLoader.loadBundled().patterns }.getOrDefault(emptyList())),
            kind = PatternKind.BANK,
            senderRegex = senderRegex(sender),
            bodyRegex = regex.toString(),
            fixedDirection = if (words.isEmpty()) marks.direction else null,
            directionWords = words,
            autoPost = false,
            verified = true,
            source = body,
            useArrivalTime = marks.useArrivalTime,
        )
        val back = SmsParser(listOf(pattern)).parse(sender, body, receivedAt)
        if (back == null || back.patternId != id || back.amountMinor != amount || back.direction != marks.direction) {
            return TeachResult.Failed(TeachProblem.NO_MATCH)
        }
        return TeachResult.Ok(pattern)
    }

    /**
     * Runs [pattern] over [messages] (sender to body) from the same sender (others are left out), skipping OTPs and
     * offers. Reports which were read by this pattern.
     */
    fun check(pattern: SmsPattern, messages: List<Pair<String, String>>, receivedAt: Long = System.currentTimeMillis()): TeachCheck {
        val parser = SmsParser(listOf(pattern))
        val sender = pattern.senderRegex?.toRegex(RegexOption.IGNORE_CASE)
        val mine = messages.distinct().filter { (s, b) -> sender?.containsMatchIn(s.trim()) == true && !SmsParser.isNoise(b) }
        val matched = ArrayList<TeachCheck.Match>()
        val missed = ArrayList<Pair<String, String>>()
        for ((s, b) in mine) {
            val p = parser.parse(s, b, receivedAt)
            if (p != null && p.patternId == pattern.id) matched += TeachCheck.Match(s, b, p) else missed += s to b
        }
        return TeachCheck(mine.size, matched, missed)
    }

    // ---- literal text between marks ----

    /**
     * Free text is only looked for after the amount: before it sit the words that say what the message is (and the
     * direction word), which must stay literal.
     */
    private class LiteralState { val used = HashSet<String>(); var afterAmount = false }

    /** Labels followed by free text: "Remarks: …", "Narration: …", "For: …", "at SHOP", "by eSewa load". */
    private val FREE_LABEL = Regex(
        """\b(?:remarks?|rmks?|narration|desc(?:ription)?|purpose|particulars|details|reason|for|at|by)\b\s*[:.\-]?""", RegexOption.IGNORE_CASE,
    )
    /** Where free text after a label stops: the next label (balance, reference, a date after "on") or a sign-off. */
    private val FREE_STOP = Regex(
        """\b(?:bal|balance|avl|avail|available|ref|reference|txn|thank|thanks|regards|call|helpline|download)\b|\bon\s+(?=[0-9])""",
        RegexOption.IGNORE_CASE,
    )
    private val LETTER_WORD = Regex("""\S*[A-Za-z]\S*""")
    private val CURRENCY_WORD = Regex("""^(?:NPR|Rs|INR|USD|रु)""", RegexOption.IGNORE_CASE)

    /**
     * Whether [m] really starts free text: "for" only with a colon ("For: Momo", not "for NPR 500"); "at" and "by"
     * only before a word ("at BHATBHATENI", not "at 10:30").
     */
    private fun isFreeLabel(text: String, m: MatchResult): Boolean {
        val word = m.value.trim().trimEnd(':', '.', '-').lowercase()
        val next = text.substring(m.range.last + 1).trimStart().firstOrNull()
        return when (word) {
            // "For: Momo" and the common "for Mobile topup" / "for Fund Trf to …"; never "for NPR 500" (an amount).
            "for" -> next != null && (m.value.trimEnd().endsWith(":") ||
                (next.isLetter() && !CURRENCY_WORD.containsMatchIn(text.substring(m.range.last + 1).trimStart().take(4))))
            "at", "by" -> next != null && next.isLetter()
            else -> next != null && next != '\n'
        }
    }
    private val MONTHS = Regex(
        """(?i)jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|""" +
            """mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?""",
    )
    private val AM_PM = Regex("""(?i)[ap]\.?m\.?""")
    private val PURE_NUMBER = Regex("""[0-9][0-9,.]*""")

    /**
     * Appends the regex for literal [text]: free text after a label (after the amount only) becomes the `remarks`
     * group ("at …" the `merchant` group), the rest goes through [plain].
     */
    private fun literal(text: String, out: StringBuilder, state: LiteralState, beforeMark: Boolean) {
        val label = if (!state.afterAmount) null else FREE_LABEL.findAll(text).firstOrNull { isFreeLabel(text, it) }
        if (label == null) { plain(text, out, beforeMark); return }

        plain(text.substring(0, label.range.last + 1), out, beforeMark = false)
        var runStart = label.range.last + 1
        while (runStart < text.length && text[runStart].isWhitespace() && text[runStart] != '\n') runStart++
        val lineEnd = text.indexOf('\n', runStart).let { if (it < 0) text.length else it }
        val stop = FREE_STOP.find(text, runStart)?.range?.first?.takeIf { it < lineEnd }
        var runEnd: Int
        // Greedy to the end of the line (or message): the text is the rest of the line. Lazy otherwise, anchored on what follows.
        val toLineEnd: Boolean
        when {
            stop != null -> { runEnd = stop; toLineEnd = false }
            lineEnd < text.length || !beforeMark -> { runEnd = lineEnd; toLineEnd = true }
            else -> {
                // Before a mark: keep the last word (e.g. "NPR") as the mark's anchor, so digits in the remarks are
                // never read as the amount.
                runEnd = lineEnd; toLineEnd = false
                LETTER_WORD.findAll(text.substring(runStart, runEnd)).lastOrNull()?.let { runEnd = runStart + it.range.first }
            }
        }
        // Before a following label, trailing spaces and punctuation stay literal (". Bal:").
        if (!toLineEnd) while (runEnd > runStart && (text[runEnd - 1].isWhitespace() || text[runEnd - 1] in ".,;:-")) runEnd--
        if (runEnd <= runStart) {
            plain(text.substring(label.range.last + 1, runStart), out, beforeMark = false)
            literal(text.substring(runStart), out, state, beforeMark)
            return
        }

        out.append("\\s*")
        val group = if (label.value.trim().lowercase().startsWith("at")) "merchant" else "remarks"
        val body = if (toLineEnd) "[^\\n]*" else "[^\\n]*?"
        if (state.used.add(group)) out.append("(?<").append(group).append('>').append(body).append(')')
        else out.append("(?:").append(body).append(')')
        // More labelled text may follow ("at SHOP. Remarks: …").
        literal(text.substring(runEnd), out, state, beforeMark)
    }

    /** Literal text with variable-looking parts made flexible. */
    private fun plain(text: String, out: StringBuilder, beforeMark: Boolean) {
        var i = 0
        while (i < text.length) {
            if (text[i].isWhitespace()) {
                var j = i
                while (j < text.length && text[j].isWhitespace()) j++
                out.append("\\s+")
                i = j
                continue
            }
            var j = i
            while (j < text.length && !text[j].isWhitespace()) j++
            chunk(text.substring(i, j), out)
            i = j
        }
        // "NPR1,500" in the sample should also read "NPR 1,500".
        if (beforeMark && text.isNotEmpty() && !text.last().isWhitespace()) out.append("\\s*")
    }

    private fun chunk(c: String, out: StringBuilder) {
        when {
            PURE_NUMBER.matches(c) -> out.append("[0-9,.]+")
            c.any(Char::isDigit) -> {
                // Dates, times, references: keep leading/trailing punctuation that frames them, e.g. "(Ref123)".
                val lead = c.takeWhile { it in "([{\"'" }
                val trail = c.takeLastWhile { it in ")]}\"'.,;:" }.take((c.length - lead.length).coerceAtLeast(0))
                out.append(escape(lead)).append("\\S+?").append(escape(trail))
            }
            else -> {
                // Words; month and weekday names and AM/PM change between messages.
                WORD_RUN.findAll(c).forEach { w ->
                    out.append(
                        when {
                            MONTHS.matches(w.value) -> "[A-Za-z]+"
                            AM_PM.matches(w.value) -> "[AaPp]\\.?[Mm]\\.?"
                            else -> escape(w.value)
                        },
                    )
                }
            }
        }
    }

    /**
     * The marked date's shape: digit runs any digits, letter runs (month names, AM/PM) any letters, spaces any
     * spaces, separators as written. "03/12/2026 18:42:12" reads "30/11/2026 09:05:01".
     */
    fun dateShape(date: String): String = buildString {
        Regex("""[0-9]+|[A-Za-z]+|\s+|.""").findAll(date).forEach { m ->
            val v = m.value
            append(when {
                v[0].isDigit() -> "[0-9]+"
                v[0].isLetter() -> "[A-Za-z]+"
                v[0].isWhitespace() -> "\\s+"
                else -> escape(v)
            })
        }
    }

    private fun overlaps(a: IntRange, b: IntRange) = a.first <= b.last && b.first <= a.last

    /** Escapes regex metacharacters one by one (readable, unlike \Q…\E). */
    private fun escape(s: String): String = buildString {
        for (ch in s) {
            if (ch in "\\.[]{}()*+?^$|") append('\\')
            append(ch)
        }
    }
}
