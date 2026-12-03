package app.khutru.core.loan

import java.math.BigDecimal

enum class DeductionShare { EMPLOYEE, EMPLOYER }

/** Exactly one of [percentOfBasicBp] (basis points of basic salary, 1000 = 10%) or [fixedAmount] (minor units). */
data class DeductionRule(
    val name: String,
    val share: DeductionShare,
    val targetAccountId: String,
    val percentOfBasicBp: Int? = null,
    val fixedAmount: Long? = null,
) {
    init {
        require((percentOfBasicBp == null) != (fixedAmount == null)) { "give exactly one of percentOfBasicBp or fixedAmount" }
        require((percentOfBasicBp ?: 0) >= 0 && (fixedAmount ?: 0L) >= 0) { "deduction must not be negative" }
    }
}

enum class SalaryLineKind { INCOME, TRANSFER, TAKE_HOME }

/**
 * How the employer's contribution (e.g. SSF 20%) appears on the payslip.
 * INCLUDED_IN_GROSS: the gross already contains it, so it is taken out of the gross like the employee share.
 * ON_TOP: the employer pays it in addition to the gross; it is extra income that goes straight to the fund.
 */
enum class EmployerShareMode { INCLUDED_IN_GROSS, ON_TOP }

data class SalaryLine(
    val kind: SalaryLineKind,
    val name: String,
    val amount: Long,
    /** Retirement account id for TRANSFER lines, else null. */
    val accountId: String? = null,
    val share: DeductionShare? = null,
)

/**
 * Invariant: totalIncome == totalDeductions + netTakeHome.
 * totalIncome == gross for INCLUDED_IN_GROSS; gross + employer contributions for ON_TOP.
 */
data class SalarySplit(
    val gross: Long,
    val totalIncome: Long,
    val lines: List<SalaryLine>,
    val totalDeductions: Long,
    val netTakeHome: Long,
)

object SalaryDeductions {
    /**
     * Splits a salary into: one INCOME line, one TRANSFER line per rule (into the locked retirement
     * accounts), and a TAKE_HOME line for what reaches the bank account.
     * Percent rules apply to [basic] (default: gross), rounded half-even to minor units.
     * With [EmployerShareMode.ON_TOP] the employer lines are added to income instead of reducing take-home.
     */
    fun split(
        gross: Long,
        rules: List<DeductionRule>,
        basic: Long = gross,
        employerMode: EmployerShareMode = EmployerShareMode.INCLUDED_IN_GROSS,
    ): SalarySplit {
        require(gross > 0 && basic > 0) { "gross and basic must be positive" }
        val transfers = rules.map { rule ->
            val amount = rule.fixedAmount
                ?: BigDecimal(basic).multiply(BigDecimal(rule.percentOfBasicBp!!)).divide(BigDecimal(10000), MC).toMinor()
            SalaryLine(SalaryLineKind.TRANSFER, rule.name, amount, rule.targetAccountId, rule.share)
        }
        val total = transfers.sumOf { it.amount }
        val employerOnTop = if (employerMode == EmployerShareMode.ON_TOP)
            transfers.filter { it.share == DeductionShare.EMPLOYER }.sumOf { it.amount } else 0L
        val income = gross + employerOnTop
        require(total <= income) { "deductions ($total) exceed income ($income)" }
        val net = income - total
        val incomeName = if (employerOnTop > 0) "Gross salary + employer contribution" else "Gross salary"
        val lines = listOf(SalaryLine(SalaryLineKind.INCOME, incomeName, income)) +
            transfers + SalaryLine(SalaryLineKind.TAKE_HOME, "Net take-home", net)
        return SalarySplit(gross, income, lines, total, net)
    }
}
