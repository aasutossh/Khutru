package app.khutru.core.rules

import app.khutru.core.sms.ParsedTxn

object RuleEngine {

    /**
     * Evaluates enabled [rules] in ascending priority. For each single-valued action the first matching rule
     * that sets it wins; `addTags` is the union over all matching rules.
     */
    fun apply(candidate: Candidate, rules: List<Rule>): RuleResult {
        var category: String? = null
        var payee: String? = null
        var account: String? = null
        var title: String? = null
        var transferTo: String? = null
        var ignore: Boolean? = null
        var autoPost: Boolean? = null
        var loanPart: LoanPart? = null
        var loanId: String? = null
        val tags = LinkedHashSet<String>()
        val applied = ArrayList<String>()

        for (rule in rules.filter { it.enabled }.sortedBy { it.priority }) {
            if (!matches(candidate, rule)) continue
            val a = rule.actions
            var contributed = false
            fun <T> take(current: T?, value: T?): T? =
                if (current == null && value != null) { contributed = true; value } else current
            category = take(category, a.setCategory)
            payee = take(payee, a.setPayee)
            account = take(account, a.setAccount)
            title = take(title, a.setTitle)
            transferTo = take(transferTo, a.markTransferTo)
            ignore = take(ignore, a.ignore)
            autoPost = take(autoPost, a.autoPost)
            // The loan part and its loan come together from one rule.
            if (loanPart == null && a.loanPayment != null) { loanPart = a.loanPayment; loanId = a.loanId; contributed = true }
            if (tags.addAll(a.addTags)) contributed = true
            if (contributed) applied += rule.id
        }
        return RuleResult(category, payee, tags, account, title, transferTo, ignore == true, autoPost, loanPart, loanId, applied)
    }

    fun matches(candidate: Candidate, rule: Rule): Boolean {
        val c = rule.conditions
        val text = listOfNotNull(candidate.title, candidate.merchant, candidate.rawText).joinToString(" ")
        val checks = listOfNotNull(
            c.textContains?.let { text.contains(it, ignoreCase = true) },
            c.textRegex?.let { pattern ->
                runCatching { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false)
            },
            c.sender?.let { it.equals(candidate.sender, ignoreCase = true) },
            c.institution?.let { it.equals(candidate.institution, ignoreCase = true) },
            c.amountMin?.let { candidate.amountMinor >= it },
            c.amountMax?.let { candidate.amountMinor <= it },
            c.direction?.let { it == candidate.direction },
            c.accountId?.let { it == candidate.accountId },
        )
        if (checks.isEmpty()) return false
        return if (rule.match == MatchMode.ALL) checks.all { it } else checks.any { it }
    }
}

fun ParsedTxn.toCandidate(sender: String?, rawText: String?, accountId: String? = null): Candidate =
    Candidate(
        amountMinor = amountMinor,
        direction = direction,
        merchant = merchant,
        rawText = rawText,
        sender = sender,
        institution = institution,
        accountId = accountId,
    )
