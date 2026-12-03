package app.khutru.core.sms

/**
 * Parses bank/wallet SMS and wallet notifications into [ParsedTxn]. Specific patterns are tried first
 * (those whose sender/package regex matches); if none yields a result a generic phrase-based fallback with
 * lower confidence is used. OTP and promotional messages return null.
 */
class SmsParser(patterns: List<SmsPattern> = PatternLoader.load()) {

    private class Compiled(val p: SmsPattern, val sender: Regex?, val pkg: Regex?, val body: Regex)

    private val compiled: List<Compiled>

    /** Ids of patterns skipped because a regex did not compile. */
    val invalidPatternIds: List<String>

    init {
        val ok = ArrayList<Compiled>()
        val bad = ArrayList<String>()
        for (p in patterns.filter { it.enabled }) {
            try {
                ok += Compiled(p, p.senderRegex?.toRegex(RE), p.packageRegex?.toRegex(RE), p.bodyRegex.toRegex(RE))
            } catch (e: IllegalArgumentException) {
                bad += p.id
            }
        }
        compiled = ok
        invalidPatternIds = bad
    }

    fun parse(sender: String, body: String, receivedAt: Long): ParsedTxn? {
        if (isNoise(body)) return null
        for (c in compiled) {
            if (c.sender?.containsMatchIn(sender) != true) continue
            applyPattern(c, body, receivedAt)?.let { return it }
        }
        val institution = compiled.firstOrNull { it.sender?.containsMatchIn(sender) == true }?.p?.institution
        return generic(institution ?: sender.trim(), PatternKind.BANK, body, receivedAt)
    }

    /** Wallet app notification; patterns are keyed by Android package name. */
    fun parseNotification(packageName: String, title: String?, text: String, postedAt: Long): ParsedTxn? {
        val body = listOfNotNull(title?.takeIf { it.isNotBlank() }, text).joinToString("\n")
        if (isNoise(body)) return null
        for (c in compiled) {
            if (c.pkg?.containsMatchIn(packageName) != true) continue
            applyPattern(c, body, postedAt)?.let { return it }
        }
        val match = compiled.firstOrNull { it.pkg?.containsMatchIn(packageName) == true }
        return generic(match?.p?.institution ?: packageName, match?.p?.kind ?: PatternKind.WALLET, body, postedAt)
    }

    private fun applyPattern(c: Compiled, body: String, receivedAt: Long): ParsedTxn? {
        val m = c.body.find(body) ?: return null
        val groups = m.groups as MatchNamedGroupCollection
        fun group(name: String): String? =
            try { groups[name]?.value?.trim()?.takeIf { it.isNotEmpty() } } catch (e: IllegalArgumentException) { null }

        val p = c.p
        val amount = group("amount")?.let { AmountParser.parseMinor(it, p.amountLocale) } ?: return null
        val direction = p.fixedDirection
            ?: group("direction")?.lowercase()?.let { w ->
                (p.directionWords.ifEmpty { DEFAULT_DIRECTION_WORDS })[w]
            }
            ?: return null
        return ParsedTxn(
            institution = p.institution,
            kind = p.kind,
            direction = direction,
            amountMinor = amount,
            balanceMinor = group("balance")?.let { AmountParser.parseMinor(it, p.amountLocale) },
            accountHint = group("account")?.let(::accountTail),
            ref = group("ref"),
            merchant = group("merchant")?.trimEnd('.', ',', ' ')?.takeIf { it.isNotEmpty() },
            occurredAt = group("date")?.let { DateParser.parse(it, receivedAt) } ?: receivedAt,
            confidence = if (p.verified) 0.95 else 0.75,
            patternId = p.id,
            autoPost = p.autoPost,
        )
    }

