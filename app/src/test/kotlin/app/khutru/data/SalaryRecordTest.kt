package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class SalaryRecordTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var salary: SalaryRepository
    private lateinit var accounts: AccountRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app); val session = Session(settings)
        accounts = AccountRepository(db, session)
        salary = SalaryRepository(db, settings, accounts, TxnRepository(db, session))
    }
    @After fun tearDown() { db.close() }

    private suspend fun bal(id: String) = db.accounts().balanceAt(id, Long.MAX_VALUE)

    @Test fun ssfOnTopCitAndTaxLandInTheRightAccounts() = runBlocking {
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        val ssf = salary.createFundAccount("SSF", "NPR"); val cit = salary.createFundAccount("CIT", "NPR")
        val p = SalaryProfile(gross = 100_000_00, basic = 60_000_00, bankAccountId = bank, ssf = true, ssfAccountId = ssf,
            citAmount = 5_000_00, citAccountId = cit, tds = 2_000_00)
        val date = LocalDate.of(2026, 11, 30)
        assertTrue(!salary.alreadyRecorded(date))
        salary.record(p, date)
        // Income 100,000 + employer 12,000; out: SSF 6,600 + 12,000, CIT 5,000, tax 2,000.
        assertEquals(86_400_00L, bal(bank))
        assertEquals(18_600_00L, bal(ssf))
        assertEquals(5_000_00L, bal(cit))
        assertTrue(salary.alreadyRecorded(date))
        assertTrue(accounts.get(ssf)!!.locked)
    }

    @Test fun incompleteProfileIsRejected() {
        try { salary.split(SalaryProfile(gross = 1000, ssf = true)); fail() } catch (e: SalaryException) { assertEquals("Choose the SSF account", e.message) }
        try { salary.split(SalaryProfile(gross = 0)); fail() } catch (_: SalaryException) {}
    }
}
