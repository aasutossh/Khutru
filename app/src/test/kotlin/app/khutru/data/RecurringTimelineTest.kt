package app.khutru.data

import app.khutru.core.recurrence.Frequency
import app.khutru.core.recurrence.RecurrenceRule
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnLineEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RecurringTimelineTest {
    private val zone = ZoneOffset.UTC
    private val rule = RecurrenceRule(Frequency.MONTHLY, LocalDate.of(2026, 8, 1))
    private val today = LocalDate.of(2026, 11, 20)
    private fun ms(d: LocalDate) = d.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun e(id: String, d: LocalDate, status: TxnStatus = TxnStatus.POSTED, occ: LocalDate? = null, amt: Long = 1500000, acct: String = "bank", title: String = "Rent") =
        TxnEntity(id = id, type = TxnType.EXPENSE, accountId = acct, amount = amt, date = ms(d), title = title, status = status, recurringId = "r",
            occurrence = occ?.toEpochDay(), createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun statesFromFirstPaymentToNext() {
        val entries = listOf(
            e("early", LocalDate.of(2026, 7, 29), occ = LocalDate.of(2026, 8, 1)),            // paid early, linked explicitly
            e(RecurringTimeline.dueId("r", LocalDate.of(2026, 9, 1)), LocalDate.of(2026, 9, 1), TxnStatus.SKIPPED),
            e("legacy", LocalDate.of(2026, 11, 3)),                                           // no occurrence: nearest payment
        )
        val t = RecurringTimeline.build(rule, "r", entries, today, zone)
        assertEquals(listOf(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)), t.map { it.date })
        assertEquals(listOf(PaymentState.PAID, PaymentState.SKIPPED, PaymentState.MISSING, PaymentState.PAID, PaymentState.UPCOMING), t.map { it.state })
        assertEquals("legacy", t[3].entry?.id)
    }

    @Test fun suggestsOneEntryPerMissingPayment() {
        fun c(id: String, d: LocalDate, amt: Long, acct: String = "bank", title: String = "", cat: String? = null) =
            TxnWithLines(e(id, d, amt = amt, acct = acct, title = title).copy(recurringId = null),
                listOf(TxnLineEntity(id + "l", id, cat, amt, null, null, 0, 0, 0, "u", "u")))
        val oct = LocalDate.of(2026, 10, 1); val nov = LocalDate.of(2026, 11, 1)
        val cands = listOf(
            c("good", LocalDate.of(2026, 10, 2), 1500000, title = "House rent", cat = "housing"),
            c("weak", LocalDate.of(2026, 10, 1), 1400000, acct = "cash"),
            c("far", LocalDate.of(2026, 10, 25), 1500000),               // outside the window
            c("cheap", LocalDate.of(2026, 11, 1), 500000),               // amount too different
            c("nov", LocalDate.of(2026, 11, 4), 1500000, cat = "housing"),
        )
        val m = RecurringTimeline.suggest(listOf(oct, nov), cands, "bank", 1500000, setOf("housing"), "Rent", 10, zone)
        assertEquals(listOf(oct to "good", nov to "nov"), m.map { it.date to it.entry.txn.id })
    }
}
