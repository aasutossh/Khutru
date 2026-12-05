package app.khutru.core.rules

import app.khutru.core.sms.Direction
import kotlinx.serialization.Serializable

@Serializable
enum class MatchMode { ALL, ANY }

/** Every field is optional; a null field is not tested. A rule with no conditions never matches. */
@Serializable
data class Conditions(
    val textContains: String? = null,
    val textRegex: String? = null,
    val sender: String? = null,
    val institution: String? = null,
    val amountMin: Long? = null,
    val amountMax: Long? = null,
    val direction: Direction? = null,
    val accountId: String? = null,
)

/** Every field is optional; a null / empty field does nothing. */
@Serializable
data class Actions(
    val setCategory: String? = null,
    val setPayee: String? = null,
    val addTags: List<String> = emptyList(),
    val setAccount: String? = null,
    val setTitle: String? = null,
    val markTransferTo: String? = null,
    val ignore: Boolean? = null,
    val autoPost: Boolean? = null,
    /**
     * This message pays a loan: PRINCIPAL (lowers the loan), INTEREST (the interest part) or EMI (the whole instalment,
     * split interest-first). For banks whose wording the built-in recognition misses.
     */
    val loanPayment: LoanPart? = null,
    /** Which loan [loanPayment] is for; null = worked out from the account and amount. */
    val loanId: String? = null,
)

@Serializable
enum class LoanPart { PRINCIPAL, INTEREST, EMI }

/** Lower [priority] number runs first; ties keep list order. */
@Serializable
data class Rule(
    val id: String,
    val priority: Int = 100,
    val enabled: Boolean = true,
    val match: MatchMode = MatchMode.ALL,
    val conditions: Conditions = Conditions(),
    val actions: Actions = Actions(),
)

/** What a rule is evaluated against: a parsed message or a manually entered transaction. */
data class Candidate(
    val amountMinor: Long,
    val direction: Direction,
    val title: String? = null,
    val merchant: String? = null,
    val rawText: String? = null,
    val sender: String? = null,
    val institution: String? = null,
    val accountId: String? = null,
)

data class RuleResult(
    val categoryId: String? = null,
    val payee: String? = null,
    val tags: Set<String> = emptySet(),
    val accountId: String? = null,
    val title: String? = null,
    val transferToAccountId: String? = null,
    val ignore: Boolean = false,
    val autoPost: Boolean? = null,
    val loanPayment: LoanPart? = null,
    val loanId: String? = null,
    /** Matching rules that contributed at least one value, in priority order. */
    val appliedRuleIds: List<String> = emptyList(),
)
