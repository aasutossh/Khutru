package app.khutru.data

import app.khutru.core.sms.Direction
import app.khutru.core.sms.HintKind
import app.khutru.core.sms.ParsedTxn
import app.khutru.core.sms.PatternKind
import app.khutru.core.sms.TxnHint
import app.khutru.data.db.LoanEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmiMatcherTest {
    private fun loan(id: String, emi: Long, linked: String? = "bank", direction: String = "BORROWED", closed: Boolean = false, outstanding: Long = 10_00_000_00) =
        LoanView(
            LoanEntity(id = id, accountId = "loan-$id", direction = direction, counterparty = id, principal = 20_00_000_00, startDate = 0,
                firstDueDate = null, interestType = "REDUCING", emiAmount = emi, linkedAccountId = linked, closed = closed,
                createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""),
            terms = null, state = null, summary = null, payments = emptyList(), outstanding = outstanding, currency = "NPR",
        )
    private fun sms(amount: Long, emiWord: Boolean, direction: Direction = Direction.DEBIT) = ParsedTxn(
        institution = "Nabil", kind = PatternKind.BANK, direction = direction, amountMinor = amount,
        hint = if (emiWord) TxnHint(HintKind.LOAN_INSTALLMENT) else null, occurredAt = 0, confidence = 0.9)

    @Test fun bankSaysEmiAndOneLoanIsPaidFromThatAccount() {
        val m = EmiMatcher.match(sms(25_000_00, emiWord = true), "bank", "NPR", listOf(loan("home", 25_000_00)))!!
        assertEquals("home", m.loanId)
        // No schedule known: all of it lowers the loan.
        assertEquals(25_000_00L, m.principal); assertEquals(0L, m.interest)
    }

    @Test fun withoutTheEmiWordOnlyTheExactPictureCounts() {
        val loans = listOf(loan("home", 25_000_00))
        // Its EMI amount (within 2%), from its account: an EMI even though the bank did not say so.
        assertEquals("home", EmiMatcher.match(sms(25_300_00, emiWord = false), "bank", "NPR", loans)?.loanId)
        // A different amount, or another account: an ordinary debit.
        assertNull(EmiMatcher.match(sms(9_000_00, emiWord = false), "bank", "NPR", loans))
        assertNull(EmiMatcher.match(sms(25_000_00, emiWord = false), "cash", "NPR", loans))
    }

    @Test fun twoLoansOnOneAccountAreToldApartByAmount() {
        val loans = listOf(loan("home", 25_000_00), loan("car", 12_000_00))
        assertEquals("car", EmiMatcher.match(sms(12_000_00, emiWord = true), "bank", "NPR", loans)?.loanId)
        // Neither amount: unclear, so it is left for the user.
        assertNull(EmiMatcher.match(sms(18_000_00, emiWord = true), "bank", "NPR", loans))
    }

    @Test fun creditsClosedLentAndOtherCurrencyLoansNeverMatch() {
        assertNull(EmiMatcher.match(sms(25_000_00, true, Direction.CREDIT), "bank", "NPR", listOf(loan("home", 25_000_00))))
        assertNull(EmiMatcher.match(sms(25_000_00, true), "bank", "NPR", listOf(loan("home", 25_000_00, closed = true))))
        assertNull(EmiMatcher.match(sms(25_000_00, true), "bank", "NPR", listOf(loan("home", 25_000_00, direction = "LENT"))))
        assertNull(EmiMatcher.match(sms(25_000_00, true), "bank", "USD", listOf(loan("home", 25_000_00))))
        assertNull(EmiMatcher.match(sms(25_000_00, true), "bank", "NPR", listOf(loan("home", 25_000_00, outstanding = 0))))
    }

    /** A 25 lakh, 10%, 10-year home loan with its first instalment due on Poush 1 (2026-12-16), seen on 2026-12-05. */
    private fun planned(): LoanView {
        val terms = app.khutru.core.loan.LoanTerms(principal = 25_00_000_00, startDate = java.time.LocalDate.of(2026, 11, 16),
            firstDueDate = java.time.LocalDate.of(2026, 12, 16), interestType = app.khutru.core.loan.InterestType.REDUCING,
            annualRateBp = 1000, tenureMonths = 120)
        val state = app.khutru.core.loan.LoanTracker.evaluate(terms, emptyList(), java.time.LocalDate.of(2026, 12, 20))
        return loan("home", state.nextDueAmount).copy(terms = terms, state = state, outstanding = state.outstandingPrincipal)
    }
    private fun hinted(amount: Long, kind: HintKind) = sms(amount, false).copy(hint = TxnHint(kind))

    @Test fun twoSmsBankInterestThenPrincipalEachPayItsPart() {
        val v = planned()
        val s = v.state!!
        val interest = s.unpaidInterest.takeIf { it > 0 } ?: s.nextDue!!.interest
        val principal = s.nextDueAmount - interest
        // "Interest Recovery" SMS: the interest part only.
        val i = EmiMatcher.match(hinted(interest, HintKind.LOAN_INTEREST), "bank", "NPR", listOf(v))!!
        assertEquals(0L, i.principal); assertEquals(interest, i.interest)
        // "Principal Recovery" / "Installment Recovery" for the principal part: lowers the loan only.
        val p = EmiMatcher.match(hinted(principal, HintKind.LOAN_INSTALLMENT), "bank", "NPR", listOf(v))!!
        assertEquals(principal, p.principal); assertEquals(0L, p.interest)
    }

    @Test fun oneSmsForTheWholeInstalmentIsSplitInterestFirst() {
        val v = planned()
        val s = v.state!!
        val interest = s.unpaidInterest.takeIf { it > 0 } ?: s.nextDue!!.interest
        val m = EmiMatcher.match(hinted(s.nextDueAmount, HintKind.LOAN_INSTALLMENT), "bank", "NPR", listOf(v))!!
        assertEquals(interest, m.interest); assertEquals(s.nextDueAmount - interest, m.principal)
    }

    @Test fun bankWordingIsRecognised() {
        fun kind(r: String) = app.khutru.core.sms.RemarkHints.classify(r)?.kind
        assertEquals(HintKind.LOAN_INTEREST, kind("Interest Recovery 0012345"))
        assertEquals(HintKind.LOAN_INTEREST, kind("Loan Interest A/C 123"))
        assertEquals(HintKind.LOAN_INSTALLMENT, kind("Principal Recovery 0012345"))
        assertEquals(HintKind.LOAN_INSTALLMENT, kind("Installment Recovery"))
        assertEquals(HintKind.LOAN_INSTALLMENT, kind("HOME LOAN EMI"))
    }

    @Test fun emiWordWithNoLinkedAccountPicksTheOnlyLoanOrTheOneWithThatAmount() {
        assertEquals("home", EmiMatcher.match(sms(25_000_00, true), "bank", "NPR", listOf(loan("home", 25_000_00, linked = null)))?.loanId)
        val two = listOf(loan("home", 25_000_00, linked = null), loan("car", 12_000_00, linked = null))
        assertEquals("home", EmiMatcher.match(sms(25_000_00, true), "bank", "NPR", two)?.loanId)
        assertNull(EmiMatcher.match(sms(5_000_00, true), "bank", "NPR", two))
    }
}
