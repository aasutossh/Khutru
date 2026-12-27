package app.khutru.data

import androidx.room.withTransaction
import app.khutru.core.loan.Compounding
import app.khutru.core.loan.InterestType
import app.khutru.core.loan.LoanDirection
import app.khutru.core.loan.LoanState
import app.khutru.core.loan.LoanSummary
import app.khutru.core.loan.LoanTerms
import app.khutru.core.loan.LoanTracker
import app.khutru.core.loan.Payment
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.LoanEntity
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One day's repayment as recorded: [principal] moved against the loan, [interest] paid (borrowed) or received (lent). */
data class PaidSplit(val date: LocalDate, val principal: Long, val interest: Long) {
    val total: Long get() = principal + interest
}

/** A loan with its live state. [state] is null for loans without a repayment plan (no EMI and no tenure). */
data class LoanView(
    val loan: LoanEntity,
    val terms: LoanTerms?,
    val state: LoanState?,
    val summary: LoanSummary?,
    val payments: List<Payment>,
    val outstanding: Long,
    val currency: String,
    /** The same payments split into principal and interest, oldest first. */
    val paid: List<PaidSplit> = emptyList(),
) {
    val direction: LoanDirection get() = if (loan.direction == "LENT") LoanDirection.LENT else LoanDirection.BORROWED
}

