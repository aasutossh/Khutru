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
import app.khutru.ui.i18n.t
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
    /** Yearly premium on insuring your own house (up to Rs 5,000 counts). */
    val houseInsurance: Long = 0,
    /** Donations this fiscal year to approved organisations (up to 5% of income or Rs 1 lakh counts). */
    val donations: Long = 0,
    /** Approved medical expenses this fiscal year: 15% comes off the tax, at most Rs 750. */
    val medicalExpenses: Long = 0,
    /** Workplace remote-area category "A".."E" (Rs 50,000 to 10,000 off taxable income), or null. */
    val remoteArea: String? = null,
    /** Couple slabs, for years that have them (FY 2082/83). */
    val married: Boolean = false,
    /** Bonuses still expected this fiscal year (e.g. Dashain), so the tax is spread over the year, not hit at once. */
    val expectedBonus: Long = 0,
    /**
     * Salary and tax from this fiscal year's months that are not recorded in Khutru (e.g. started using it mid-year),
     * for the fiscal year [priorFy]. When not given, those months are assumed at the current salary with tax withheld evenly.
     */
    val priorFy: String? = null,
    val priorIncome: Long? = null,
    val priorTds: Long? = null,
    /**
     * SSF and CIT paid in those earlier months (employee and employer), deductible like this year's. Null = the same
     * share of [priorIncome] as the current salary pays into the funds.
     */
    val priorRetirement: Long? = null,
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
    /** Part of [thisMonth] that is tax on the bonus paid now. */
    val bonusTax: Long = 0,
)

class SalaryException(message: String) : Exception(message)

/**
 * One month's numbers changed to match the payslip: the gross, any contribution line (by its name, e.g. "CIT"), and
 * the tax. Null or missing means "as worked out from the profile". The profile itself is not changed.
 */
data class SalaryEdits(val gross: Long? = null, val lines: Map<String, Long> = emptyMap(), val tds: Long? = null)

