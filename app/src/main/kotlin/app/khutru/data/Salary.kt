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
import app.khutru.core.calendar.toBsDate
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
    /** Manual monthly tax, used when [autoTax] is off. */
    val tds: Long = 0,
    /** Work out the tax from Nepal's slabs for the fiscal year, re-spread every month (handles raises and bonuses). */
    val autoTax: Boolean = true,
    val female: Boolean = false,
    /** Yearly premiums, deductible up to the schedule's caps. */
    val lifeInsurance: Long = 0,
    val healthInsurance: Long = 0,
    /** Bonuses still expected this fiscal year (e.g. Dashain), so the tax is spread over the year, not hit at once. */
    val expectedBonus: Long = 0,
    /**
     * Salary and tax from this fiscal year's months that are not recorded in Khutru (e.g. started using it mid-year),
     * for the fiscal year [priorFy]. When not given, those months are assumed at the current salary with tax withheld evenly.
     */
    val priorFy: String? = null,
    val priorIncome: Long? = null,
    val priorTds: Long? = null,
    /** Pay day: day [payDay] (0 = last day) of each Nepali ("BS") or English ("AD") month; Home asks from then on. */
    val payCalendar: String = "BS",
    val payDay: Int = 1,
    /** Home doesn't ask again before this day (epoch day), after "Not yet". */
    val snoozedUntil: Long? = null,
)

