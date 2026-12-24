package app.khutru.data

import app.khutru.data.db.LoanEntity
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LoanPaymentsTest {
    private val zone = ZoneId.of("Asia/Kathmandu")
    private fun ms(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun loan(dir: String) = LoanEntity("L", "loanAcc", dir, "NIMB", 1_000_000_00, ms(LocalDate.of(2026, 1, 1)), null, "REDUCING",
        createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun txn(id: String, type: TxnType, from: String, to: String?, amount: Long, d: LocalDate) =
        TxnEntity(id = id, type = type, accountId = from, toAccountId = to, amount = amount, date = ms(d), title = "", loanId = "L",
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun borrowedLoanPaymentsCombinePrincipalAndInterestPerDay() {
        val ts = listOf(
            txn("d", TxnType.TRANSFER, "loanAcc", "bank", 1_000_000_00, LocalDate.of(2026, 1, 1)), // disbursement
            txn("p1", TxnType.TRANSFER, "bank", "loanAcc", 12_000_00, LocalDate.of(2026, 2, 1)),
            txn("i1", TxnType.EXPENSE, "bank", null, 10_000_00, LocalDate.of(2026, 2, 1)),
            txn("p2", TxnType.TRANSFER, "bank", "loanAcc", 12_100_00, LocalDate.of(2026, 3, 1)),
        )
        val p = LoanRepository.payments(loan("BORROWED"), ts, zone)
        assertEquals(listOf(LocalDate.of(2026, 2, 1) to 22_000_00L, LocalDate.of(2026, 3, 1) to 12_100_00L), p.map { it.date to it.amount })
        assertEquals(24_100_00, LoanRepository.principalRepaid(loan("BORROWED"), ts))
        // The same payments split: principal lowers the loan, interest is the expense; the disbursement is no payment.
        assertEquals(listOf(PaidSplit(LocalDate.of(2026, 2, 1), 12_000_00, 10_000_00), PaidSplit(LocalDate.of(2026, 3, 1), 12_100_00, 0)),
            LoanRepository.paidSplits(loan("BORROWED"), ts, zone))
    }

    @Test fun lentLoanCountsMoneyComingBack() {
        val ts = listOf(
            txn("d", TxnType.TRANSFER, "bank", "loanAcc", 50_000_00, LocalDate.of(2026, 1, 1)), // money lent out
            txn("r1", TxnType.TRANSFER, "loanAcc", "cash", 5_000_00, LocalDate.of(2026, 2, 10)),
            txn("i1", TxnType.INCOME, "cash", null, 500_00, LocalDate.of(2026, 2, 10)),
        )
        val p = LoanRepository.payments(loan("LENT"), ts, zone)
        assertEquals(listOf(LocalDate.of(2026, 2, 10) to 5_500_00L), p.map { it.date to it.amount })
        assertEquals(5_000_00, LoanRepository.principalRepaid(loan("LENT"), ts))
        assertEquals(listOf(PaidSplit(LocalDate.of(2026, 2, 10), 5_000_00, 500_00)), LoanRepository.paidSplits(loan("LENT"), ts, zone))
    }
}
