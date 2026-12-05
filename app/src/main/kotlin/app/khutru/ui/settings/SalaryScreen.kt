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
import app.khutru.ui.components.KPromptSheet
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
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

    /** The question of the step-by-step setup shown in front of the screen; null when none is. */
    val guide = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            val p = c.salary.profile.first()
            profile.value = p
            if (p.gross == 0L) guide.value = 0 // nothing set up yet: guide through it
        }
    }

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
    /** [onDone] gets null once recorded, or the error. */
    fun recordBonus(amount: Long, accountId: String, title: String, tax: Long?, onDone: (String?) -> Unit = {}) = viewModelScope.launch {
        val p = profile.value ?: return@launch
        var err: String? = null
        message.value = try {
            val withheld = c.salary.recordBonus(p, LocalDate.now(), amount, accountId, title, tax)
            profile.value = c.salary.profile.first()
            if (withheld > 0) t("Bonus recorded with tax withheld.") else t("Bonus recorded.")
        } catch (e: Exception) { err = e.message ?: t("Could not record the bonus"); e.message }
        onDone(err)
    }

    suspend fun preview(date: LocalDate, extra: Long, edits: app.khutru.data.SalaryEdits): Result<app.khutru.data.SalaryPreview> {
        val p = profile.value ?: return Result.failure(SalaryException(t("Set up your salary first")))
        return runCatching { c.salary.preview(p, date, extra, edits) }
    }

    /** [onDone] gets null once recorded, or the error. */
    fun record(date: LocalDate, extra: Long, edits: app.khutru.data.SalaryEdits = app.khutru.data.SalaryEdits(), onDone: (String?) -> Unit = {}) =
        viewModelScope.launch {
            val p = profile.value ?: return@launch
            var err: String? = null
            message.value = try { c.salary.record(p, date, extra, edits); profile.value = c.salary.profile.first(); t("Salary recorded.") }
            catch (e: SalaryException) { err = e.message ?: t("Could not record the salary"); e.message }
            onDone(err)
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
    val guide by vm.guide.collectAsStateWithLifecycle()

    val canRecord = p != null && p.gross > 0 && vm.split(p).isSuccess && vm.missing(p) == null && p.bankAccountId != null
    KPage(
        title = t("Salary & tax"), onBack = onBack,
        bottomBar = {
            if (p != null && p.gross > 0) KBottomAction(t("Record salary"), enabled = canRecord, onClick = { recordFor = LocalDate.now() },
                secondary = t("Bonus") to { bonusOpen = true })
        },
    ) {
        if (p == null) return@KPage
        val funds = accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }
        val fy = est?.schedule?.fiscalYear
        // The whole screen is one list item: answers from the setup prompt in front add and remove cards here, and an M3
        // Surface in a lazy item that changes while deactivated crashed Compose ("visitAncestors called on an unattached node").
        item(key = "form") { Column {
        msg?.let { m -> KCard { Text(t(m), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) } }

        if (p.gross > 0) SplitCard(vm, p, if (p.autoTax) est?.thisMonth ?: 0 else p.tds, ccy)

        // Required: what you earn, where it lands, and when.
        run {
            KCard {
                KCardTitle(t("Your salary"))
                MoneyField(t("Gross monthly salary ({0})", code), p.gross, ccy) { v -> vm.update { it.copy(gross = v) } }
                Text(t("Comes into"), style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }, p.bankAccountId) { id -> vm.update { it.copy(bankAccountId = id) } }
                PayDayPicker(p) { f -> vm.update(f) }
            }
        }

        run {
            val set = p.ssf || p.citAmount > 0 || p.basic > 0
            KMoreOptions(t("SSF & CIT"),summary = listOfNotNull(
                "SSF".takeIf { p.ssf }, t("CIT {0} a month", d.money(p.citAmount, ccy)).takeIf { p.citAmount > 0 },
                t("Basic {0}", d.money(p.basic, ccy)).takeIf { p.basic > 0 },
            ).joinToString(" · ").ifEmpty { t("Not used") }, initiallyOpen = set) {
                KToggleRow(t("Social Security Fund (SSF)"), p.ssf, { on -> vm.update { it.copy(ssf = on) } },
                    subtitle = t("You 11% + employer 20% of basic salary"))
                if (p.ssf) {
                    MoneyField(t("Basic salary (blank = gross)"), p.basic, ccy) { v -> vm.update { it.copy(basic = v) } }
                    Text(t("Employer's 20%"), style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf(EmployerShareMode.ON_TOP.name to t("Paid on top"), EmployerShareMode.INCLUDED_IN_GROSS.name to t("Included in my gross")),
                        p.employerMode, { m -> vm.update { it.copy(employerMode = m) } })
                    FundPicker(t("SSF account"), p.ssfAccountId, funds, { id -> vm.update { it.copy(ssfAccountId = id) } }) { newFund = true }
                }
                KDivider()
                MoneyField(t("CIT per month (0 = none)"), p.citAmount, ccy) { v -> vm.update { it.copy(citAmount = v) } }
                if (p.citAmount > 0) FundPicker(t("CIT account"), p.citAccountId, funds, { id -> vm.update { it.copy(citAccountId = id) } }) { newFund = false }
                if (!p.ssf && p.basic > 0) MoneyField(t("Basic salary (blank = gross)"), p.basic, ccy) { v -> vm.update { it.copy(basic = v) } }
            }
        }

        run {
            KMoreOptions(t("Income tax"), summary = if (p.autoTax) t("Worked out for me") + (est?.let { " · " + t("{0} this year", d.money(it.result.annualTax, ccy)) } ?: "")
                else t("Fixed: {0} a month", d.money(p.tds, ccy)), initiallyOpen = !p.autoTax) {
                KToggleRow(t("Work out tax (TDS) for me"), p.autoTax, { on -> vm.update { it.copy(autoTax = on) } },
                    subtitle = t("Nepal slabs for FY {0}, re-worked every month", fy ?: "2083/84"))
                if (!p.autoTax) MoneyField(t("Income tax withheld (TDS) per month"), p.tds, ccy) { v -> vm.update { it.copy(tds = v) } }
            }
        }

        if (p.autoTax) {
            run {
                val insurance = p.lifeInsurance + p.healthInsurance + p.houseInsurance
                val summary = listOfNotNull(
                    t("Women's rebate").takeIf { p.female }, t("Married").takeIf { p.married && est?.schedule?.marriedBands != null },
                    t("Insurance {0}", d.money(insurance, ccy)).takeIf { insurance > 0 }, t("Donations").takeIf { p.donations > 0 },
                    t("Medical").takeIf { p.medicalExpenses > 0 }, p.remoteArea?.let { t("Remote area {0}", it) },
                )
                KMoreOptions(t("Tax savings"), summary = summary.joinToString(" · ").ifEmpty { t("Insurance, donations, rebates") }, initiallyOpen = summary.isNotEmpty()) {
                    Text(t("Amounts for this fiscal year."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KToggleRow(t("Woman with salary income only"), p.female, { on -> vm.update { it.copy(female = on) } }, subtitle = t("10% tax rebate"))
                    if (est?.schedule?.marriedBands != null) KToggleRow(t("Married (couple slabs)"), p.married, { on -> vm.update { it.copy(married = on) } },
                        subtitle = t("FY {0} taxes couples on separate slabs", fy))
                    MoneyField(t("Life insurance a year (max 40,000)"), p.lifeInsurance, ccy) { v -> vm.update { it.copy(lifeInsurance = v) } }
                    MoneyField(t("Health insurance a year (max 20,000)"), p.healthInsurance, ccy) { v -> vm.update { it.copy(healthInsurance = v) } }
                    MoneyField(t("Own house insurance (max 5,000)"), p.houseInsurance, ccy) { v -> vm.update { it.copy(houseInsurance = v) } }
                    MoneyField(t("Donations (max 5% or 1 lakh)"), p.donations, ccy, hint = t("Only to approved (tax-exempt) organisations")) { v -> vm.update { it.copy(donations = v) } }
                    MoneyField(t("Medical bills (15% off tax, max 750)"), p.medicalExpenses, ccy) { v -> vm.update { it.copy(medicalExpenses = v) } }
                    Text(t("Remote area workplace"), style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf<Pair<String?, String>>(null to t("No")) +
                        listOf("A" to "50k", "B" to "40k", "C" to "30k", "D" to "20k", "E" to "10k").map { (c, amt) -> c to "$c · $amt" },
                        p.remoteArea, { c -> vm.update { it.copy(remoteArea = c) } })
                }
            }
            // Bonuses are not asked for ahead: tax is on salary alone until one is recorded with Bonus, then the
            // months after it are worked out with it. Only payslips from before Khutru are asked for here.
            val earlier = (est?.monthsEarlier ?: 0) > 0 && fy != null
            if (earlier) {
                val priorSet = p.priorFy == fy && (p.priorIncome != null || (p.priorTds ?: 0) > 0)
                KMoreOptions(t("Earlier this year"), summary = if (priorSet) t("Payslips before Khutru entered") else t("Payslips from before Khutru"),
                    initiallyOpen = priorSet) {
                    run {
                        Text(t("Started mid-year? Enter this year's figures from before Khutru (blank = same salary)."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoneyField(t("Salary received earlier this year"), if (p.priorFy == fy) p.priorIncome ?: 0 else 0, ccy) { v ->
                            vm.update { it.copy(priorFy = fy, priorIncome = v.takeIf { x -> x > 0 }) } }
                        MoneyField(t("Tax (TDS) deducted earlier this year"), if (p.priorFy == fy) p.priorTds ?: 0 else 0, ccy) { v ->
                            vm.update { it.copy(priorFy = fy, priorTds = v) } }
                    }
                }
            }
            est?.let { e -> TaxCard(e, ccy) }
        }
        KCard { KNavRow(t("Set up again step by step")) { vm.guide.value = 0 } }
        } }
    }
    if (p != null) guide?.let { step -> SalaryPrompt(vm, p, step, est, code, accounts, ccy) }
    recordFor?.let { date -> RecordSalarySheet(onDismiss = { recordFor = null }, onRecorded = { recordFor = null }, initialDate = date, vm = vm) }
    if (bonusOpen) RecordBonusSheet(onDismiss = { bonusOpen = false }, onRecorded = { bonusOpen = false }, vm = vm)
    newFund?.let { ssf -> NewFundDialog(if (ssf) "SSF" else "CIT", onDismiss = { newFund = null }) { name -> vm.createFund(ssf, name); newFund = null } }
}

/**
 * The salary setup, one question at a time in front of the Salary screen. Each answer is saved to the profile at once
 * (as the screen's own fields do), so closing the prompt early leaves the screen filled in with what was given.
 * Uses the screen's loaded profile, accounts and tax estimate: no queries of its own.
 */
@Composable
private fun SalaryPrompt(vm: SalaryViewModel, p: SalaryProfile, step: Int, est: app.khutru.data.TaxEstimate?, code: String,
                         accounts: List<app.khutru.data.db.AccountEntity>, ccy: app.khutru.core.money.Currency) {
    var creating by remember { mutableStateOf<String?>(null) } // "bank", "SSF" or "CIT"
    val update: ((SalaryProfile) -> SalaryProfile) -> Unit = vm::update
    val funds = accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }
    // Each question is also the label of the button that leads to it.
    val questions = listOf(t("Enter gross salary"), t("Choose account"), t("Set pay day"), t("Set up SSF"), t("Add CIT"), t("Set up tax"), t("This month's split"))
    val ok = when (step) {
        0 -> p.gross > 0
        1 -> p.bankAccountId != null
        3 -> !p.ssf || p.ssfAccountId != null
        4 -> p.citAmount == 0L || p.citAccountId != null
        6 -> vm.split(p).isSuccess && vm.missing(p) == null
        else -> true
    }
    val last = step == questions.lastIndex
    KPromptSheet(
        question = questions[step],
        primaryLabel = if (last) t("Done") else questions[step + 1],
        onPrimary = { vm.guide.value = if (last) null else step + 1 },
        onDismiss = { vm.guide.value = null },
        primaryEnabled = ok,
        onSkip = if (step == 4) ({ update { it.copy(citAmount = 0, citAccountId = null) }; vm.guide.value = step + 1 }) else null,
    ) {
        @Composable fun Help(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (step) {
            0 -> MoneyField(t("Gross monthly salary ({0})", code), p.gross, ccy, hint = t("Before tax and fund cuts, as on your payslip")) { v -> update { it.copy(gross = v) } }
            1 -> {
                val banks = accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }
                if (banks.isNotEmpty()) AccountChips(banks, p.bankAccountId) { id -> update { it.copy(bankAccountId = id) } }
                AssistChip(onClick = { creating = "bank" }, label = { Text(t("+ New bank account")) })
            }
            2 -> PayDayPicker(p, update)
            3 -> {
                Help(t("You pay 11% and your employer 20% of basic salary into a locked account."))
                KChoiceChips(listOf(false to t("No"), true to t("Yes, SSF is cut")), p.ssf, { on -> update { it.copy(ssf = on) } })
                if (p.ssf) {
                    FundPicker(t("SSF account"), p.ssfAccountId, funds, { id -> update { it.copy(ssfAccountId = id) } }) { creating = "SSF" }
                    MoneyField(t("Basic salary (blank = gross)"), p.basic, ccy, hint = t("SSF is worked out on the basic salary")) { v -> update { it.copy(basic = v) } }
                }
            }
            4 -> {
                Help(t("Citizen Investment Trust: a fixed monthly saving that also lowers your tax."))
                MoneyField(t("CIT per month (0 = none)"), p.citAmount, ccy) { v -> update { it.copy(citAmount = v) } }
                if (p.citAmount > 0) FundPicker(t("CIT account"), p.citAccountId, funds, { id -> update { it.copy(citAccountId = id) } }) { creating = "CIT" }
            }
            5 -> {
                KChoiceChips(listOf(true to t("Work it out for me"), false to t("Fixed amount")), p.autoTax, { on -> update { it.copy(autoTax = on) } })
                if (!p.autoTax) MoneyField(t("Income tax withheld (TDS) per month"), p.tds, ccy) { v -> update { it.copy(tds = v) } }
                else {
                    KToggleRow(t("Woman with salary income only"), p.female, { on -> update { it.copy(female = on) } }, subtitle = t("10% tax rebate"))
                    if (est?.schedule?.marriedBands != null) KToggleRow(t("Married (couple slabs)"), p.married, { on -> update { it.copy(married = on) } },
                        subtitle = t("This year taxes couples on separate slabs"))
                }
            }
            else -> SplitBody(vm, p, if (p.autoTax) est?.thisMonth ?: 0 else p.tds, ccy)
        }
    }
    creating?.let { kind ->
        val bank = kind == "bank"
        NewFundDialog(if (bank) t("Bank") else kind, title = if (bank) t("New bank account") else t("New {0} account", kind),
            note = if (bank) t("Where your salary is paid. Add its details later under Accounts.")
                else t("A locked retirement account: counts in net worth, not in spendable money."),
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
internal fun MoneyField(label: String, value: Long, ccy: app.khutru.core.money.Currency, hint: String? = null, onChange: (Long) -> Unit) {
    fun plain(v: Long) = if (v > 0) v.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else ""
    var text by remember(label) { mutableStateOf(plain(value)) }
    // Follows the value when it changes elsewhere (the setup prompt in front of the screen edits the same profile).
    androidx.compose.runtime.LaunchedEffect(value) {
        if ((if (text.isBlank()) 0L else MoneyParser.parse(text, ccy)) != value) text = plain(value)
    }
    KField(text, { t -> text = t; onChange(if (t.isBlank()) 0 else MoneyParser.parse(t, ccy) ?: return@KField) }, label, hint = hint, number = true)
}

/** This month's payslip at a glance: gross, fund transfers, tax and what reaches the bank. */
@Composable
private fun SplitCard(vm: SalaryViewModel, p: SalaryProfile, tax: Long, ccy: app.khutru.core.money.Currency) {
    KCard {
        KCardTitle(t("This month"))
        SplitBody(vm, p, tax, ccy)
    }
}

@Composable
private fun SplitBody(vm: SalaryViewModel, p: SalaryProfile, tax: Long, ccy: app.khutru.core.money.Currency) {
    val d = LocalDisplay.current
    vm.split(p).onSuccess { s ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            s.lines.filter { it.kind != SalaryLineKind.TAKE_HOME }.forEach { l ->
                Row {
                    Text((if (l.kind == SalaryLineKind.TRANSFER) "  → " else "") + t(l.name), Modifier.weight(1f),
                        fontWeight = if (l.kind == SalaryLineKind.TRANSFER) FontWeight.Normal else FontWeight.SemiBold)
                    Text(d.money(if (l.kind == SalaryLineKind.TRANSFER) -l.amount else l.amount, ccy))
                }
            }
            if (tax > 0) Row { Text("  " + t("Income tax (TDS)"), Modifier.weight(1f)); Text(d.money(-tax, ccy)) }
            KDivider()
            Row {
                Text(t("Take-home"), Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(d.money(s.netTakeHome - tax, ccy), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
        }
        vm.missing(p)?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text(t("Fund contributions go to locked accounts and count in net worth."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }.onFailure { Text(it.message?.let { m -> t(m) } ?: t("Incomplete"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun TaxCard(e: app.khutru.data.TaxEstimate, ccy: app.khutru.core.money.Currency) {
    val d = LocalDisplay.current
    val r = e.result
    KCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("Tax for FY {0}", e.schedule.fiscalYear), style = MaterialTheme.typography.titleMedium)
            @Composable fun line(label: String, v: Long, bold: Boolean = false) = Row {
                Text(label, Modifier.weight(1f), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
                Text(d.money(v, ccy), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
            }
            line(t("Year's income"), r.annualIncome)
            Text(listOfNotNull(
                e.monthsEarlier.takeIf { it > 0 }?.let {
                    if (e.earlierEntered) tCount(it, "{0} earlier month (from your payslips)", "{0} earlier months (from your payslips)")
                    else tCount(it, "{0} earlier month (assumed same salary)", "{0} earlier months (assumed same salary)")
                },
                e.monthsReceived.takeIf { it > 0 }?.let { t("{0} recorded here", it) },
                t("{0} to come", e.monthsLeft),
            ).joinToString(" + "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.retirementDeduction > 0) line("  − " + t("SSF / CIT (max 5 lakh or ⅓)"), -r.retirementDeduction)
            if (r.insuranceDeduction > 0) line("  − " + t("Insurance"), -r.insuranceDeduction)
            if (r.remoteDeduction > 0) line("  − " + t("Remote area"), -r.remoteDeduction)
            if (r.donationDeduction > 0) line("  − " + t("Donations"), -r.donationDeduction)
            line(t("Taxable income"), r.taxableIncome, bold = true)
            r.bands.forEach { b ->
                val pct = b.band.bp / 100.0
                val pctText = if (pct % 1.0 == 0.0) pct.toInt().toString() else pct.toString()
                line("  " + t("{0}% on {1}", pctText, d.money(b.taxable, ccy, compact = true)) + (if (b.tax == 0L && b.taxable > 0) " " + t("(SSF: waived)") else ""), b.tax)
            }
            if (r.rebate > 0) line("  − " + t("Women's rebate"), -r.rebate)
            if (r.medicalCredit > 0) line("  − " + t("Medical tax credit"), -r.medicalCredit)
            line(t("Tax for the year"), r.annualTax, bold = true)
            if (e.withheldSoFar > 0) line(t("Already withheld"), -e.withheldSoFar)
            line(t("This month's TDS"), e.thisMonth, bold = true)
            Text(t("Estimate from the Finance Act {0} slabs; your payslip may differ slightly (allowances, rounding).", e.schedule.fiscalYear.take(4)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NewFundDialog(
    kind: String,
    title: String = t("New {0} account", kind),
    note: String = t("A locked retirement account: counts in net worth, not in spendable money."),
    onDismiss: () -> Unit, onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf(kind) }
    app.khutru.ui.components.KSheet(title, onDismiss = onDismiss, primaryLabel = t("Create"), onPrimary = { onCreate(name) }) {
        KField(name, { name = it }, t("Name"), hint = note)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FundPicker(label: String, selected: String?, funds: List<app.khutru.data.db.AccountEntity>, onPick: (String) -> Unit, onCreate: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    if (funds.isNotEmpty()) AccountChips(funds, selected, onPick = onPick)
    AssistChip(onClick = onCreate, label = { Text(t("+ New {0}", label)) })
    if (selected == null) Text(t("Choose or create the {0}", label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** When the salary comes: a day of each Nepali or English month, or the month's last day. */
@Composable
private fun PayDayPicker(p: SalaryProfile, update: ((SalaryProfile) -> SalaryProfile) -> Unit) {
    Text(t("Pay day"), style = MaterialTheme.typography.labelLarge)
    KChoiceChips(listOf("BS" to t("Nepali month"), "AD" to t("English month")), p.payCalendar, { k -> update { it.copy(payCalendar = k) } })
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var dayText by remember(p.payDay) { mutableStateOf(if (p.payDay > 0) p.payDay.toString() else "") }
        OutlinedTextField(dayText, { t ->
            dayText = t.filter(Char::isDigit).take(2)
            dayText.toIntOrNull()?.takeIf { it in 1..32 }?.let { v -> update { it.copy(payDay = v) } }
        }, label = { Text(t("Day")) }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        androidx.compose.material3.FilterChip(p.payDay == 0, { update { it.copy(payDay = if (it.payDay == 0) 1 else 0) } }, label = { Text(t("Last day")) })
    }
    Text(
        when {
            p.payCalendar == "AD" && p.payDay == 0 -> t("Last day of each English month. From then, Home asks whether it came; one salary per English month.")
            p.payCalendar == "AD" -> t("Day {0} of each English month. From then, Home asks whether it came; one salary per English month.", p.payDay)
            p.payDay == 0 -> t("Last day of each Nepali month. From then, Home asks whether it came; one salary per Nepali month.")
            else -> t("Day {0} of each Nepali month. From then, Home asks whether it came; one salary per Nepali month.", p.payDay)
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
