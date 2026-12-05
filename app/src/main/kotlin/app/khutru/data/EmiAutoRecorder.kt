package app.khutru.data

import app.khutru.AppContainer
import app.khutru.capture.CaptureRepository
import app.khutru.core.sms.ParsedTxn
import app.khutru.data.db.TxnSource
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId

/**
 * Records a loan EMI straight from a bank SMS when that loan has "Add EMI automatically" on: principal lowers the
 * loan, interest is the expense, and the inbox item is marked done. Anything unclear (no account match, no single
 * loan) is left in the inbox for the user, as before.
 */
object EmiAutoRecorder {
    /** The loan and amount recorded, or null when the message was left for review. */
    suspend fun tryRecord(c: AppContainer, inboxId: String, p: ParsedTxn): Pair<LoanView, Long>? {
        val auto = c.settings.autoEmiLoans.first()
        if (auto.isEmpty()) return null
        // Only a message in a known bank's own format, from that bank's sender id, is trusted to post on its own. The
        // generic fallback (any sender, including phone numbers anyone can text from) always waits for review.
        if (p.patternId == null) return null
        val accs = c.accounts.accounts.first().filter { !it.archived }
        val account = CaptureRepository.matchAccount(p, accs) ?: return null
        if (!CaptureRepository.sameInstitution(account.institution, p.institution)) return null
        val loans = c.loans.views.first()
        val m = EmiMatcher.match(p, account.id, account.currency, loans) ?: return null
        if (m.loanId !in auto) return null
        val date = Instant.ofEpochMilli(p.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()
        val first = c.loans.recordPayment(m.loanId, account.id, date, principal = m.principal, interest = m.interest,
            source = TxnSource.SMS, sourceRef = inboxId) ?: return null
        c.capture.markPosted(inboxId, first)
        return loans.first { it.loan.id == m.loanId } to p.amountMinor
    }
}
