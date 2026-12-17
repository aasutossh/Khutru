package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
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

    @Test fun oneMonthCanDifferFromTheProfile() = runBlocking {
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        val cit = salary.createFundAccount("CIT", "NPR")
        val p = SalaryProfile(gross = 100_000_00, bankAccountId = bank, citAmount = 5_000_00, citAccountId = cit, tds = 2_000_00, autoTax = false)
        // This month's payslip: overtime made it 1,10,000, CIT 6,000, tax 3,100.
        val edits = SalaryEdits(gross = 110_000_00, lines = mapOf("CIT" to 6_000_00), tds = 3_100_00)
        assertEquals(100_900_00L, salary.preview(p, LocalDate.of(2026, 11, 30), edits = edits).takeHome)
        salary.record(p, LocalDate.of(2026, 11, 30), edits = edits)
        assertEquals(100_900_00L, bal(bank))
        assertEquals(6_000_00L, bal(cit))
        try { salary.record(p, LocalDate.of(2026, 12, 30), edits = SalaryEdits(tds = 200_000_00)); fail() } catch (_: SalaryException) {}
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

    @Test fun bonusOnItsOwnDayIsTaxedThenCountedForTheRestOfTheYear() = runBlocking {
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        val p = SalaryProfile(gross = 150_000_00, bankAccountId = bank, expectedBonus = 100_000_00)
        // Before the bonus is paid the months are taxed on salary alone (an old "expected bonus" is ignored):
        // an 18 lakh year, 1,20,000 tax, 10,000 a month.
        assertEquals(10_000_00L, salary.record(p, LocalDate.of(2026, 8, 1)))
        // Dashain bonus paid on its own day in Ashwin: tax on it at the 20% band, withheld at once.
        val tax = salary.recordBonus(p, LocalDate.of(2026, 10, 10), 100_000_00, bank)
        assertEquals(20_000_00L, tax)
        // The bonus is income and its TDS counts as withheld; it is not a month of salary, and nothing is expected any more.
        val e = salary.estimate(p.copy(expectedBonus = 0), LocalDate.of(2026, 11, 1))!!
        assertEquals(1, e.monthsReceived)
        assertEquals(150_000_00L + 100_000_00L + e.monthsEarlier * 150_000_00L, e.incomeSoFar)
        assertEquals(19 * 100_000_00L, e.result.annualIncome)
    }

    @Test fun lifeAndHouseInsuranceAndRemoteAreaLowerTheTax() = runBlocking {
        val p = SalaryProfile(gross = 150_000_00, bankAccountId = "bank")
        val base = salary.estimate(p, LocalDate.of(2026, 8, 1))!!.result.annualTax
        val less = salary.estimate(p.copy(lifeInsurance = 40_000_00, houseInsurance = 5_000_00, remoteArea = "A"), LocalDate.of(2026, 8, 1))!!.result
        // 18 lakh income sits in the 20% band: 95,000 off taxable income saves 19,000.
        assertEquals(base - 19_000_00L, less.annualTax)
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

    @Test fun earlierMonthsAtAnotherRateWithBonusAndTheirSsfMatchThePayrollSheet() = runBlocking {
        // A real FY 2083/84 sheet: raise in Mangsir, festive allowance in Ashoj, salaries kept in another app.
        val p = SalaryProfile(gross = 154_800_00, basic = 77_400_00, bankAccountId = "bank", ssf = true, ssfAccountId = "ssf",
            lifeInsurance = 29_100_00, priorFy = "2083/84", priorIncome = 699_419_00, priorTds = 19_693_00, priorRetirement = 81_840_00)
        val mangsir = LocalDate.of(2026, 12, 3)
        val e = salary.estimate(p, mangsir)!!
        assertEquals(1_758_767_00L, e.result.taxableIncome)
        assertEquals(101_753_40L, e.result.annualTax)
        assertEquals(10_257_55L, e.thisMonth)
        // Left blank, the earlier SSF is the current share of the earlier salary, never none.
        assertTrue(salary.taxFor(p.copy(priorRetirement = null), mangsir) < 12_000_00L)
    }

    @Test fun payDayInEitherCalendar() {
        val today = LocalDate.of(2026, 12, 3) // 17 Mangsir 2083
        assertEquals(LocalDate.of(2026, 12, 31), salary.payDate(SalaryProfile(payCalendar = "AD", payDay = 0), today))
        assertEquals(LocalDate.of(2026, 12, 25), salary.payDate(SalaryProfile(payCalendar = "AD", payDay = 25), today))
        // 1 Mangsir 2083 = 17 Nov 2026; one salary per Nepali month and per English month are told apart.
        assertEquals(LocalDate.of(2026, 11, 17), salary.payDate(SalaryProfile(payCalendar = "BS", payDay = 1), today))
        assertTrue(salary.refFor(today, "AD") != salary.refFor(today, "BS"))
    }

    private fun category(id: String, parent: String?, name: String, type: CategoryType) =
        CategoryEntity(id, "u", parent, name, type, null, null, 0, false, 0, 0, "u", "u")

    /** Category of each recorded entry, by title. */
    private fun categoriesByTitle(): Map<String, String?> = db.openHelper.readableDatabase
        .query("SELECT t.title, l.categoryId FROM txn t JOIN txn_line l ON l.txnId = t.id WHERE t.type IN ('EXPENSE', 'INCOME')").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), if (c.isNull(1)) null else c.getString(1)) }
        }

    @Test fun salaryBonusAndTaxGoToTheirCategories() = runBlocking {
        val inc = CategoryType.INCOME; val exp = CategoryType.EXPENSE
        listOf(category("sal", null, "Salary", inc), category("bonus", "sal", "Bonus", inc),
            category("taxes", null, "Taxes", exp), category("it", "taxes", "Income tax", exp)).forEach { db.categories().upsert(it) }
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        val p = SalaryProfile(gross = 100_000_00, bankAccountId = bank, tds = 2_000_00, autoTax = false)
        salary.record(p, LocalDate.of(2026, 11, 30), extra = 10_000_00)
        assertEquals(mapOf("Salary" to "sal", "Bonus" to "bonus", "Income tax (TDS)" to "it"), categoriesByTitle())
    }

    @Test fun olderTreeWithoutBonusOrIncomeTaxStillWorks() = runBlocking {
        val inc = CategoryType.INCOME; val exp = CategoryType.EXPENSE
        listOf(category("sal", null, "Salary", inc), category("fees", null, "Fees & Charges", exp),
            category("taxes", "fees", "Taxes", exp)).forEach { db.categories().upsert(it) }
        val bank = accounts.save(AccountEntity(id = "bank", ownerId = "", name = "Bank", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")).id
        val p = SalaryProfile(gross = 100_000_00, bankAccountId = bank, tds = 2_000_00, autoTax = false)
        salary.record(p, LocalDate.of(2026, 11, 30), extra = 10_000_00)
        assertEquals(mapOf("Salary" to "sal", "Bonus" to "sal", "Income tax (TDS)" to "taxes"), categoriesByTitle())
    }

    @Test fun incompleteProfileIsRejected() {
        try { salary.split(SalaryProfile(gross = 1000, ssf = true)); fail() } catch (e: SalaryException) { assertEquals("Choose the SSF account", e.message) }
        try { salary.split(SalaryProfile(gross = 0)); fail() } catch (_: SalaryException) {}
    }
}
