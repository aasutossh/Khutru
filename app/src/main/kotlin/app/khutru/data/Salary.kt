package app.khutru.data

import androidx.room.withTransaction
import app.khutru.core.loan.DeductionRule
import app.khutru.core.loan.DeductionShare
import app.khutru.core.loan.EmployerShareMode
import app.khutru.core.loan.SalaryDeductions
import app.khutru.core.loan.SalaryLineKind
import app.khutru.core.loan.SalarySplit
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnSource
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

/**
 * Monthly salary setup. Percentages are basis points of [basic] (SSF: employee 11% = 1100, employer 20% = 2000).
 * [citAmount] is a fixed monthly CIT contribution; [tds] the monthly income tax withheld (recorded as an expense).
 */
@Serializable
data class SalaryProfile(
    val gross: Long = 0,
    val basic: Long = 0,
    val bankAccountId: String? = null,
    val employerMode: String = EmployerShareMode.ON_TOP.name,
    val ssf: Boolean = false,
    val ssfEmployeeBp: Int = 1100,
    val ssfEmployerBp: Int = 2000,
    val ssfAccountId: String? = null,
    val citAmount: Long = 0,
    val citAccountId: String? = null,
    val tds: Long = 0,
)

class SalaryException(message: String) : Exception(message)

class SalaryRepository(
    private val db: KhutruDatabase,
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val txns: TxnRepository,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val zone get() = ZoneId.systemDefault()

    val profile: Flow<SalaryProfile> = settings.salaryJson.map { s ->
        s?.let { runCatching { json.decodeFromString(SalaryProfile.serializer(), it) }.getOrNull() } ?: SalaryProfile()
    }

    suspend fun save(p: SalaryProfile) = settings.setSalaryJson(json.encodeToString(SalaryProfile.serializer(), p))

    /** The split for a profile; throws [SalaryException] for an incomplete setup. */
    fun split(p: SalaryProfile): SalarySplit {
        if (p.gross <= 0) throw SalaryException("Enter the gross salary")
        val rules = buildList {
            if (p.ssf) {
                val acc = p.ssfAccountId ?: throw SalaryException("Choose the SSF account")
                add(DeductionRule("SSF (employee 11%)".replace("11", (p.ssfEmployeeBp / 100.0).fmt()), DeductionShare.EMPLOYEE, acc, percentOfBasicBp = p.ssfEmployeeBp))
                add(DeductionRule("SSF (employer 20%)".replace("20", (p.ssfEmployerBp / 100.0).fmt()), DeductionShare.EMPLOYER, acc, percentOfBasicBp = p.ssfEmployerBp))
            }
            if (p.citAmount > 0) add(DeductionRule("CIT", DeductionShare.EMPLOYEE, p.citAccountId ?: throw SalaryException("Choose the CIT account"), fixedAmount = p.citAmount))
        }
        val s = try {
            SalaryDeductions.split(p.gross, rules, if (p.basic > 0) p.basic else p.gross, EmployerShareMode.valueOf(p.employerMode))
        } catch (e: IllegalArgumentException) { throw SalaryException(e.message ?: "Deductions are larger than the salary") }
        if (p.tds > s.netTakeHome) throw SalaryException("Tax is larger than the take-home pay")
        return s
    }

    fun refFor(month: LocalDate) = "salary:${month.year}-${month.monthValue}"

    suspend fun alreadyRecorded(date: LocalDate): Boolean = db.txns().findBySourceRef(refFor(date)) != null

    /** Creates a locked retirement account for SSF or CIT and returns its id. */
    suspend fun createFundAccount(name: String, currency: String): String = accounts.save(AccountEntity(
        id = newId(), ownerId = "", name = name, subtype = AccountSubtype.RETIREMENT_FUND, currency = currency, locked = true,
        createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
    )).id

    /**
     * Posts one month's salary: income of the total into the bank account, a transfer per fund contribution, and the
     * tax as an expense. The take-home that stays in the bank equals the payslip's net pay minus tax.
     */
    suspend fun record(p: SalaryProfile, date: LocalDate) {
        val s = split(p)
        val bank = p.bankAccountId ?: throw SalaryException("Choose the account the salary comes into")
        val ms = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val cats = db.categories().all()
        val salaryCat = cats.firstOrNull { it.type == CategoryType.INCOME && it.parentId == null && it.name.equals("Salary", true) }?.id
        val taxCat = cats.firstOrNull { it.type == CategoryType.EXPENSE && it.name.equals("Taxes", true) }?.id
        val ref = refFor(date)
        db.withTransaction {
            txns.save(TxnDraft(type = TxnType.INCOME, accountId = bank, amount = s.totalIncome, date = ms, title = "Salary",
                lines = listOf(LineDraft(salaryCat, s.totalIncome)), source = TxnSource.RECURRING, sourceRef = ref))
            s.lines.filter { it.kind == SalaryLineKind.TRANSFER && it.amount > 0 }.forEach { l ->
                txns.save(TxnDraft(type = TxnType.TRANSFER, accountId = bank, toAccountId = l.accountId, amount = l.amount, date = ms,
                    title = l.name, source = TxnSource.RECURRING, sourceRef = "$ref:${l.name}"))
            }
            if (p.tds > 0) txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = bank, amount = p.tds, date = ms, title = "Income tax (TDS)",
                lines = listOf(LineDraft(taxCat, p.tds)), source = TxnSource.RECURRING, sourceRef = "$ref:tds"))
        }
    }

    private fun Double.fmt() = if (this % 1.0 == 0.0) toInt().toString() else toString()
}
