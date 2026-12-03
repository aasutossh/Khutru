package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.RecurringRuleEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RecurringPaymentsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.systemDefault()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository
    private lateinit var rec: RecurringRepository
    private val today = LocalDate.of(2026, 11, 20)
    private fun ms(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val session = Session(SettingsRepository(app))
        txns = TxnRepository(db, session); rec = RecurringRepository(db, session, txns)
    }
    @After fun tearDown() { db.close() }

    private suspend fun rule(created: LocalDate): RecurringRuleEntity {
        val r = RecurringRuleEntity(id = "r", ownerId = "u", name = "Rent", freq = "MONTHLY", interval = 1, calendar = "AD",
            anchorDate = ms(LocalDate.of(2026, 8, 1)), endDate = null, remindDaysBefore = 0, active = true,
            templateJson = rec.encode(TxnTemplate(TxnType.EXPENSE, "bank", amount = 1500000, title = "Rent", lines = listOf(TemplateLine(null, 1500000)))),
            createdAt = ms(created), updatedAt = 0, createdBy = "u", updatedBy = "u")
        db.recurring().upsert(r); return r
    }
    private suspend fun spend(d: LocalDate) = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "bank", amount = 1500000, date = ms(d),
        title = "House rent", lines = listOf(LineDraft(null, 1500000))))

    @Test fun oldPaymentsAreFlaggedNotGeneratedAndCanBeLinked() = runBlocking {
        val r = rule(created = LocalDate.of(2026, 11, 15))
        val sep = spend(LocalDate.of(2026, 9, 2))

        assertEquals(0, rec.generateDue(today)) // Aug–Nov are before the rule was added: no Due pile
        var t = rec.timeline(r, rec.entries("r").first(), today)
        assertEquals(4, t.count { it.state == PaymentState.MISSING })

        val missing = t.filter { it.state == PaymentState.MISSING }.map { it.date }
        val m = rec.suggestions(r, missing)
        assertEquals(listOf(LocalDate.of(2026, 9, 1) to sep), m.map { it.date to it.entry.txn.id })

        txns.linkRecurring(sep, "r", LocalDate.of(2026, 9, 1).toEpochDay())
        rec.skipPayment(r, LocalDate.of(2026, 8, 1))
        t = rec.timeline(r, rec.entries("r").first(), today)
        assertEquals(PaymentState.SKIPPED, t[0].state)
        assertEquals(PaymentState.PAID, t[1].state)
        assertEquals(2, t.count { it.state == PaymentState.MISSING })
        assertTrue(txns.history(sep).first().any { EntryHistory.decode(it.after)?.recurringId == "r" })
    }

    @Test fun payingEarlyReplacesTheDueEntryAndStopsGeneration() = runBlocking {
        rule(created = LocalDate.of(2026, 7, 1))
        rec.generateDue(LocalDate.of(2026, 10, 1)) // creates Due for Aug, Sep, Oct
        val octDue = RecurringTimeline.dueId("r", LocalDate.of(2026, 10, 1))
        assertEquals(TxnStatus.DUE, txns.get(octDue)!!.txn.status)

        val paid = spend(LocalDate.of(2026, 9, 28))
        txns.linkRecurring(paid, "r", LocalDate.of(2026, 10, 1).toEpochDay())
        assertNull(txns.get(octDue)?.txn?.takeIf { !it.deleted })

        // Pay November early; generating later must not add a Due for it.
        val nov = spend(LocalDate.of(2026, 10, 20))
        txns.linkRecurring(nov, "r", LocalDate.of(2026, 11, 1).toEpochDay())
        rec.generateDue(LocalDate.of(2026, 11, 5))
        assertNull(txns.get(RecurringTimeline.dueId("r", LocalDate.of(2026, 11, 1)))?.txn?.takeIf { !it.deleted })
    }
}
