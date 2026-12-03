package app.khutru.capture

import app.khutru.core.sms.Direction
import app.khutru.core.sms.ParsedTxn
import app.khutru.core.sms.PatternKind
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SalarySmsMatchTest {
    private val day = 86_400_000L
    private val payday = 1_796_000_000_000L
    private fun t(id: String, type: TxnType, acc: String, amt: Long, to: String? = null, ref: String? = "salary:bs:2083-8") =
        TxnEntity(id = id, type = type, accountId = acc, toAccountId = to, amount = amt, date = payday, title = id, sourceRef = ref,
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")
    private fun sms(dir: Direction, amt: Long, daysLater: Long) =
        ParsedTxn("Bank", PatternKind.BANK, dir, amt, occurredAt = payday + daysLater * day, confidence = 1.0)

    private val salary = listOf(
        t("income", TxnType.INCOME, "bank", 150_000_00),
        t("cit", TxnType.TRANSFER, "bank", 5_000_00, to = "cit", ref = "salary:bs:2083-8:CIT"),
        t("tds", TxnType.EXPENSE, "bank", 9_000_00, ref = "salary:bs:2083-8:tds"),
    )

    @Test fun bankCreditOfTakeHomeMatchesTheSalary() {
        // The bank credits 1,36,000 (after CIT and tax) five days after the salary was recorded.
        assertEquals("income", CaptureRepository.alreadyRecorded(sms(Direction.CREDIT, 136_000_00, 5), "bank", salary)?.id)
    }

    @Test fun fundDepositWeeksLaterMatchesTheTransfer() {
        assertEquals("cit", CaptureRepository.alreadyRecorded(sms(Direction.CREDIT, 5_000_00, 20), "cit", salary)?.id)
    }

    @Test fun ordinaryEntriesKeepTheShortWindow() {
        val other = listOf(t("x", TxnType.EXPENSE, "bank", 500_00, ref = null))
        assertNull(CaptureRepository.alreadyRecorded(sms(Direction.DEBIT, 500_00, 10), "bank", other))
        assertEquals("x", CaptureRepository.alreadyRecorded(sms(Direction.DEBIT, 500_00, 2), "bank", other)?.id)
    }
}