/** What recording a month's salary posts. */
data class SalaryPreview(
    /** Income recorded: the gross, plus the employer's contributions when they come on top. */
    val income: Long,
    /** Contributions moved to the fund accounts. */
    val transfers: List<app.khutru.core.loan.SalaryLine>,
    val extra: Long,
    val tds: Long,
) {
    val takeHome: Long get() = income + extra - transfers.sumOf { it.amount } - tds
}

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
        if (p.gross <= 0) throw SalaryException(t("Enter the gross salary"))
        val rules = buildList {
            if (p.ssf) {
                val acc = p.ssfAccountId ?: if (preview) "" else throw SalaryException(t("Choose the SSF account"))
                add(DeductionRule("SSF (employee 11%)".replace("11", (p.ssfEmployeeBp / 100.0).fmt()), DeductionShare.EMPLOYEE, acc, percentOfBasicBp = p.ssfEmployeeBp))
                add(DeductionRule("SSF (employer 20%)".replace("20", (p.ssfEmployerBp / 100.0).fmt()), DeductionShare.EMPLOYER, acc, percentOfBasicBp = p.ssfEmployerBp))
            }
            if (p.citAmount > 0) add(DeductionRule("CIT", DeductionShare.EMPLOYEE, p.citAccountId ?: if (preview) "" else throw SalaryException(t("Choose the CIT account")), fixedAmount = p.citAmount))
        }
        val s = try {
            SalaryDeductions.split(p.gross, rules, if (p.basic > 0) p.basic else p.gross, EmployerShareMode.valueOf(p.employerMode))
        } catch (e: IllegalArgumentException) { throw SalaryException(e.message?.let { t(it) } ?: t("Deductions are larger than the salary")) }
        if (!p.autoTax && p.tds > s.netTakeHome) throw SalaryException(t("Tax is larger than the take-home pay"))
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
        // Bonuses count only once paid (recorded): until then the months are taxed on salary alone, as payslips are;
        // after one is recorded it is part of the year's income and the months after it are worked out with it.
        val bonusLeft = 0L
        // Months of this year before today that have no salary here: entered from payslips, or assumed like now.
        val earlier = (12 - monthsLeft - months).coerceAtLeast(0)
        val entered = p.priorFy == fy.label && p.priorIncome != null
        val earlierIncome = if (entered) p.priorIncome!! else earlier * s.totalIncome
        val earlierRetire = when {
            !entered -> earlier * perMonthRetire
            p.priorRetirement != null -> p.priorRetirement
            s.totalIncome > 0 -> p.priorIncome!! * perMonthRetire / s.totalIncome
            else -> 0L
        }
        val retireTotal = retirement + earlierRetire + monthsLeft * perMonthRetire
        val result = app.khutru.core.tax.NepalTax.compute(taxInput(p, income + earlierIncome + monthsLeft * s.totalIncome + extraThisMonth + bonusLeft, retireTotal), schedule)
        // Tax on a bonus paid now is withheld now; the rest of the year's tax is spread over the months left.
        val bonusShare = if (extraThisMonth > 0 && result.annualIncome > 0) {
            val without = app.khutru.core.tax.NepalTax.compute(taxInput(p, result.annualIncome - extraThisMonth, retireTotal), schedule).annualTax
            (result.annualTax - without).coerceAtLeast(0)
        } else 0L
        val earlierTds = if (entered) p.priorTds ?: 0 else (result.annualTax - bonusShare) * earlier / 12
        val regular = app.khutru.core.tax.NepalTax.monthlyWithholding(result.annualTax - bonusShare, withheld + earlierTds, monthsLeft)
        return TaxEstimate(schedule, months, earlier, entered, monthsLeft, income + earlierIncome, withheld + earlierTds, result, regular + bonusShare, bonusShare)
    }

    /** Everything in the profile that changes the tax, for a year's [income] and [retirement] contributions. */
    private fun taxInput(p: SalaryProfile, income: Long, retirement: Long) = app.khutru.core.tax.TaxInput(
        annualIncome = income, retirementContributions = retirement,
        lifeInsurancePremium = p.lifeInsurance, healthInsurancePremium = p.healthInsurance, houseInsurancePremium = p.houseInsurance,
        ssfContributor = p.ssf, female = p.female, remoteArea = p.remoteArea?.firstOrNull(), donations = p.donations,
        medicalExpenses = p.medicalExpenses, married = p.married,
    )

    /**
     * A bonus paid on its own day (Dashain bonus, incentive): income into [accountId] and the tax on it withheld at
     * once, as employers do. [tax] overrides the worked-out amount (e.g. from the payslip). Returns the tax recorded.
     */
    suspend fun recordBonus(p: SalaryProfile, date: LocalDate, amount: Long, accountId: String, title: String = "Bonus", tax: Long? = null): Long {
        require(amount > 0)
        val tds = tax ?: if (p.autoTax) estimate(p, date, amount)?.bonusTax ?: 0 else 0
        if (tds > amount) throw SalaryException(t("Tax is larger than the bonus"))
        val ms = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val (_, bonusCat, taxCat) = salaryCategories()
        // "salary:bonus:…" so the year's tax counts it as income and its TDS as withheld, but not as a month of salary.
        val ref = "salary:bonus:${newId()}"
        db.withTransaction {
            txns.save(TxnDraft(type = TxnType.INCOME, accountId = accountId, amount = amount, date = ms, title = title.ifBlank { "Bonus" },
                lines = listOf(LineDraft(bonusCat, amount)), source = TxnSource.RECURRING, sourceRef = ref))
            if (tds > 0) txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = accountId, amount = tds, date = ms, title = "Income tax on bonus (TDS)",
                lines = listOf(LineDraft(taxCat, tds)), source = TxnSource.RECURRING, sourceRef = "$ref:tds"))
        }
        if (p.expectedBonus > 0) save(p.copy(expectedBonus = (p.expectedBonus - amount).coerceAtLeast(0)))
        return tds
    }

    /** The tax a bonus of [amount] paid on [date] would have withheld (for the form, before recording). */
    suspend fun bonusTax(p: SalaryProfile, date: LocalDate, amount: Long): Long =
        if (amount <= 0 || !p.autoTax) 0 else estimate(p, date, amount)?.bonusTax ?: 0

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
    suspend fun preview(p: SalaryProfile, date: LocalDate, extra: Long = 0, edits: SalaryEdits = SalaryEdits()): SalaryPreview {
        val q = edits.gross?.let { g -> if (g <= 0) throw SalaryException(t("Enter the gross salary")) else p.copy(gross = g) } ?: p
        val s = split(q)
        val transfers = s.lines.filter { it.kind == SalaryLineKind.TRANSFER }.map { l ->
            edits.lines[l.name]?.let { v -> if (v < 0) throw SalaryException(t("{0} can't be negative", l.name)) else l.copy(amount = v) } ?: l
        }
        val onTop = EmployerShareMode.valueOf(q.employerMode) == EmployerShareMode.ON_TOP
        val income = q.gross + if (onTop) transfers.filter { it.share == DeductionShare.EMPLOYER }.sumOf { it.amount } else 0L
        val tds = edits.tds ?: taxFor(q, date, extra)
        if (tds < 0) throw SalaryException(t("Tax can't be negative"))
        return SalaryPreview(income, transfers, extra, tds)
    }

    suspend fun record(p: SalaryProfile, date: LocalDate, extra: Long = 0, edits: SalaryEdits = SalaryEdits()): Long {
        val pv = preview(p, date, extra, edits)
        if (pv.income + extra < pv.transfers.sumOf { it.amount }) throw SalaryException(t("Contributions are larger than the salary"))
        if (pv.takeHome < 0) throw SalaryException(t("Tax is larger than the take-home pay"))
        val tds = pv.tds
        val bank = p.bankAccountId ?: throw SalaryException(t("Choose the account the salary comes into"))
        val ms = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val (salaryCat, bonusCat, taxCat) = salaryCategories()
        val ref = refFor(date, p.payCalendar)
        db.withTransaction {
            txns.save(TxnDraft(type = TxnType.INCOME, accountId = bank, amount = pv.income, date = ms, title = "Salary",
                lines = listOf(LineDraft(salaryCat, pv.income)), source = TxnSource.RECURRING, sourceRef = ref))
            pv.transfers.filter { it.amount > 0 }.forEach { l ->
                txns.save(TxnDraft(type = TxnType.TRANSFER, accountId = bank, toAccountId = l.accountId, amount = l.amount, date = ms,
                    title = l.name, source = TxnSource.RECURRING, sourceRef = "$ref:${l.name}"))
            }
            if (extra > 0) txns.save(TxnDraft(type = TxnType.INCOME, accountId = bank, amount = extra, date = ms, title = "Bonus",
                lines = listOf(LineDraft(bonusCat, extra)), source = TxnSource.RECURRING, sourceRef = "$ref:bonus"))
            if (tds > 0) txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = bank, amount = tds, date = ms, title = "Income tax (TDS)",
                lines = listOf(LineDraft(taxCat, tds)), source = TxnSource.RECURRING, sourceRef = "$ref:tds"))
        }
        if (p.expectedBonus > 0 && extra > 0) save(p.copy(expectedBonus = (p.expectedBonus - extra).coerceAtLeast(0)))
        return tds
    }

    /**
     * Categories salary is posted to: Salary (top-level income), its Bonus child (else Salary) and Income tax (else
     * Taxes, where trees from before Income tax keep it).
     */
    private suspend fun salaryCategories(): Triple<String?, String?, String?> {
        val cats = db.categories().all()
        fun named(type: CategoryType, name: String) = cats.firstOrNull { it.type == type && it.name.equals(name, true) }
        val salary = cats.firstOrNull { it.type == CategoryType.INCOME && it.parentId == null && it.name.equals(DefaultCategories.SALARY, true) }?.id
        val bonus = salary?.let { s -> cats.firstOrNull { it.parentId == s && it.name.equals(DefaultCategories.BONUS, true) }?.id } ?: salary
        val tax = (named(CategoryType.EXPENSE, DefaultCategories.INCOME_TAX) ?: named(CategoryType.EXPENSE, DefaultCategories.TAXES))?.id
        return Triple(salary, bonus, tax)
    }

    private fun Double.fmt() = if (this % 1.0 == 0.0) toInt().toString() else toString()
}