    private fun generic(institution: String, kind: PatternKind, body: String, receivedAt: Long): ParsedTxn? {
        if (FAILURE.containsMatchIn(body)) return null
        val dirMatch = GENERIC_DIRECTION.find(body) ?: return null
        val word = dirMatch.value.lowercase()
        val direction = when {
            word.startsWith("transferred") -> {
                val after = body.substring(dirMatch.range.last + 1).take(30).lowercase()
                if (Regex("""\bfrom\b""").containsMatchIn(after)) Direction.CREDIT else Direction.DEBIT
            }
            else -> GENERIC_WORDS.entries.first { word.startsWith(it.key) }.value
        }
        val amount = CURRENCY_AMOUNT.findAll(body)
            .firstOrNull { !BALANCE_BEFORE.containsMatchIn(body.substring(maxOf(0, it.range.first - 25), it.range.first)) }
            ?.let { AmountParser.parseMinor(it.groupValues[1]) } ?: return null
        val balance = BALANCE.find(body)?.let { AmountParser.parseMinor(it.groupValues[1]) }
        return ParsedTxn(
            institution = institution,
            kind = kind,
            direction = direction,
            amountMinor = amount,
            balanceMinor = balance,
            accountHint = GENERIC_ACCOUNT.find(body)?.let { accountTail(it.groupValues[1]) },
            ref = GENERIC_REF.find(body)?.groupValues?.get(1),
            merchant = null,
            occurredAt = receivedAt,
            confidence = GENERIC_CONFIDENCE,
        )
    }

    companion object {
        private val RE = setOf(RegexOption.IGNORE_CASE)
        const val GENERIC_CONFIDENCE = 0.5

        val DEFAULT_DIRECTION_WORDS: Map<String, Direction> = mapOf(
            "debited" to Direction.DEBIT, "withdrawn" to Direction.DEBIT, "paid" to Direction.DEBIT,
            "sent" to Direction.DEBIT, "credited" to Direction.CREDIT, "deposited" to Direction.CREDIT,
            "received" to Direction.CREDIT,
        )
        private val GENERIC_WORDS: Map<String, Direction> = DEFAULT_DIRECTION_WORDS + mapOf(
            "withdrawal" to Direction.DEBIT, "purchase" to Direction.DEBIT, "spent" to Direction.DEBIT,
            "refund" to Direction.CREDIT,
        )

        private val GENERIC_DIRECTION = Regex(
            """\b(?:debited|withdrawn|withdrawal|paid|purchase|spent|sent|transferred|credited|deposited|received|refund(?:ed)?)\b""", RE,
        )
        private val CURRENCY_AMOUNT = Regex("""(?:NPR|NRs\.?|Rs\.?|रु\.?)\s*([\d,]+(?:\.\d+)?)""", RE)
        private val BALANCE_BEFORE = Regex("""bal(?:ance)?[^\d]{0,12}$""", RE)
        private val BALANCE = Regex("""\bbal(?:ance)?\W{0,10}(?:NPR|NRs\.?|Rs\.?)?\s*([\d,]+(?:\.\d+)?)""", RE)
        private val GENERIC_ACCOUNT = Regex("""\b(?:a/?c|acct?|account)\b(?:\s*(?:no\.?|number))?[\s.:#*xX-]*([#*xX\d]*\d{3,})""", RE)
        private val GENERIC_REF = Regex(
            """\b(?:ref(?:erence)?(?:\s*(?:no|id|number))?|txn\s*(?:id|no)|rrn|utr)\b[\s.:#-]*([A-Za-z0-9][A-Za-z0-9\-/@]{3,})""", RE,
        )
        private val FAILURE = Regex("""\b(?:failed|declined|unsuccessful|insufficient)\b""", RE)

        private val SHARE_WARNING = Regex("""(?:never|do not|don't|dont|please do not)\s+share[^.\n]*""", RE)
        private val NOISE = Regex(
            """\botp\b|one[- ]?time\s+(?:password|pin|code)|verification\s+code|\boffers?\b|%\s*off\b|\bpromo(?:tion|tional)?\b|\bdiscount\b|\bcoupon\b|lucky\s+draw""",
            RE,
        )

        /** True for OTP / promotional messages. The standard "Never share password/OTP" footer is ignored. */
        fun isNoise(body: String): Boolean = NOISE.containsMatchIn(SHARE_WARNING.replace(body, " "))

        /** Last up-to-4 digits of the last digit run: "091##04118" -> "4118", "###439" -> "439". */
        fun accountTail(raw: String): String? =
            Regex("""\d+""").findAll(raw).lastOrNull()?.value?.takeLast(4)
    }
}
