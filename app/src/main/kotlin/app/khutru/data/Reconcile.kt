package app.khutru.data

import app.khutru.capture.CaptureRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One day's check: the balance the bank's last SMS that day reported against the app's balance at the end of the day. */
data class SmsBalanceCheck(val day: LocalDate, val smsAt: Long, val bank: Long, val app: Long) {
    val diff: Long get() = app - bank
    val ok: Boolean get() = diff == 0L
}

/** Where the app and the bank start to disagree: the last day they matched and the first day after it that didn't. */
data class Drift(val lastMatch: LocalDate?, val firstMismatch: LocalDate)

/** Between [from] and [to] the app moved [change] away from the bank (negative: the app is missing that much). */
data class Jump(val from: LocalDate, val to: LocalDate, val change: Long)

class ReconcileRepository(
    private val db: KhutruDatabase,
    private val session: Session,
    private val capture: CaptureRepository,
    private val txns: TxnRepository,
) {
    private val zone get() = ZoneId.systemDefault()
    private fun endOfDay(d: LocalDate) = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

    suspend fun appBalanceAt(accountId: String, day: LocalDate): Long = db.accounts().balanceAt(accountId, endOfDay(day))

    /** Balance checks from bank SMS for [account], newest first (needs SMS that state the balance, e.g. "Avl Bal"). */
    suspend fun balanceChecks(account: AccountEntity, accounts: List<AccountEntity>, limit: Int = 60): List<SmsBalanceCheck> {
        val withBalance = db.inbox().observeAll().first().mapNotNull { i -> capture.decode(i)?.takeIf { it.balanceMinor != null } }
            .filter { CaptureRepository.matchAccount(it, accounts)?.id == account.id }
        return withBalance.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
            .map { (day, list) -> day to list.maxBy { it.occurredAt } }
            .sortedByDescending { it.first }.take(limit)
            .map { (day, p) -> SmsBalanceCheck(day, p.occurredAt, p.balanceMinor!!, appBalanceAt(account.id, day)) }
    }

    /** Entries posted after the last reconciliation, up to [to]: the ones to look through when the balance is off. */
    suspend fun sinceLast(account: AccountEntity, to: LocalDate) =
        db.txns().postedFor(account.id, (account.reconciledAt ?: Long.MIN_VALUE) + 1, endOfDay(to))

    /**
     * Agrees the account with the bank as of [asOf]: an adjustment for any difference when [adjust] is set, then
     * every entry up to that day is marked cleared and the reconciliation is remembered.
     */
    suspend fun finish(accountId: String, asOf: LocalDate, bankBalance: Long, adjust: Boolean): Long {
        val diff = bankBalance - appBalanceAt(accountId, asOf)
        if (diff != 0L && adjust) txns.save(TxnDraft(
            type = TxnType.ADJUSTMENT, accountId = accountId, amount = diff,
            date = asOf.atTime(23, 59).atZone(zone).toInstant().toEpochMilli(),
            title = "Reconciliation adjustment", note = "To match the bank balance", lines = listOf(LineDraft(null, diff)),
        ))
        val user = session.userId(); val t = now()
        db.txns().markCleared(accountId, endOfDay(asOf), t, user)
        db.accounts().get(accountId)?.let { a ->
            db.accounts().upsert(a.copy(reconciledAt = endOfDay(asOf), reconciledBalance = bankBalance, updatedAt = t, updatedBy = user, dirty = true))
        }
        return diff
    }

    /** Moves the opening balance by [delta] so the earliest SMS balance matches (the gap existed from the start). */
    suspend fun shiftOpening(accountId: String, delta: Long) {
        val a = db.accounts().get(accountId) ?: return
        db.accounts().upsert(a.copy(openingBalance = a.openingBalance + delta, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    companion object {
        /**
         * Days where the gap between Khutru and the bank changed, oldest first: each is roughly one entry missing,
         * doubled or wrong between the previous SMS day and that day. [change] is how much the gap moved.
         */
        fun jumps(checks: List<SmsBalanceCheck>): List<Jump> {
            val chrono = checks.sortedBy { it.day }
            return chrono.zipWithNext().filter { (a, b) -> a.diff != b.diff }.map { (a, b) -> Jump(a.day, b.day, b.diff - a.diff) }
        }

        /** From newest-first checks: the newest matching day, and the oldest mismatch after it. Null when the newest matches. */
        fun drift(checks: List<SmsBalanceCheck>): Drift? {
            if (checks.isEmpty() || checks.first().ok) return null
            val lastMatchIdx = checks.indexOfFirst { it.ok }
            val bad = if (lastMatchIdx < 0) checks else checks.subList(0, lastMatchIdx)
            return Drift(checks.getOrNull(lastMatchIdx)?.day, bad.last().day)
        }
    }
}
