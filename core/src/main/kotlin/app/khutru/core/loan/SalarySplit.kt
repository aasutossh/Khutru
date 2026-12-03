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

data class SalaryLine(
    val kind: SalaryLineKind,
    val name: String,
    val amount: Long,
    /** Retirement account id for TRANSFER lines, else null. */
    val accountId: String? = null,
    val share: DeductionShare? = null,
)

/** Invariant: gross == totalDeductions + netTakeHome. */
data class SalarySplit(
    val gross: Long,
    val lines: List<SalaryLine>,
    val totalDeductions: Long,
    val netTakeHome: Long,
)

object SalaryDeductions {
    /**
     * Splits [gross] into: one INCOME line (gross), one TRANSFER line per rule (employee and employer
     * shares both move money from the gross into the locked accounts), and a TAKE_HOME line for the
     * remainder. Percent rules apply to [basic] (default: gross), rounded half-even to minor units.
     */
    fun split(gross: Long, rules: List<DeductionRule>, basic: Long = gross): SalarySplit {
        require(gross > 0 && basic > 0) { "gross and basic must be positive" }
        val transfers = rules.map { rule ->
            val amount = rule.fixedAmount
                ?: BigDecimal(basic).multiply(BigDecimal(rule.percentOfBasicBp!!)).divide(BigDecimal(10000), MC).toMinor()
            SalaryLine(SalaryLineKind.TRANSFER, rule.name, amount, rule.targetAccountId, rule.share)
        }
        val total = transfers.sumOf { it.amount }
        require(total <= gross) { "deductions ($total) exceed gross ($gross)" }
        val net = gross - total
        val lines = listOf(SalaryLine(SalaryLineKind.INCOME, "Gross salary", gross)) +
            transfers + SalaryLine(SalaryLineKind.TAKE_HOME, "Net take-home", net)
        return SalarySplit(gross, lines, total, net)
    }
}
