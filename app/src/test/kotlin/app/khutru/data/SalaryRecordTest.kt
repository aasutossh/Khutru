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
            citAmount = 5_000_00, citAccountId = cit, tds = 2_000_00, autoTax = false)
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

    @Test fun autoTaxIsReSpreadAfterARaiseAndBonusIsTaxedWhenPaid() = runBlocking {
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        var p = SalaryProfile(gross = 150_000_00, bankAccountId = bank)
        // Shrawan 2083 (first month of FY 2083/84): 18 lakh a year -> 1,20,000 tax -> 10,000 a month.
        assertEquals(10_000_00L, salary.record(p, LocalDate.of(2026, 8, 1)))
        // Raise to 2 lakh from Bhadra: year = 1.5L + 11 x 2L = 23.5L -> 2,30,000 tax; 2,20,000 left over 11 months.
        p = p.copy(gross = 200_000_00)
        assertEquals(20_000_00L, salary.taxFor(p, LocalDate.of(2026, 9, 1)))
        // A 1 lakh bonus paid in Bhadra: its tax (20% band) is withheld that month on top.
        assertEquals(40_000_00L, salary.taxFor(p, LocalDate.of(2026, 9, 1), extra = 100_000_00))
    }

    @Test fun startingMidYearAssumesEarlierMonthsOrUsesPayslipFigures() = runBlocking {
        val p = SalaryProfile(gross = 150_000_00, bankAccountId = "bank")
        val mangsir = LocalDate.of(2026, 12, 3) // 8 months left, 4 earlier with nothing recorded
        // Assumed: 18 lakh year, 1,20,000 tax, 40,000 already withheld for the 4 earlier months -> 10,000.
        assertEquals(10_000_00L, salary.taxFor(p, mangsir))
        // Payslip says only 4 lakh was earned (joined late) and 2,000 tax withheld: year 16L -> 80,000 tax; 78,000 / 8.
        val q = p.copy(priorFy = "2083/84", priorIncome = 400_000_00, priorTds = 2_000_00)
        assertEquals(9_750_00L, salary.taxFor(q, mangsir))
    }

    @Test fun payDayInEitherCalendar() {
        val today = LocalDate.of(2026, 12, 3) // 17 Mangsir 2083
        assertEquals(LocalDate.of(2026, 12, 31), salary.payDate(SalaryProfile(payCalendar = "AD", payDay = 0), today))
        assertEquals(LocalDate.of(2026, 12, 25), salary.payDate(SalaryProfile(payCalendar = "AD", payDay = 25), today))
        // 1 Mangsir 2083 = 17 Nov 2026; one salary per Nepali month and per English month are told apart.
        assertEquals(LocalDate.of(2026, 11, 17), salary.payDate(SalaryProfile(payCalendar = "BS", payDay = 1), today))
        assertTrue(salary.refFor(today, "AD") != salary.refFor(today, "BS"))
    }

    @Test fun incompleteProfileIsRejected() {
        try { salary.split(SalaryProfile(gross = 1000, ssf = true)); fail() } catch (e: SalaryException) { assertEquals("Choose the SSF account", e.message) }
        try { salary.split(SalaryProfile(gross = 0)); fail() } catch (_: SalaryException) {}
    }
}