class LoanRepository(
    private val db: KhutruDatabase,
    private val session: Session,
    private val accounts: AccountRepository,
    private val txns: TxnRepository,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val views: Flow<List<LoanView>> = combine(db.loans().observeAll(), db.txns().observeLoanTxns(), accounts.accounts) { loans, ts, accs ->
        val byLoan = ts.groupBy { it.loanId }
        val ccy = accs.associate { it.id to it.currency }
        loans.map { view(it, byLoan[it.id].orEmpty(), ccy[it.accountId] ?: "NPR") }
    }

    fun view(loan: LoanEntity, loanTxns: List<TxnEntity>, currency: String, today: LocalDate = LocalDate.now(zone)): LoanView {
        val payments = payments(loan, loanTxns, zone)
        val terms = terms(loan)
        val state = terms?.let { runCatching { LoanTracker.evaluate(it, payments, today) }.getOrNull() }
        // A closed loan is settled: nothing is left, even when part of the repayment was never recorded.
        val outstanding = if (loan.closed) 0L
            else state?.let { it.outstandingPrincipal } ?: (loan.principal - principalRepaid(loan, loanTxns)).coerceAtLeast(0)
        return LoanView(loan, terms, state, state?.let { LoanSummary.of(it) }, payments, outstanding, currency, paidSplits(loan, loanTxns, zone))
    }

    fun terms(l: LoanEntity): LoanTerms? {
        if (l.tenureMonths == null && l.emiAmount == null) return null
        val start = l.startDate.toLocalDate()
        return runCatching {
            LoanTerms(
                principal = l.principal, startDate = start,
                firstDueDate = l.firstDueDate?.toLocalDate() ?: start.plusMonths(1),
                interestType = runCatching { InterestType.valueOf(l.interestType) }.getOrDefault(InterestType.NONE),
                annualRateBp = l.annualRateBp, tenureMonths = l.tenureMonths, emi = l.emiAmount,
                compounding = runCatching { Compounding.valueOf(l.compounding) }.getOrDefault(Compounding.MONTHLY),
                direction = if (l.direction == "LENT") LoanDirection.LENT else LoanDirection.BORROWED,
                rateChanges = LoanRates.parse(l.rateChanges),
            )
        }.getOrNull()
    }

    suspend fun get(id: String) = db.loans().get(id)

    /**
     * Creates the loan and its LOAN account. With [linkedAccountId] and [recordDisbursement], the money changing
     * hands is a transfer (never income/expense); otherwise the loan account opens at the principal.
     */
    suspend fun create(loan: LoanEntity, currency: String, recordDisbursement: Boolean): String {
        val lent = loan.direction == "LENT"
        val disburse = recordDisbursement && loan.linkedAccountId != null
        val account = accounts.save(AccountEntity(
            id = newId(), ownerId = "", name = (if (lent) "Lent · " else "Loan · ") + loan.counterparty,
            kind = AccountKind.LOAN, subtype = AccountSubtype.OTHER, currency = currency,
            // Borrowed money is owed (negative); lent money is an asset (positive).
            openingBalance = if (disburse) 0 else if (lent) loan.principal else -loan.principal,
            createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
        ))
        val user = session.userId(); val t = now()
        val row = loan.copy(accountId = account.id, createdAt = t, updatedAt = t, createdBy = user, updatedBy = user, dirty = true)
        db.loans().upsert(row)
        if (disburse) {
            val linked = loan.linkedAccountId!!
            txns.save(TxnDraft(
                type = TxnType.TRANSFER,
                accountId = if (lent) linked else account.id, toAccountId = if (lent) account.id else linked,
                amount = loan.principal, date = loan.startDate,
                title = if (lent) "Lent to ${loan.counterparty}" else "Loan received: ${loan.counterparty}",
                loanId = row.id,
            ))
        }
        return row.id
    }

    suspend fun update(loan: LoanEntity) {
        val existing = db.loans().get(loan.id) ?: return
        db.loans().upsert(loan.copy(accountId = existing.accountId, createdAt = existing.createdAt, createdBy = existing.createdBy,
            closed = existing.closed, rateChanges = existing.rateChanges,
            updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    /** Replaces the loan's later rates ([LoanRates]); the starting rate stays the loan's own. */
    suspend fun setRates(id: String, changes: List<app.khutru.core.loan.RateChange>) {
        val l = db.loans().get(id) ?: return
        db.loans().upsert(l.copy(rateChanges = LoanRates.format(changes), updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun setClosed(id: String, closed: Boolean) {
        val l = db.loans().get(id) ?: return
        db.loans().upsert(l.copy(closed = closed, updatedAt = now(), updatedBy = session.userId(), dirty = true))
        accounts.get(l.accountId)?.let { accounts.save(it.copy(archived = closed)) }
    }

    /**
     * Records one payment: principal moves as a transfer between [payAccountId] and the loan account; interest is an
     * expense (borrowed) or income (lent) in the "Loan interest" / "Interest & Dividend" category.
     */
    /**
     * [source]/[sourceRef] mark payments that came from a bank SMS (the inbox item's id on the first entry, so the same
     * message is never recorded twice). Returns the id of the first entry saved, or null when the loan is gone.
     */
    suspend fun recordPayment(loanId: String, payAccountId: String, date: LocalDate, principal: Long, interest: Long,
                              source: TxnSource = TxnSource.MANUAL, sourceRef: String? = null, note: String? = null): String? {
        require(principal >= 0 && interest >= 0 && principal + interest > 0) { "nothing to record" }
        val l = db.loans().get(loanId) ?: return null
        val lent = l.direction == "LENT"
        val millis = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        var first: String? = null
        db.withTransaction {
            if (principal > 0) first = txns.save(TxnDraft(
                type = TxnType.TRANSFER,
                accountId = if (lent) l.accountId else payAccountId, toAccountId = if (lent) payAccountId else l.accountId,
                amount = principal, date = millis,
                title = if (lent) "Repayment from ${l.counterparty}" else "EMI principal: ${l.counterparty}", loanId = l.id,
                source = source, sourceRef = sourceRef, note = note,
            ))
            if (interest > 0) {
                val cat = interestCategory(lent)
                val id = txns.save(TxnDraft(
                    type = if (lent) TxnType.INCOME else TxnType.EXPENSE, accountId = payAccountId, amount = interest, date = millis,
                    title = if (lent) "Interest from ${l.counterparty}" else "Loan interest: ${l.counterparty}",
                    lines = listOf(LineDraft(cat, interest)), loanId = l.id, note = note,
                    source = source, sourceRef = if (first == null) sourceRef else sourceRef?.let { "$it:interest" },
                ))
                if (first == null) first = id
            }
        }
        return first
    }

    private suspend fun interestCategory(lent: Boolean): String? {
        val all = db.categories().observeAll().first()
        return if (lent) all.firstOrNull { it.type == CategoryType.INCOME && it.name.startsWith(DefaultCategories.INTEREST_INCOME_PREFIX) }?.id
        else all.firstOrNull { it.type == CategoryType.EXPENSE && it.name == DefaultCategories.LOAN_INTEREST }?.id
            ?: all.firstOrNull { it.type == CategoryType.EXPENSE && it.name.contains("interest", ignoreCase = true) }?.id
    }

    private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

    companion object {
        /**
         * Payments made on a loan, one per date: principal transfers into the loan account (borrowed) or out of it
         * (lent), plus interest entries. The disbursement transfer is not a payment.
         */
        fun payments(loan: LoanEntity, loanTxns: List<TxnEntity>, zone: ZoneId): List<Payment> {
            val lent = loan.direction == "LENT"
            // Where the interest was typed in too, the payment carries the lender's own split.
            val splits = paidSplits(loan, loanTxns, zone).associateBy { it.date }
            return loanTxns.filter { t ->
                when (t.type) {
                    TxnType.TRANSFER -> if (lent) t.accountId == loan.accountId else t.toAccountId == loan.accountId
                    TxnType.EXPENSE -> !lent
                    TxnType.INCOME -> lent
                    TxnType.ADJUSTMENT -> false
                }
            }.groupBy { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }
                .map { (d, list) ->
                    val s = splits[d]?.takeIf { it.interest > 0 }
                    Payment(d, list.sumOf { it.amount }, s?.principal, s?.interest)
                }
                .sortedBy { it.date }
        }

        /**
         * Payments per day split as recorded: principal is the transfer toward the loan (into its account when
         * borrowed, out of it when lent), interest the expense (borrowed) or income (lent) linked to it.
         */
        fun paidSplits(loan: LoanEntity, loanTxns: List<TxnEntity>, zone: ZoneId): List<PaidSplit> {
            val lent = loan.direction == "LENT"
            val principal = { t: TxnEntity -> t.type == TxnType.TRANSFER && (if (lent) t.accountId == loan.accountId else t.toAccountId == loan.accountId) }
            val interest = { t: TxnEntity -> t.type == (if (lent) TxnType.INCOME else TxnType.EXPENSE) }
            return loanTxns.filter { principal(it) || interest(it) }
                .groupBy { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }
                .map { (d, list) -> PaidSplit(d, list.filter(principal).sumOf { it.amount }, list.filter(interest).sumOf { it.amount }) }
                .sortedBy { it.date }
        }

        fun principalRepaid(loan: LoanEntity, loanTxns: List<TxnEntity>): Long {
            val lent = loan.direction == "LENT"
            return loanTxns.filter { it.type == TxnType.TRANSFER && (if (lent) it.accountId == loan.accountId else it.toAccountId == loan.accountId) }
                .sumOf { it.amount }
        }
    }
}
