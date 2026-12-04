package app.khutru.ui.settings

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role

import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.loan.EmployerShareMode
import app.khutru.core.loan.SalaryLineKind
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.SalaryException
import app.khutru.data.SalaryProfile
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KStepper
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.txn.AccountChips
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.debounce

class SalaryViewModel(private val c: AppContainer) : ViewModel() {
    val profile = MutableStateFlow<SalaryProfile?>(null)
    val currency = c.settings.display.map { it.homeCurrency }.stateIn(viewModelScope, SharingStarted.Eagerly, "NPR")
    val accounts = c.accounts.accounts.map { l -> l.filter { !it.archived && it.kind == AccountKind.NORMAL } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val message = MutableStateFlow<String?>(null)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
    val estimate = profile.filterNotNull().debounce(250).mapLatest { c.salary.estimate(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The step-by-step setup's draft, saved only on Finish; null when the normal screen shows. */
    val draft = MutableStateFlow<SalaryProfile?>(null)

    init {
        viewModelScope.launch {
            val p = c.salary.profile.first()
            profile.value = p
            if (p.gross == 0L) draft.value = p // nothing set up yet: guide through it
        }
    }

    fun startGuide() { draft.value = profile.value }
    fun editDraft(f: (SalaryProfile) -> SalaryProfile) { draft.value = draft.value?.let(f) }
    fun cancelGuide() { draft.value = null }
    fun finishGuide() {
        val d = draft.value ?: return
        draft.value = null
        update { d }
    }
    suspend fun estimateFor(p: SalaryProfile) = runCatching { c.salary.estimate(p) }.getOrNull()

    /** A new account for the guide: a bank account ([fund] null) or a locked SSF / CIT fund. */
    fun createAccount(fund: Boolean?, name: String, onCreated: (String) -> Unit) = viewModelScope.launch {
        val id = if (fund != null) c.salary.createFundAccount(name.ifBlank { if (fund) "SSF" else "CIT" }, currency.value)
        else c.accounts.save(app.khutru.data.db.AccountEntity(
            id = app.khutru.data.newId(), ownerId = "", name = name.ifBlank { "Bank" }, subtype = AccountSubtype.BANK, currency = currency.value,
            createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
        )).id
        onCreated(id)
    }

    fun update(f: (SalaryProfile) -> SalaryProfile) {
        val p = profile.value ?: return
        profile.value = f(p); message.value = null
        viewModelScope.launch { c.salary.save(profile.value!!) }
    }

    fun split(p: SalaryProfile) = runCatching { c.salary.split(p, preview = true) }
    fun missing(p: SalaryProfile): String? = runCatching { c.salary.split(p) }.exceptionOrNull()?.message

    fun createFund(ssf: Boolean, name: String) = viewModelScope.launch {
        val id = c.salary.createFundAccount(name.ifBlank { if (ssf) "SSF" else "CIT" }, currency.value)
        update { if (ssf) it.copy(ssfAccountId = id) else it.copy(citAccountId = id) }
    }

    suspend fun alreadyRecorded(date: LocalDate) = c.salary.alreadyRecorded(date, profile.value?.payCalendar ?: "BS")
    suspend fun taxFor(date: LocalDate, extra: Long) = profile.value?.let { c.salary.taxFor(it, date, extra) } ?: 0

    suspend fun bonusTax(amount: Long) = profile.value?.let { c.salary.bonusTax(it, LocalDate.now(), amount) } ?: 0
    fun recordBonus(amount: Long, accountId: String, title: String, tax: Long?) = viewModelScope.launch {
        val p = profile.value ?: return@launch
        message.value = try {
            val t = c.salary.recordBonus(p, LocalDate.now(), amount, accountId, title, tax)
            profile.value = c.salary.profile.first()
            "Bonus recorded" + if (t > 0) " with tax withheld." else "."
        } catch (e: Exception) { e.message }
    }

    suspend fun preview(date: LocalDate, extra: Long, edits: app.khutru.data.SalaryEdits): Result<app.khutru.data.SalaryPreview> {
        val p = profile.value ?: return Result.failure(SalaryException("Set up your salary first"))
        return runCatching { c.salary.preview(p, date, extra, edits) }
    }

    fun record(date: LocalDate, extra: Long, edits: app.khutru.data.SalaryEdits = app.khutru.data.SalaryEdits()) = viewModelScope.launch {
        val p = profile.value ?: return@launch
        message.value = try { c.salary.record(p, date, extra, edits); profile.value = c.salary.profile.first(); "Salary recorded." } catch (e: SalaryException) { e.message }
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { SalaryViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SalaryScreen(onBack: () -> Unit, open: String? = null, vm: SalaryViewModel = viewModel(factory = SalaryViewModel.Factory)) {
    val p = vm.profile.collectAsStateWithLifecycle().value
    val code by vm.currency.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val est by vm.estimate.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val ccy = Currencies.find(code) ?: Currencies.NPR
    var pick by remember { mutableStateOf(false) }
    var recordFor by remember { mutableStateOf<LocalDate?>(null) }
    var newFund by remember { mutableStateOf<Boolean?>(null) } // true = SSF, false = CIT
    var bonusOpen by remember { mutableStateOf(false) }
    // Came from "Salary" / "Bonus" on the Income tab: open that dialog once the salary setup is loaded (if there is one).
    var opened by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(p != null) {
        if (p == null || opened || open == null) return@LaunchedEffect
        opened = true
        if (p.gross > 0 && p.bankAccountId != null) when (open) { "record" -> recordFor = LocalDate.now(); "bonus" -> bonusOpen = true }
    }
    val draft by vm.draft.collectAsStateWithLifecycle()
    draft?.let { dp ->
        // First time (nothing saved yet) the arrow leaves the screen; when setting up again it returns to the full screen.
        SalaryGuide(vm, dp, code, accounts, ccy, onClose = { if ((p?.gross ?: 0L) == 0L) onBack() else vm.cancelGuide() })
        return
    }

    val canRecord = p != null && p.gross > 0 && vm.split(p).isSuccess && vm.missing(p) == null && p.bankAccountId != null
    KPage(
        title = "Salary & tax", onBack = onBack,
        subtitle = "Record payday in one tap: funds and tax split out for you",
        bottomBar = {
            if (p != null && p.gross > 0) KBottomAction("Record salary", enabled = canRecord, onClick = { pick = true },
                secondary = "Bonus" to { bonusOpen = true })
        },
    ) {
        if (p == null) return@KPage
        val funds = accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }
        val fy = est?.schedule?.fiscalYear
        msg?.let { m -> item(key = "msg") { KCard { Text(m, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) } } }

        if (p.gross > 0) item(key = "split") { SplitCard(vm, p, if (p.autoTax) est?.thisMonth ?: 0 else p.tds, ccy) }

        // Required: what you earn, where it lands, and when.
        item(key = "salary") {
            KCard {
                KCardTitle("Your salary", if (p.gross > 0) null else "Start here: three things and you're set")
                MoneyField("Gross monthly salary ($code)", p.gross, ccy) { v -> vm.update { it.copy(gross = v) } }
                Text("Comes into", style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }, p.bankAccountId) { id -> vm.update { it.copy(bankAccountId = id) } }
                PayDayPicker(p) { f -> vm.update(f) }
            }
        }

        item(key = "funds") {
            val set = p.ssf || p.citAmount > 0 || p.basic > 0
            KMoreOptions("SSF & CIT", summary = listOfNotNull(
                "SSF".takeIf { p.ssf }, "CIT ${d.money(p.citAmount, ccy)} a month".takeIf { p.citAmount > 0 },
                "Basic ${d.money(p.basic, ccy)}".takeIf { p.basic > 0 },
            ).joinToString(" · ").ifEmpty { "Not used" }, initiallyOpen = set) {
                KToggleRow("Social Security Fund (SSF)", p.ssf, { on -> vm.update { it.copy(ssf = on) } },
                    subtitle = "You 11% + employer 20% of basic salary")
                if (p.ssf) {
                    MoneyField("Basic salary (blank = gross)", p.basic, ccy) { v -> vm.update { it.copy(basic = v) } }
                    Text("Employer's 20%", style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf(EmployerShareMode.ON_TOP.name to "Paid on top", EmployerShareMode.INCLUDED_IN_GROSS.name to "Included in my gross"),
                        p.employerMode, { m -> vm.update { it.copy(employerMode = m) } })
                    FundPicker("SSF account", p.ssfAccountId, funds, { id -> vm.update { it.copy(ssfAccountId = id) } }) { newFund = true }
                }
                KDivider()
                MoneyField("CIT per month (0 = none)", p.citAmount, ccy) { v -> vm.update { it.copy(citAmount = v) } }
                if (p.citAmount > 0) FundPicker("CIT account", p.citAccountId, funds, { id -> vm.update { it.copy(citAccountId = id) } }) { newFund = false }
                if (!p.ssf && p.basic > 0) MoneyField("Basic salary (blank = gross)", p.basic, ccy) { v -> vm.update { it.copy(basic = v) } }
            }
        }

        item(key = "tax") {
            KMoreOptions("Income tax", summary = if (p.autoTax) "Worked out for me" + (est?.let { " · ${d.money(it.result.annualTax, ccy)} this year" } ?: "")
                else "Fixed: ${d.money(p.tds, ccy)} a month", initiallyOpen = !p.autoTax) {
                KToggleRow("Work out tax (TDS) for me", p.autoTax, { on -> vm.update { it.copy(autoTax = on) } },
                    subtitle = "Nepal slabs for FY ${fy ?: "2083/84"}, re-worked every month")
                if (!p.autoTax) MoneyField("Income tax withheld (TDS) per month", p.tds, ccy) { v -> vm.update { it.copy(tds = v) } }
            }
        }

        if (p.autoTax) {
            item(key = "savings") {
                val insurance = p.lifeInsurance + p.healthInsurance + p.houseInsurance
                val summary = listOfNotNull(
                    "Women's rebate".takeIf { p.female }, "Married".takeIf { p.married && est?.schedule?.marriedBands != null },
                    "Insurance ${d.money(insurance, ccy)}".takeIf { insurance > 0 }, "Donations".takeIf { p.donations > 0 },
                    "Medical".takeIf { p.medicalExpenses > 0 }, p.remoteArea?.let { "Remote area $it" },
                )
                KMoreOptions("Tax savings", summary = summary.joinToString(" · ").ifEmpty { "Insurance, donations, rebates" }, initiallyOpen = summary.isNotEmpty()) {
                    Text("Amounts for this fiscal year. The tax updates as you type.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KToggleRow("Woman with salary income only", p.female, { on -> vm.update { it.copy(female = on) } }, subtitle = "10% tax rebate")
                    if (est?.schedule?.marriedBands != null) KToggleRow("Married (couple slabs)", p.married, { on -> vm.update { it.copy(married = on) } },
                        subtitle = "FY $fy taxes couples on separate slabs")
                    MoneyField("Life insurance a year (max 40,000)", p.lifeInsurance, ccy) { v -> vm.update { it.copy(lifeInsurance = v) } }
                    MoneyField("Health insurance a year (max 20,000)", p.healthInsurance, ccy) { v -> vm.update { it.copy(healthInsurance = v) } }
                    MoneyField("Own house insurance (max 5,000)", p.houseInsurance, ccy) { v -> vm.update { it.copy(houseInsurance = v) } }
                    MoneyField("Donations (max 5% or 1 lakh)", p.donations, ccy, hint = "Only to approved (tax-exempt) organisations") { v -> vm.update { it.copy(donations = v) } }
                    MoneyField("Medical bills (15% off tax, max 750)", p.medicalExpenses, ccy) { v -> vm.update { it.copy(medicalExpenses = v) } }
                    Text("Remote area workplace", style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf<Pair<String?, String>>(null to "No") +
                        listOf("A" to "50k", "B" to "40k", "C" to "30k", "D" to "20k", "E" to "10k").map { (c, amt) -> c to "$c · $amt" },
                        p.remoteArea, { c -> vm.update { it.copy(remoteArea = c) } })
                }
            }
            item(key = "earlier") {
                val earlier = (est?.monthsEarlier ?: 0) > 0 && fy != null
                val priorSet = fy != null && p.priorFy == fy && (p.priorIncome != null || (p.priorTds ?: 0) > 0)
                val summary = listOfNotNull(
                    "Bonus expected ${d.money(p.expectedBonus, ccy)}".takeIf { p.expectedBonus > 0 },
                    "Earlier payslips entered".takeIf { priorSet },
                )
                KMoreOptions("Bonuses & earlier this year", summary = summary.joinToString(" · ").ifEmpty { "Expected bonus, payslips before Khutru" },
                    initiallyOpen = summary.isNotEmpty()) {
                    MoneyField("Bonuses still expected this fiscal year", p.expectedBonus, ccy,
                        hint = "Spreads their tax over the year. Record each one with Bonus when paid.") { v -> vm.update { it.copy(expectedBonus = v) } }
                    if (earlier) {
                        Text("Started mid-year? Enter this year's figures before Khutru from your last payslip (blank = assume same salary).",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoneyField("Salary received earlier this year", if (p.priorFy == fy) p.priorIncome ?: 0 else 0, ccy) { v ->
                            vm.update { it.copy(priorFy = fy, priorIncome = v.takeIf { x -> x > 0 }) } }
                        MoneyField("Tax (TDS) deducted earlier this year", if (p.priorFy == fy) p.priorTds ?: 0 else 0, ccy) { v ->
                            vm.update { it.copy(priorFy = fy, priorTds = v) } }
                    }
                }
            }
            est?.let { e -> item(key = "taxcard") { TaxCard(e, ccy) } }
        }
        item(key = "guide") { KCard { KNavRow("Set up again step by step", "Salary, account, pay day, funds and tax", onClick = vm::startGuide) } }
    }
    if (pick) KDatePickerDialog(LocalDate.now(), onDismiss = { pick = false }) { date -> pick = false; recordFor = date }
    recordFor?.let { date -> RecordSalaryDialog(vm, date, ccy, onDismiss = { recordFor = null }) }
    if (bonusOpen) BonusDialog(vm, p?.bankAccountId, accounts, ccy, onDismiss = { bonusOpen = false })
    newFund?.let { ssf -> NewFundDialog(if (ssf) "SSF" else "CIT", onDismiss = { newFund = null }) { name -> vm.createFund(ssf, name); newFund = null } }
}

/** First-time salary setup, one question per step; the draft [p] is saved on Finish. */
@Composable
private fun SalaryGuide(vm: SalaryViewModel, p: SalaryProfile, code: String, accounts: List<app.khutru.data.db.AccountEntity>,
                        ccy: app.khutru.core.money.Currency, onClose: () -> Unit) {
    var step by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    var creating by remember { mutableStateOf<String?>(null) } // "bank", "SSF" or "CIT"
    val update: ((SalaryProfile) -> SalaryProfile) -> Unit = vm::editDraft
    // The tax estimate is only needed from the tax step on.
    val est by androidx.compose.runtime.produceState<app.khutru.data.TaxEstimate?>(null, p, step >= 5) {
        value = if (step >= 5) vm.estimateFor(p) else null
    }
    val funds = accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }
    val steps = listOf("Salary", "Account", "Pay day", "SSF", "CIT", "Tax", "Summary")
    val why = when (step) {
        0 -> "Your gross pay before tax and fund cuts, as on your payslip. Everything else is worked out from it."
        1 -> "Where your take-home pay lands, so payday adds it to the right balance."
        2 -> "From this day, Home asks whether the salary came, so you can record it in one tap."
        3 -> "Social Security Fund: you pay 11% and your employer 20% of basic salary into a locked account."
        4 -> "Citizen Investment Trust: a fixed monthly saving that also lowers your tax. Skip if you don't have one."
        5 -> "Khutru can work out the monthly tax (TDS) from Nepal's slabs, or use the fixed amount on your payslip."
        else -> "This is how each month's salary will be split. You can change any of it later."
    }
    val ok = when (step) {
        0 -> p.gross > 0
        1 -> p.bankAccountId != null
        3 -> !p.ssf || p.ssfAccountId != null
        4 -> p.citAmount == 0L || p.citAccountId != null
        6 -> vm.split(p).isSuccess && vm.missing(p) == null
        else -> true
    }
    KStepper(
        title = "Set up salary", steps = steps, current = step, why = why,
        onNext = { if (step == steps.lastIndex) vm.finishGuide() else step++ },
        onBack = if (step == 0) null else ({ step-- }),
        onClose = onClose, nextEnabled = ok,
        onSkip = if (step == 4) ({ update { it.copy(citAmount = 0, citAccountId = null) }; step++ }) else null,
        actions = { TextButton(onClick = vm::cancelGuide) { Text("All fields") } },
    ) {
        if (step == 6) item(key = "split") { SplitCard(vm, p, if (p.autoTax) est?.thisMonth ?: 0 else p.tds, ccy) }
        else item(key = "step$step") {
            KCard {
                when (step) {
                    0 -> MoneyField("Gross monthly salary ($code)", p.gross, ccy) { v -> update { it.copy(gross = v) } }
                    1 -> {
                        val banks = accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }
                        if (banks.isNotEmpty()) AccountChips(banks, p.bankAccountId) { id -> update { it.copy(bankAccountId = id) } }
                        AssistChip(onClick = { creating = "bank" }, label = { Text("+ New bank account") })
                    }
                    2 -> PayDayPicker(p, update)
                    3 -> {
                        KChoiceChips(listOf(false to "No", true to "Yes, SSF is cut"), p.ssf, { on -> update { it.copy(ssf = on) } })
                        if (p.ssf) {
                            FundPicker("SSF account", p.ssfAccountId, funds, { id -> update { it.copy(ssfAccountId = id) } }) { creating = "SSF" }
                            MoneyField("Basic salary (blank = gross)", p.basic, ccy, hint = "SSF is worked out on the basic salary") { v -> update { it.copy(basic = v) } }
                        }
                    }
                    4 -> {
                        MoneyField("CIT per month (0 = none)", p.citAmount, ccy) { v -> update { it.copy(citAmount = v) } }
                        if (p.citAmount > 0) FundPicker("CIT account", p.citAccountId, funds, { id -> update { it.copy(citAccountId = id) } }) { creating = "CIT" }
                    }
                    else -> {
                        KChoiceChips(listOf(true to "Work it out for me", false to "Fixed amount"), p.autoTax, { on -> update { it.copy(autoTax = on) } })
                        if (!p.autoTax) MoneyField("Income tax withheld (TDS) per month", p.tds, ccy) { v -> update { it.copy(tds = v) } }
                        else {
                            KToggleRow("Woman with salary income only", p.female, { on -> update { it.copy(female = on) } }, subtitle = "10% tax rebate")
                            if (est?.schedule?.marriedBands != null) KToggleRow("Married (couple slabs)", p.married, { on -> update { it.copy(married = on) } },
                                subtitle = "This year taxes couples on separate slabs")
                        }
                    }
                }
            }
        }
    }
    creating?.let { kind ->
        val bank = kind == "bank"
        NewFundDialog(if (bank) "Bank" else kind, title = if (bank) "New bank account" else "New $kind account",
            note = if (bank) "Where your salary is paid. Add its details later under Accounts."
                else "A locked retirement account: counts in net worth, not in spendable money.",
            onDismiss = { creating = null }) { name ->
            vm.createAccount(if (bank) null else kind == "SSF", name) { id ->
                update { when (kind) { "bank" -> it.copy(bankAccountId = id); "SSF" -> it.copy(ssfAccountId = id); else -> it.copy(citAccountId = id) } }
            }
            creating = null
        }
    }
}

/** An amount field in [ccy]; blank means 0. Keeps what was typed while it does not parse yet. */
@Composable
private fun MoneyField(label: String, value: Long, ccy: app.khutru.core.money.Currency, hint: String? = null, onChange: (Long) -> Unit) {
    var text by remember(label) { mutableStateOf(if (value > 0) value.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else "") }
    KField(text, { t -> text = t; onChange(if (t.isBlank()) 0 else MoneyParser.parse(t, ccy) ?: return@KField) }, label, hint = hint, number = true)
}

/** This month's payslip at a glance: gross, fund transfers, tax and what reaches the bank. */
@Composable
private fun SplitCard(vm: SalaryViewModel, p: SalaryProfile, tax: Long, ccy: app.khutru.core.money.Currency) {
    val d = LocalDisplay.current
    KCard {
        KCardTitle("This month")
        vm.split(p).onSuccess { s ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                s.lines.filter { it.kind != SalaryLineKind.TAKE_HOME }.forEach { l ->
                    Row {
                        Text((if (l.kind == SalaryLineKind.TRANSFER) "  → " else "") + l.name, Modifier.weight(1f),
                            fontWeight = if (l.kind == SalaryLineKind.TRANSFER) FontWeight.Normal else FontWeight.SemiBold)
                        Text(d.money(if (l.kind == SalaryLineKind.TRANSFER) -l.amount else l.amount, ccy))
                    }
                }
                if (tax > 0) Row { Text("  Income tax (TDS)", Modifier.weight(1f)); Text(d.money(-tax, ccy)) }
                KDivider()
                Row {
                    Text("Take-home", Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(d.money(s.netTakeHome - tax, ccy), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
            vm.missing(p)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Text("Fund contributions go to locked accounts and count in net worth.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }.onFailure { Text(it.message ?: "Incomplete", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun TaxCard(e: app.khutru.data.TaxEstimate, ccy: app.khutru.core.money.Currency) {
    val d = LocalDisplay.current
    val r = e.result
    KCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Tax for FY ${e.schedule.fiscalYear}", style = MaterialTheme.typography.titleMedium)
            @Composable fun line(label: String, v: Long, bold: Boolean = false) = Row {
                Text(label, Modifier.weight(1f), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
                Text(d.money(v, ccy), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
            }
            line("Year's income", r.annualIncome)
            Text(listOfNotNull(
                e.monthsEarlier.takeIf { it > 0 }?.let { "$it earlier month${if (it == 1) "" else "s"} " + if (e.earlierEntered) "(from your payslips)" else "(assumed same salary)" },
                e.monthsReceived.takeIf { it > 0 }?.let { "$it recorded here" },
                "${e.monthsLeft} to come",
            ).joinToString(" + "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.retirementDeduction > 0) line("  − SSF / CIT (max 5 lakh or ⅓)", -r.retirementDeduction)
            if (r.insuranceDeduction > 0) line("  − Insurance", -r.insuranceDeduction)
            if (r.remoteDeduction > 0) line("  − Remote area", -r.remoteDeduction)
            if (r.donationDeduction > 0) line("  − Donations", -r.donationDeduction)
            line("Taxable income", r.taxableIncome, bold = true)
            r.bands.forEach { b ->
                val pct = b.band.bp / 100.0
                val pctText = if (pct % 1.0 == 0.0) pct.toInt().toString() else pct.toString()
                line("  $pctText% on ${d.money(b.taxable, ccy, compact = true)}" + (if (b.tax == 0L && b.taxable > 0) " (SSF: waived)" else ""), b.tax)
            }
            if (r.rebate > 0) line("  − Women's rebate", -r.rebate)
            if (r.medicalCredit > 0) line("  − Medical tax credit", -r.medicalCredit)
            line("Tax for the year", r.annualTax, bold = true)
            if (e.withheldSoFar > 0) line("Already withheld", -e.withheldSoFar)
            line("This month's TDS", e.thisMonth, bold = true)
            Text("Estimate from the Finance Act ${e.schedule.fiscalYear.take(4)} slabs; your payslip may differ slightly (allowances, rounding).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecordSalaryDialog(vm: SalaryViewModel, date: LocalDate, ccy: app.khutru.core.money.Currency, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    fun parse(t: String): Long? = if (t.isBlank()) 0L else MoneyParser.parse(t, ccy)
    fun plain(v: Long) = v.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
    // Every number starts as worked out from the profile; whatever is typed here is used for this month only.
    var grossText by remember { mutableStateOf<String?>(null) }
    val lineTexts = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var taxText by remember { mutableStateOf<String?>(null) }
    var extraText by remember { mutableStateOf("") }
    val extra = parse(extraText) ?: 0L
    val edits = app.khutru.data.SalaryEdits(
        gross = grossText?.let(::parse),
        lines = lineTexts.mapNotNull { (k, v) -> parse(v)?.let { k to it } }.toMap(),
        tds = taxText?.let(::parse),
    )
    var preview by remember { mutableStateOf<Result<app.khutru.data.SalaryPreview>?>(null) }
    var dup by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(edits, extra) { preview = vm.preview(date, extra, edits) }
    androidx.compose.runtime.LaunchedEffect(Unit) { dup = vm.alreadyRecorded(date) }
    val pv = preview?.getOrNull()
    @Composable
    fun Field(label: String, text: String, onChange: (String) -> Unit) = OutlinedTextField(text, onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = parse(text) == null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record salary for " + d.date(date)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Change any number to match this month's payslip. Your salary setup stays as it is.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Field("Gross salary", grossText ?: vm.profile.value?.gross?.let(::plain).orEmpty()) { grossText = it }
                pv?.transfers?.forEach { l ->
                    Field(l.name, lineTexts[l.name] ?: plain(l.amount)) { lineTexts[l.name] = it }
                }
                Field("Bonus / arrears with it", extraText) { extraText = it }
                Field("Income tax (TDS)", taxText ?: pv?.tds?.let(::plain).orEmpty()) { taxText = it }
                if (taxText == null) Text("Worked out from your salary and the tax slabs.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider()
                when {
                    pv != null -> Row { Text("Take-home", Modifier.weight(1f), fontWeight = FontWeight.Bold); Text(d.money(pv.takeHome, ccy), fontWeight = FontWeight.Bold) }
                    preview?.isFailure == true -> Text(preview?.exceptionOrNull()?.message ?: "Check the numbers", color = MaterialTheme.colorScheme.error)
                }
                if (pv != null && pv.takeHome < 0) Text("Tax and contributions are more than the salary.", color = MaterialTheme.colorScheme.error)
                if (dup) Text("This month already has a salary. Recording again adds another.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = pv != null && pv.takeHome >= 0, onClick = { vm.record(date, extra, edits); onDismiss() }) {
                Text(if (dup) "Record again" else "Record")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NewFundDialog(
    kind: String,
    title: String = "New $kind account",
    note: String = "A locked retirement account: counts in net worth, not in spendable money.",
    onDismiss: () -> Unit, onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf(kind) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FundPicker(label: String, selected: String?, funds: List<app.khutru.data.db.AccountEntity>, onPick: (String) -> Unit, onCreate: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    if (funds.isNotEmpty()) AccountChips(funds, selected, onPick)
    AssistChip(onClick = onCreate, label = { Text("+ New $label") })
    if (selected == null) Text("Choose or create the $label", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** When the salary comes: a day of each Nepali or English month, or the month's last day. */
@Composable
private fun PayDayPicker(p: SalaryProfile, update: ((SalaryProfile) -> SalaryProfile) -> Unit) {
    Text("Pay day", style = MaterialTheme.typography.labelLarge)
    KChoiceChips(listOf("BS" to "Nepali month", "AD" to "English month"), p.payCalendar, { k -> update { it.copy(payCalendar = k) } })
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var dayText by remember(p.payDay) { mutableStateOf(if (p.payDay > 0) p.payDay.toString() else "") }
        OutlinedTextField(dayText, { t ->
            dayText = t.filter(Char::isDigit).take(2)
            dayText.toIntOrNull()?.takeIf { it in 1..32 }?.let { v -> update { it.copy(payDay = v) } }
        }, label = { Text("Day") }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        androidx.compose.material3.FilterChip(p.payDay == 0, { update { it.copy(payDay = if (it.payDay == 0) 1 else 0) } }, label = { Text("Last day") })
    }
    Text(
        (if (p.payDay == 0) "Last day" else "Day ${p.payDay}") + " of each " + (if (p.payCalendar == "AD") "English" else "Nepali") +
            " month. From then, Home asks whether it came; one salary per " + (if (p.payCalendar == "AD") "English" else "Nepali") + " month.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A bonus paid on its own day: amount, account and the tax withheld on it (worked out, editable to match the payslip). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BonusDialog(vm: SalaryViewModel, defaultAccount: String?, accounts: List<app.khutru.data.db.AccountEntity>,
                        ccy: app.khutru.core.money.Currency, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    var amountText by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("Dashain bonus") }
    var account by remember { mutableStateOf(defaultAccount ?: accounts.firstOrNull()?.id) }
    var taxText by remember { mutableStateOf<String?>(null) } // null = use the worked-out tax
    val amount = app.khutru.core.money.MoneyParser.parse(amountText, ccy) ?: 0
    val worked by androidx.compose.runtime.produceState(0L, amount) { value = vm.bonusTax(amount) }
    val tax = taxText?.let { app.khutru.core.money.MoneyParser.parse(it, ccy) } ?: worked
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record a bonus") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("What") }, singleLine = true)
                OutlinedTextField(amountText, { amountText = it; taxText = null }, label = { Text("Bonus amount (before tax)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                Text("Paid into", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { a -> FilterChip(account == a.id, { account = a.id }, label = { Text(a.name) }) }
                }
                OutlinedTextField(taxText ?: if (worked > 0) worked.toMajorUnitsPlain(ccy) else "", { taxText = it },
                    label = { Text("Tax withheld on it") }, singleLine = true,
                    supportingText = { Text("Worked out from your slabs: ${d.money(worked, ccy)}. Change it to match the payslip.") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                if (amount > 0) Text("You receive ${d.money(amount - tax, ccy)}", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            TextButton(enabled = amount > 0 && account != null && tax in 0..amount, onClick = {
                vm.recordBonus(amount, account!!, title, tax); onDismiss()
            }) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun Long.toMajorUnitsPlain(ccy: app.khutru.core.money.Currency): String =
    java.math.BigDecimal(this).movePointLeft(ccy.decimals).stripTrailingZeros().toPlainString()
