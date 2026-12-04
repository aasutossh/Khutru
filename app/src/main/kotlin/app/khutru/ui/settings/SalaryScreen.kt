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
import app.khutru.ui.components.KDatePickerDialog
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

    init { viewModelScope.launch { profile.value = c.salary.profile.first() } }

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

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Salary, SSF & CIT") })
    }) { inner ->
        if (p == null) return@Scaffold
        // imePadding: the keyboard pushes the form up, so the last fields and buttons stay reachable.
        Column(Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable
            fun MoneyField(label: String, value: Long, onChange: (Long) -> Unit) {
                var text by remember(label) { mutableStateOf(if (value > 0) value.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else "") }
                OutlinedTextField(text, { t -> text = t; onChange(if (t.isBlank()) 0 else MoneyParser.parse(t, ccy) ?: return@OutlinedTextField) },
                    label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            val funds = accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }
            val split = vm.split(p)
            val tax = if (p.autoTax) est?.thisMonth ?: 0 else p.tds
            if (p.gross > 0) Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("This month", style = MaterialTheme.typography.titleSmall)
                    split.onSuccess { s ->
                        s.lines.filter { it.kind != SalaryLineKind.TAKE_HOME }.forEach { l ->
                            Row {
                                Text((if (l.kind == SalaryLineKind.TRANSFER) "  → " else "") + l.name, Modifier.weight(1f),
                                    fontWeight = if (l.kind == SalaryLineKind.TRANSFER) FontWeight.Normal else FontWeight.SemiBold)
                                Text(d.money(if (l.kind == SalaryLineKind.TRANSFER) -l.amount else l.amount, ccy))
                            }
                        }
                        if (tax > 0) Row { Text("  Income tax (TDS)", Modifier.weight(1f)); Text(d.money(-tax, ccy)) }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Row {
                            Text("Take-home", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(d.money(s.netTakeHome - tax, ccy), fontWeight = FontWeight.Bold)
                        }
                        vm.missing(p)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        Text("Fund contributions go to locked accounts and count in net worth.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }.onFailure { Text(it.message ?: "Incomplete", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (p.gross > 0) Button(enabled = split.isSuccess && vm.missing(p) == null && p.bankAccountId != null, onClick = { pick = true }) { Text("Record salary…") }
            msg?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            val setUp = p.gross > 0
            FoldSection("Salary and account", if (setUp) "${d.money(p.gross, ccy)} a month · pay day" else "Start here", !setUp) {
                MoneyField("Gross monthly salary ($code)", p.gross) { v -> vm.update { it.copy(gross = v) } }
                MoneyField("Basic salary (for SSF %, blank = gross)", p.basic) { v -> vm.update { it.copy(basic = v) } }
                Text("Salary comes into", style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }, p.bankAccountId) { id -> vm.update { it.copy(bankAccountId = id) } }

                PayDayPicker(p) { f -> vm.update(f) }
            }
            FoldSection("SSF & CIT", listOfNotNull("SSF".takeIf { p.ssf }, "CIT".takeIf { p.citAmount > 0 }).joinToString(" · ").ifEmpty { "None" }, false) {
                ListItem(headlineContent = { Text("Social Security Fund (SSF)") }, supportingContent = { Text("Employee 11% + employer 20% of basic") },
                    modifier = Modifier.toggleable(value = p.ssf, role = Role.Switch, onValueChange = { on -> vm.update { it.copy(ssf = on) } }),
                    trailingContent = { Switch(p.ssf, null) })
                if (p.ssf) {
                    val modes = listOf(EmployerShareMode.ON_TOP to "Employer 20% paid on top", EmployerShareMode.INCLUDED_IN_GROSS to "Included in my gross")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { i, (m, l) ->
                            SegmentedButton(p.employerMode == m.name, { vm.update { it.copy(employerMode = m.name) } }, SegmentedButtonDefaults.itemShape(i, modes.size)) {
                                Text(l, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    FundPicker("SSF account", p.ssfAccountId, funds, { id -> vm.update { it.copy(ssfAccountId = id) } }) { newFund = true }
                }
                MoneyField("CIT per month (0 = none)", p.citAmount) { v -> vm.update { it.copy(citAmount = v) } }
                if (p.citAmount > 0) FundPicker("CIT account", p.citAccountId, funds, { id -> vm.update { it.copy(citAccountId = id) } }) { newFund = false }

            }
            FoldSection("Income tax", if (p.autoTax) "Worked out from the slabs" + (est?.let { " · ${d.money(it.result.annualTax, ccy)} this year" } ?: "") else "Fixed amount", false) {
                ListItem(
                    modifier = Modifier.toggleable(value = p.autoTax, role = Role.Switch, onValueChange = { on -> vm.update { it.copy(autoTax = on) } }),
                    headlineContent = { Text("Work out tax (TDS) for me") },
                    supportingContent = { Text("Nepal slabs for FY ${est?.schedule?.fiscalYear ?: "2083/84"}. Re-worked every month, so raises and bonuses spread over the rest of the year.") },
                    trailingContent = { Switch(p.autoTax, null) },
                )
                if (p.autoTax) {
                    ListItem(headlineContent = { Text("Woman with salary income only") }, supportingContent = { Text("10% tax rebate") },
                        modifier = Modifier.toggleable(value = p.female, role = Role.Switch, onValueChange = { on -> vm.update { it.copy(female = on) } }),
                        trailingContent = { Switch(p.female, null) })
                    if (est?.schedule?.marriedBands != null) ListItem(headlineContent = { Text("Married (couple slabs)") },
                        supportingContent = { Text("FY ${est?.schedule?.fiscalYear} taxes couples on separate slabs") },
                        modifier = Modifier.toggleable(value = p.married, role = Role.Switch, onValueChange = { on -> vm.update { it.copy(married = on) } }),
                        trailingContent = { Switch(p.married, null) })
                    Text("Lowers your tax", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text("Amounts for this fiscal year. Donations count only to approved (tax-exempt) organisations. The tax below updates as you type.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MoneyField("Life insurance a year (max 40,000)", p.lifeInsurance) { v -> vm.update { it.copy(lifeInsurance = v) } }
                    MoneyField("Health insurance a year (max 20,000)", p.healthInsurance) { v -> vm.update { it.copy(healthInsurance = v) } }
                    MoneyField("Own house insurance (max 5,000)", p.houseInsurance) { v -> vm.update { it.copy(houseInsurance = v) } }
                    MoneyField("Donations (max 5% or 1 lakh)", p.donations) { v -> vm.update { it.copy(donations = v) } }
                    MoneyField("Medical bills (15% off tax, max 750)", p.medicalExpenses) { v -> vm.update { it.copy(medicalExpenses = v) } }
                    Text("Remote area workplace", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(p.remoteArea == null, { vm.update { it.copy(remoteArea = null) } }, label = { Text("No") })
                        listOf("A" to "50k", "B" to "40k", "C" to "30k", "D" to "20k", "E" to "10k").forEach { (c, amt) ->
                            FilterChip(p.remoteArea == c, { vm.update { it.copy(remoteArea = c) } }, label = { Text("$c · $amt") })
                        }
                    }
                    Text("Bonuses", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    MoneyField("Bonuses still expected this fiscal year", p.expectedBonus) { v -> vm.update { it.copy(expectedBonus = v) } }
                    Text("Expected bonuses spread their tax over the year. When one is paid, record it below.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { bonusOpen = true }) { Text("Record a bonus paid") }
                    if ((est?.monthsEarlier ?: 0) > 0) {
                        val fy = est!!.schedule.fiscalYear
                        Text("Started mid-year? For exact tax, enter this year's figures before Khutru from your last payslip (blank = assume same salary).",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoneyField("Salary received earlier this year", if (p.priorFy == fy) p.priorIncome ?: 0 else 0) { v ->
                            vm.update { it.copy(priorFy = fy, priorIncome = v.takeIf { x -> x > 0 }) } }
                        MoneyField("Tax (TDS) deducted earlier this year", if (p.priorFy == fy) p.priorTds ?: 0 else 0) { v ->
                            vm.update { it.copy(priorFy = fy, priorTds = v) } }
                    }
                    est?.let { e -> TaxCard(e, ccy) }
                } else {
                    MoneyField("Income tax withheld (TDS) per month", p.tds) { v -> vm.update { it.copy(tds = v) } }
                }

            }
        }
    }
    if (pick) KDatePickerDialog(LocalDate.now(), onDismiss = { pick = false }) { date -> pick = false; recordFor = date }
    recordFor?.let { date -> RecordSalaryDialog(vm, date, ccy, onDismiss = { recordFor = null }) }
    if (bonusOpen) BonusDialog(vm, p?.bankAccountId, accounts, ccy, onDismiss = { bonusOpen = false })
    newFund?.let { ssf -> NewFundDialog(if (ssf) "SSF" else "CIT", onDismiss = { newFund = null }) { name -> vm.createFund(ssf, name); newFund = null } }
}

@Composable
private fun TaxCard(e: app.khutru.data.TaxEstimate, ccy: app.khutru.core.money.Currency) {
    val d = LocalDisplay.current
    val r = e.result
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Tax for FY ${e.schedule.fiscalYear}", style = MaterialTheme.typography.titleSmall)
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
private fun NewFundDialog(kind: String, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf(kind) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New $kind account") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("A locked retirement account: counts in net worth, not in spendable money.", style = MaterialTheme.typography.bodySmall,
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
    Text("Salary comes on", style = MaterialTheme.typography.labelLarge)
    val cals = listOf("BS" to "Nepali month", "AD" to "English month")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        cals.forEachIndexed { i, (k, l) ->
            SegmentedButton(p.payCalendar == k, { update { it.copy(payCalendar = k) } }, SegmentedButtonDefaults.itemShape(i, cals.size)) { Text(l) }
        }
    }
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

/** A titled card whose body opens and closes, with a one-line summary; keeps long forms short. */
@Composable
private fun FoldSection(title: String, summary: String, startOpen: Boolean, content: @Composable () -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable(title) { mutableStateOf(startOpen) }
    Card {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (open) androidx.compose.material.icons.Icons.Filled.ExpandLess else androidx.compose.material.icons.Icons.Filled.ExpandMore,
                    if (open) "Close $title" else "Open $title")
            }
            androidx.compose.animation.AnimatedVisibility(open) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            }
        }
    }
}