/** This fiscal year's tax for the salary: what was received and withheld so far and what to withhold this month. */
data class TaxEstimate(
    val schedule: app.khutru.core.tax.TaxSchedule,
    val monthsReceived: Int,
    /** Earlier months of the year not recorded here, and whether their figures were entered or assumed. */
    val monthsEarlier: Int,
    val earlierEntered: Boolean,
    val monthsLeft: Int,
    val incomeSoFar: Long,
    val withheldSoFar: Long,
    val result: app.khutru.core.tax.TaxResult,
    val thisMonth: Long,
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

    /** The split for a profile; throws [SalaryException] for an incomplete setup. [preview] allows unchosen fund accounts. */
    fun split(p: SalaryProfile, preview: Boolean = false): SalarySplit {
        if (p.gross <= 0) throw SalaryException("Enter the gross salary")
        val rules = buildList {
            if (p.ssf) {
                val acc = p.ssfAccountId ?: if (preview) "" else throw SalaryException("Choose the SSF account")
                add(DeductionRule("SSF (employee 11%)".replace("11", (p.ssfEmployeeBp / 100.0).fmt()), DeductionShare.EMPLOYEE, acc, percentOfBasicBp = p.ssfEmployeeBp))
                add(DeductionRule("SSF (employer 20%)".replace("20", (p.ssfEmployerBp / 100.0).fmt()), DeductionShare.EMPLOYER, acc, percentOfBasicBp = p.ssfEmployerBp))
            }
            if (p.citAmount > 0) add(DeductionRule("CIT", DeductionShare.EMPLOYEE, p.citAccountId ?: if (preview) "" else throw SalaryException("Choose the CIT account"), fixedAmount = p.citAmount))
        }
        val s = try {
            SalaryDeductions.split(p.gross, rules, if (p.basic > 0) p.basic else p.gross, EmployerShareMode.valueOf(p.employerMode))
        } catch (e: IllegalArgumentException) { throw SalaryException(e.message ?: "Deductions are larger than the salary") }
        if (!p.autoTax && p.tds > s.netTakeHome) throw SalaryException("Tax is larger than the take-home pay")
        return s
    }

    /** One salary per Nepali month. */
    fun refFor(date: LocalDate, calendar: String = "BS"): String =
        if (calendar == "AD") "salary:ad:${date.year}-${date.monthValue}" else date.toBsDate().let { "salary:bs:${it.year}-${it.month}" }

    /** This month's pay day (in the pay calendar) for the month containing [today]. */
    fun payDate(p: SalaryProfile, today: LocalDate): LocalDate = if (p.payCalendar == "AD") {
        val len = today.lengthOfMonth()
        today.withDayOfMonth(if (p.payDay <= 0) len else p.payDay.coerceAtMost(len))
    } else {
        val b = today.toBsDate(); val len = b.lengthOfMonth()
        b.withDayOfMonth(if (p.payDay <= 0) len else p.payDay.coerceAtMost(len)).toLocalDate()
    }
    private fun legacyRefFor(month: LocalDate) = "salary:${month.year}-${month.monthValue}"

    suspend fun alreadyRecorded(date: LocalDate, calendar: String = "BS"): Boolean =
        db.txns().findBySourceRef(refFor(date, calendar)) != null || db.txns().findBySourceRef(legacyRefFor(date)) != null

    /**
     * The year's tax from the salary entries already recorded this fiscal year plus the current salary for the months
     * left (and [expectedBonus][SalaryProfile.expectedBonus]), and the share to withhold in the month of [date].
     * [extraThisMonth] is a bonus paid with this month's salary.
     */
    suspend fun estimate(p: SalaryProfile, date: LocalDate = LocalDate.now(zone), extraThisMonth: Long = 0): TaxEstimate? {
        val s = runCatching { split(p, preview = true) }.getOrNull() ?: return null
        val fy = app.khutru.core.calendar.FiscalYear.of(date)
        val schedule = app.khutru.core.tax.NepalTaxSchedules.forYear(fy.label)
        val from = fy.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = fy.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val past = db.txns().bySourcePrefixBetween("salary:", from, to)
        val thisRef = refFor(date, p.payCalendar)
        val counted = past.filter { !it.sourceRef.orEmpty().startsWith(thisRef) } // re-recording a month replaces it
        val income = counted.filter { it.type == TxnType.INCOME }.sumOf { it.amount }
        val retirement = counted.filter { it.type == TxnType.TRANSFER }.sumOf { it.amount }
        val withheld = counted.filter { it.sourceRef.orEmpty().endsWith(":tds") }.sumOf { it.amount }
        val months = counted.filter { it.type == TxnType.INCOME && it.sourceRef.orEmpty().indexOf(':', "salary:bs:".length) < 0 }
            .mapNotNull { it.sourceRef }.distinct().size
        // Months of the fiscal year from this one to Ashadh, this one included.
        val monthsLeft = 12 - (date.toBsDate().month - 4 + 12) % 12
        val perMonthRetire = s.lines.filter { it.kind == SalaryLineKind.TRANSFER }.sumOf { it.amount }
        val bonusLeft = (p.expectedBonus - extraThisMonth).coerceAtLeast(0)
        // Months of this year before today that have no salary here: entered from payslips, or assumed like now.
        val earlier = (12 - monthsLeft - months).coerceAtLeast(0)
        val entered = p.priorFy == fy.label && p.priorIncome != null
        val earlierIncome = if (entered) p.priorIncome!! else earlier * s.totalIncome
        val earlierRetire = if (entered) 0L else earlier * perMonthRetire
        val result = app.khutru.core.tax.NepalTax.compute(app.khutru.core.tax.TaxInput(
            annualIncome = income + earlierIncome + monthsLeft * s.totalIncome + extraThisMonth + bonusLeft,
            retirementContributions = retirement + earlierRetire + monthsLeft * perMonthRetire,
            lifeInsurancePremium = p.lifeInsurance, healthInsurancePremium = p.healthInsurance,
            ssfContributor = p.ssf, female = p.female,
        ), schedule)
        // Tax on a bonus paid now is withheld now; the rest of the year's tax is spread over the months left.
        val bonusShare = if (extraThisMonth > 0 && result.annualIncome > 0) {
            val without = app.khutru.core.tax.NepalTax.compute(app.khutru.core.tax.TaxInput(
                annualIncome = result.annualIncome - extraThisMonth, retirementContributions = retirement + earlierRetire + monthsLeft * perMonthRetire,
                lifeInsurancePremium = p.lifeInsurance, healthInsurancePremium = p.healthInsurance, ssfContributor = p.ssf, female = p.female,
            ), schedule).annualTax
            (result.annualTax - without).coerceAtLeast(0)
        } else 0L
        val earlierTds = if (entered) p.priorTds ?: 0 else (result.annualTax - bonusShare) * earlier / 12
        val regular = app.khutru.core.tax.NepalTax.monthlyWithholding(result.annualTax - bonusShare, withheld + earlierTds, monthsLeft)
        return TaxEstimate(schedule, months, earlier, entered, monthsLeft, income + earlierIncome, withheld + earlierTds, result, regular + bonusShare)
    }

    /** The tax to withhold for [date]'s salary: from the slabs, or the manual amount. */
    suspend fun taxFor(p: SalaryProfile, date: LocalDate, extra: Long = 0): Long =
        if (p.autoTax) estimate(p, date, extra)?.thisMonth ?: 0 else p.tds

    /** Whether Home should ask "Salary received?" today. */
    suspend fun shouldAsk(p: SalaryProfile, today: LocalDate = LocalDate.now(zone)): Boolean =
        p.gross > 0 && p.bankAccountId != null && runCatching { split(p) }.isSuccess &&
            !today.isBefore(payDate(p, today)) && (p.snoozedUntil == null || today.toEpochDay() >= p.snoozedUntil) &&
            !alreadyRecorded(today, p.payCalendar)

    /** Creates a locked retirement account for SSF or CIT and returns its id. */
    suspend fun createFundAccount(name: String, currency: String): String = accounts.save(AccountEntity(
        id = newId(), ownerId = "", name = name, subtype = AccountSubtype.RETIREMENT_FUND, currency = currency, locked = true,
        createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
    )).id

    /**
     * Posts one month's salary: income of the total into the bank account, a transfer per fund contribution, and the
     * tax as an expense. The take-home that stays in the bank equals the payslip's net pay minus tax.
     */
    suspend fun record(p: SalaryProfile, date: LocalDate, extra: Long = 0): Long {
        val s = split(p)
        val tds = taxFor(p, date, extra)
        if (tds > s.netTakeHome + extra) throw SalaryException("Tax is larger than the take-home pay")
        val bank = p.bankAccountId ?: throw SalaryException("Choose the account the salary comes into")
        val ms = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val cats = db.categories().all()
        val salaryCat = cats.firstOrNull { it.type == CategoryType.INCOME && it.parentId == null && it.name.equals("Salary", true) }?.id
        val taxCat = cats.firstOrNull { it.type == CategoryType.EXPENSE && it.name.equals("Taxes", true) }?.id
        val ref = refFor(date, p.payCalendar)
        db.withTransaction {
            txns.save(TxnDraft(type = TxnType.INCOME, accountId = bank, amount = s.totalIncome, date = ms, title = "Salary",
                lines = listOf(LineDraft(salaryCat, s.totalIncome)), source = TxnSource.RECURRING, sourceRef = ref))
            s.lines.filter { it.kind == SalaryLineKind.TRANSFER && it.amount > 0 }.forEach { l ->
                txns.save(TxnDraft(type = TxnType.TRANSFER, accountId = bank, toAccountId = l.accountId, amount = l.amount, date = ms,
                    title = l.name, source = TxnSource.RECURRING, sourceRef = "$ref:${l.name}"))
            }
            if (extra > 0) txns.save(TxnDraft(type = TxnType.INCOME, accountId = bank, amount = extra, date = ms, title = "Bonus",
                lines = listOf(LineDraft(salaryCat, extra)), source = TxnSource.RECURRING, sourceRef = "$ref:bonus"))
            if (tds > 0) txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = bank, amount = tds, date = ms, title = "Income tax (TDS)",
                lines = listOf(LineDraft(taxCat, tds)), source = TxnSource.RECURRING, sourceRef = "$ref:tds"))
        }
        if (p.expectedBonus > 0 && extra > 0) save(p.copy(expectedBonus = (p.expectedBonus - extra).coerceAtLeast(0)))
        return tds
    }

    private fun Double.fmt() = if (this % 1.0 == 0.0) toInt().toString() else toString()
}
