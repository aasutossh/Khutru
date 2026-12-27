package app.khutru.data

import app.khutru.core.sms.Direction
import app.khutru.core.sms.HintKind
import app.khutru.core.sms.ParsedTxn

/** A bank debit recognised as (part of) one loan's EMI: what it pays of the principal and of the interest. */
data class EmiMatch(val loanId: String, val principal: Long, val interest: Long)

/**
 * Decides whether a bank debit pays a loan, which loan, and what part. Banks send the EMI either as one debit
 * (EMI, "Installment Recovery") or as two: one SMS for the principal ("Principal Recovery") and one for the
 * interest ("Interest Recovery"). So:
 *  - an interest SMS pays that loan's interest only;
 *  - an instalment SMS whose amount is the whole instalment is split interest-first, as the bank applies it;
 *    one that is the principal part only (the interest came on its own) pays principal only;
 *  - with no loan word, only the exact picture counts: the loan's instalment amount, from its own account.
 * Among open borrowed loans in the account's currency, the one paid from that account wins, then the one whose
 * amounts fit; no match while it stays unclear (the user picks in the form).
 */
object EmiMatcher {
    /** How far an amount may be from the expected one and still count (rounding, small fees): 2%. */
    private const val SLACK_BP = 200

    private fun near(amount: Long, expected: Long?): Boolean =
        expected != null && expected > 0 && kotlin.math.abs(amount - expected) * 10_000 <= expected * SLACK_BP

    /** The whole instalment due now (arrears first), or the loan's set EMI when no plan is known. */
    private fun dueTotal(v: LoanView): Long? = v.state?.let { s -> if (s.arrears > 0) s.arrears else s.nextDueAmount }?.takeIf { it > 0 } ?: v.loan.emiAmount
    /** Interest due now: what is unpaid, else the next due date's, on what is owed at the rate then in force. */
    private fun dueInterest(v: LoanView): Long? = v.state?.let { s -> if (s.unpaidInterest > 0) s.unpaidInterest else s.nextInterest }?.takeIf { it > 0 }
    private fun duePrincipal(v: LoanView): Long? = dueTotal(v)?.let { t -> dueInterest(v)?.let { t - it } }?.takeIf { it > 0 }

    /**
     * [rulePart]/[ruleLoanId]: a user rule ("text has 'LN INT' → loan interest of Home loan") decides the part, and the
     * loan when it names one, before the built-in wording does.
     */
    fun match(p: ParsedTxn, debitedAccountId: String?, accountCurrency: String?, loans: List<LoanView>,
              rulePart: app.khutru.core.rules.LoanPart? = null, ruleLoanId: String? = null): EmiMatch? {
        if (p.direction != Direction.DEBIT || p.amountMinor <= 0) return null
        val amount = p.amountMinor
        if (rulePart != null) {
            val usable = loans.filter { !it.loan.closed && !it.loan.deleted && (accountCurrency == null || it.currency == accountCurrency) }
            val v = ruleLoanId?.let { id -> usable.firstOrNull { it.loan.id == id } }
                ?: match(p.copy(hint = app.khutru.core.sms.TxnHint(if (rulePart == app.khutru.core.rules.LoanPart.INTEREST) HintKind.LOAN_INTEREST else HintKind.LOAN_INSTALLMENT)),
                    debitedAccountId, accountCurrency, loans)?.let { m -> usable.firstOrNull { it.loan.id == m.loanId } }
                ?: return null
            return when (rulePart) {
                app.khutru.core.rules.LoanPart.INTEREST -> EmiMatch(v.loan.id, principal = 0, interest = amount)
                app.khutru.core.rules.LoanPart.PRINCIPAL -> EmiMatch(v.loan.id, principal = amount, interest = 0)
                app.khutru.core.rules.LoanPart.EMI -> (dueInterest(v) ?: 0).coerceIn(0, amount).let { i -> EmiMatch(v.loan.id, amount - i, i) }
            }
        }
        val kind = p.hint?.kind
        val open = loans.filter { v ->
            !v.loan.closed && !v.loan.deleted && v.direction == app.khutru.core.loan.LoanDirection.BORROWED &&
                (accountCurrency == null || v.currency == accountCurrency) && v.outstanding > 0
        }
        if (open.isEmpty()) return null
        val fromLinked = open.filter { debitedAccountId != null && it.loan.linkedAccountId == debitedAccountId }
        /** The one loan [fits], preferring loans paid from this account; or the only candidate when [fits] can't tell. */
        fun pick(fits: (LoanView) -> Boolean): LoanView? = when {
            fromLinked.size == 1 -> fromLinked.single()
            fromLinked.size > 1 -> fromLinked.filter(fits).singleOrNull()
            else -> open.filter(fits).singleOrNull() ?: open.singleOrNull()
        }
        return when (kind) {
            HintKind.LOAN_INTEREST -> pick { near(amount, dueInterest(it)) }?.let { EmiMatch(it.loan.id, principal = 0, interest = amount) }
            HintKind.LOAN_INSTALLMENT -> pick { near(amount, dueTotal(it)) || near(amount, duePrincipal(it)) }?.let { v ->
                // The whole instalment: interest first. Anything else (the principal part, or no plan known): principal.
                val interest = if (near(amount, dueTotal(v)) && !near(amount, duePrincipal(v))) (dueInterest(v) ?: 0).coerceIn(0, amount) else 0
                EmiMatch(v.loan.id, principal = amount - interest, interest = interest)
            }
            else -> fromLinked.singleOrNull { near(amount, dueTotal(it)) }?.let { v ->
                val interest = (dueInterest(v) ?: 0).coerceIn(0, amount)
                EmiMatch(v.loan.id, principal = amount - interest, interest = interest)
            }
        }
    }
}
