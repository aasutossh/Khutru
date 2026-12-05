package app.khutru.core.sms

import kotlinx.serialization.Serializable

@Serializable
enum class Direction { DEBIT, CREDIT }

@Serializable
enum class PatternKind { BANK, WALLET }

/** How numbers are written: COMMA = "1,50,000.50" (any comma grouping, dot decimal); DOT = "1.500,50". */
@Serializable
enum class AmountLocale { COMMA, DOT }

/**
 * One SMS / notification pattern. All regexes are compiled case-insensitively.
 *
 * Body regex named groups (all optional except amount): amount, direction, balance, account (last digits are kept),
 * ref, merchant, remarks, date. A pattern applies to an SMS when [senderRegex] is found in the sender id, and to a
 * notification when [packageRegex] is found in the Android package name.
 *
 * Direction comes from [fixedDirection], else from the `direction` group looked up (lower-case) in
 * [directionWords]; when that map is empty [SmsParser.DEFAULT_DIRECTION_WORDS] is used.
 */
@Serializable
data class SmsPattern(
    val id: String,
    val institution: String,
    val kind: PatternKind = PatternKind.BANK,
    val senderRegex: String? = null,
    val packageRegex: String? = null,
    val bodyRegex: String,
    val fixedDirection: Direction? = null,
    val directionWords: Map<String, Direction> = emptyMap(),
    val amountLocale: AmountLocale = AmountLocale.COMMA,
    val autoPost: Boolean = false,
    /** true only when the format was seen in a real message (see [source]); otherwise a plausible guess. */
    val verified: Boolean = false,
    val source: String? = null,
    /** A user override entry with enabled=false switches the bundled pattern with the same id off. */
    val enabled: Boolean = true,
    /** Date the entry by when the message arrived, even if the message shows a date (set per taught pattern). */
    val useArrivalTime: Boolean = false,
)

@Serializable
data class PatternFile(
    val version: Int = 1,
    val patterns: List<SmsPattern> = emptyList(),
    /** Override files only: ids of bundled patterns to disable. */
    val disabledIds: List<String> = emptyList(),
)

@Serializable
data class ParsedTxn(
    val institution: String,
    val kind: PatternKind,
    val direction: Direction,
    val amountMinor: Long,
    val balanceMinor: Long? = null,
    /** Last digits of the account number (at most 4), if the message shows one. */
    val accountHint: String? = null,
    val ref: String? = null,
    val merchant: String? = null,
    /** Free-text narration from the bank (e.g. "LoadeSewa/123", "QR PAYMENT-..., SHOP"). */
    val remarks: String? = null,
    /** What the remarks suggest (wallet load, ATM, card bill, EMI...), used to propose transfers / loan payments. */
    val hint: TxnHint? = null,
    /** Epoch millis: date from the message when parseable, else receive time. */
    val occurredAt: Long,
    val confidence: Double,
    /** null when produced by the generic fallback. */
    val patternId: String? = null,
    val autoPost: Boolean = false,
)
