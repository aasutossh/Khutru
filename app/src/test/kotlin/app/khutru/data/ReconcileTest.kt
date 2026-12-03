package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.capture.CaptureRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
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
class ReconcileTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository
    private lateinit var rec: ReconcileRepository
    private val zone = ZoneId.systemDefault()
    private fun ms(d: LocalDate) = d.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val session = Session(SettingsRepository(app))
        txns = TxnRepository(db, session); rec = ReconcileRepository(db, session, CaptureRepository(db), txns)
    }
    @After fun tearDown() { db.close() }

    @Test fun adjustmentMakesTheBalanceMatchAndEntriesAreCleared() = runBlocking {
        AccountRepository(db, Session(SettingsRepository(app))).save(AccountEntity(id = "bank", ownerId = "", name = "Bank", openingBalance = 10_000_00,
            createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
        val d = LocalDate.of(2026, 12, 1)
        txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "bank", amount = 1_000_00, date = ms(d), lines = listOf(LineDraft(null, 1_000_00))))
        assertEquals(9_000_00L, rec.appBalanceAt("bank", d))

        val diff = rec.finish("bank", d, 8_500_00, adjust = true)
        assertEquals(-500_00L, diff)
        assertEquals(8_500_00L, rec.appBalanceAt("bank", d))
        val a = db.accounts().get("bank")!!
        assertEquals(8_500_00L, a.reconciledBalance)
        assertTrue(db.txns().postedFor("bank", Long.MIN_VALUE, Long.MAX_VALUE).all { it.cleared })
    }

    @Test fun driftPointsAtWhereTheyStoppedMatching() {
        fun c(day: Int, bank: Long, app: Long) = SmsBalanceCheck(LocalDate.of(2026, 12, day), 0, bank, app)
        // Newest first: Dec 5 and 4 differ, Dec 3 matched.
        val drift = ReconcileRepository.drift(listOf(c(5, 100, 90), c(4, 120, 110), c(3, 130, 130), c(2, 150, 140)))!!
        assertEquals(LocalDate.of(2026, 12, 3), drift.lastMatch)
        assertEquals(LocalDate.of(2026, 12, 4), drift.firstMismatch)
        assertNull(ReconcileRepository.drift(listOf(c(5, 1, 1))))
        // Gap 0 -> 10 -> 10 -> 10: one jump of +10 between Dec 3 and 4... newest-first input.
        val j = ReconcileRepository.jumps(listOf(c(5, 100, 90), c(4, 120, 110), c(3, 130, 130), c(2, 150, 140)))
        assertEquals(listOf(Jump(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3), 10), Jump(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 4), -10)), j)
    }

    @Test fun subscriptionMonthlyCost() {
        assertEquals(1_200_00L, monthlyCost(14_400_00, "YEARLY", 1))
        assertEquals(1_500_00L, monthlyCost(1_500_00, "MONTHLY", 1))
        assertEquals(1_000_00L, monthlyCost(3_000_00, "MONTHLY", 3))
    }
}
