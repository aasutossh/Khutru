package app.khutru.ui.loans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.loan.InterestType
import app.khutru.core.loan.LoanDirection
import app.khutru.core.loan.LoanTerms
import app.khutru.core.loan.Schedule
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.data.LoanView
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.LoanEntity
import app.khutru.data.newId
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.txn.AccountChips
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

private fun parseMinor(expr: String, code: String): Long? {
    val ccy = Currencies.find(code) ?: Currencies.NPR
    return (AmountExpression.evaluate(expr) as? ExprResult.Success)?.toMinor(ccy)
}

// ---------------- list ----------------

class LoansViewModel(c: AppContainer) : ViewModel() {
    val loans: StateFlow<List<LoanView>> = c.loans.views.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { LoansViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoansScreen(onBack: () -> Unit, onNew: () -> Unit, onOpen: (String) -> Unit, vm: LoansViewModel = viewModel(factory = LoansViewModel.Factory)) {
    val loans by vm.loans.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    Scaffold(
        topBar = { TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Loans") }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New") }) },
    ) { inner ->
        if (loans.isEmpty()) Column(Modifier.padding(inner)) {
            EmptyState(Icons.Filled.Handshake, "No loans", "Track bank loans with EMI, money borrowed from friends, or money you lent. Interest is optional.")
        }
        val borrowed = loans.filter { !it.loan.closed && it.direction == LoanDirection.BORROWED }.sumOf { it.outstanding }
        val lent = loans.filter { !it.loan.closed && it.direction == LoanDirection.LENT }.sumOf { it.outstanding }
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loans.isNotEmpty()) item {
                Row {
                    Column(Modifier.weight(1f)) { Text("You owe", style = MaterialTheme.typography.labelMedium); Text(d.money(borrowed), color = MoneyColors.expense(), fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f)) { Text("Owed to you", style = MaterialTheme.typography.labelMedium); Text(d.money(lent), color = MoneyColors.income(), fontWeight = FontWeight.Bold) }
                }
            }
            items(loans, key = { it.loan.id }) { v -> LoanCard(v) { onOpen(v.loan.id) } }
        }
    }
}

@Composable
private fun LoanCard(v: LoanView, onClick: () -> Unit) {
    val d = LocalDisplay.current
    val ccy = d.currency(v.currency)
    val paid = (v.loan.principal - v.outstanding).coerceAtLeast(0)
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(v.loan.counterparty, style = MaterialTheme.typography.titleMedium)
                    Text((if (v.direction == LoanDirection.LENT) "You lent" else "You borrowed") + (if (v.loan.closed) " · closed" else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(d.money(v.outstanding, ccy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = if (v.direction == LoanDirection.LENT) MoneyColors.income() else MoneyColors.expense())
            }
            LinearProgressIndicator(progress = { (paid.toFloat() / v.loan.principal.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            v.state?.let { s ->
                val next = s.nextDue
                if (s.arrears > 0) Text("Overdue: " + d.money(s.arrears, ccy), color = MoneyColors.expense(), style = MaterialTheme.typography.bodyMedium)
                else if (next != null && !v.loan.closed) Text("Next ${d.money(s.nextDueAmount, ccy)} on ${d.date(next.dueDate)}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ---------------- new / edit ----------------

data class LoanForm(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val id: String = newId(),
    val direction: LoanDirection = LoanDirection.BORROWED,
    val counterparty: String = "",
    val principal: String = "",
    val currency: String = "NPR",
    val start: LocalDate = LocalDate.now(),
    val firstDue: LocalDate = LocalDate.now().plusMonths(1),
    val interest: InterestType = InterestType.NONE,
    val rate: String = "",
    val planBy: String = "TENURE", // TENURE | EMI | NONE
    val tenure: String = "",
    val emi: String = "",
    val linkedAccountId: String? = null,
    val recordDisbursement: Boolean = true,
    val error: String? = null,
    val saved: Boolean = false,
)

class EditLoanViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private val zone = ZoneId.systemDefault()
    private val _form = MutableStateFlow(LoanForm())
    val form = _form.asStateFlow()
    val accounts = c.accounts.accounts.map { l -> l.filter { !it.archived && it.kind != AccountKind.LOAN } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val home = c.settings.display.first().homeCurrency
            val l = editId?.let { c.loans.get(it) }
            _form.value = if (l == null) LoanForm(loaded = true, currency = home) else {
                val code = c.accounts.get(l.accountId)?.currency ?: home
                val ccy = Currencies.find(code) ?: Currencies.NPR
                fun fmt(v: Long) = v.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
                fun date(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                LoanForm(
                    loaded = true, isNew = false, id = l.id,
                    direction = if (l.direction == "LENT") LoanDirection.LENT else LoanDirection.BORROWED,
                    counterparty = l.counterparty, principal = fmt(l.principal), currency = code,
                    start = date(l.startDate), firstDue = l.firstDueDate?.let(::date) ?: date(l.startDate).plusMonths(1),
                    interest = runCatching { InterestType.valueOf(l.interestType) }.getOrDefault(InterestType.NONE),
                    rate = if (l.annualRateBp > 0) BigDecimal(l.annualRateBp).movePointLeft(2).stripTrailingZeros().toPlainString() else "",
                    planBy = when { l.tenureMonths != null -> "TENURE"; l.emiAmount != null -> "EMI"; else -> "NONE" },
                    tenure = l.tenureMonths?.toString() ?: "", emi = l.emiAmount?.let(::fmt) ?: "",
                    linkedAccountId = l.linkedAccountId, recordDisbursement = false,
                )
            }
        }
    }

    fun update(f: (LoanForm) -> LoanForm) = _form.update { f(it).copy(error = null) }
    private fun fail(m: String) = _form.update { it.copy(error = m) }

    /** Entity from the form, or null with an error shown. */
    private fun build(): LoanEntity? {
        val f = _form.value
        val principal = parseMinor(f.principal, f.currency)?.takeIf { it > 0 } ?: run { fail("Enter the loan amount"); return null }
        val name = f.counterparty.trim().ifEmpty { fail("Who is the loan with? (bank or person)"); return null }
        val rateBp = if (f.interest == InterestType.NONE) 0 else
            f.rate.toBigDecimalOrNull()?.movePointRight(2)?.toInt()?.takeIf { it in 1..10_000 } ?: run { fail("Enter the yearly interest rate, e.g. 12.5"); return null }
        val tenure = if (f.planBy == "TENURE") f.tenure.toIntOrNull()?.takeIf { it in 1..1200 } ?: run { fail("Tenure must be 1–1200 months"); return null } else null
        val emi = if (f.planBy == "EMI") parseMinor(f.emi, f.currency)?.takeIf { it > 0 } ?: run { fail("Enter the EMI amount"); return null } else null
        if (f.firstDue.isBefore(f.start)) { fail("First EMI date is before the loan start"); return null }
        fun ms(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val e = LoanEntity(
            id = f.id, accountId = "", direction = f.direction.name, counterparty = name, principal = principal,
            startDate = ms(f.start), firstDueDate = if (f.planBy == "NONE") null else ms(f.firstDue),
            interestType = f.interest.name, annualRateBp = rateBp, tenureMonths = tenure, emiAmount = emi,
            linkedAccountId = f.linkedAccountId, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
        )
        // Validate the plan the same way the tracker will (e.g. an EMI too small to cover interest).
        if (tenure != null || emi != null) {
            val ok = runCatching {
                Schedule.generate(LoanTerms(principal, f.start, f.firstDue, f.interest, rateBp, tenure, emi, direction = f.direction))
            }
            if (ok.isFailure) { fail(ok.exceptionOrNull()?.message ?: "This plan does not work"); return null }
        }
        return e
    }

    /** Preview of the EMI for the current inputs. */
    fun previewEmi(): Long? = runCatching {
        val f = _form.value
        if (f.planBy != "TENURE") return null
        val p = parseMinor(f.principal, f.currency) ?: return null
        val rateBp = if (f.interest == InterestType.NONE) 0 else f.rate.toBigDecimalOrNull()?.movePointRight(2)?.toInt() ?: return null
        val n = f.tenure.toIntOrNull() ?: return null
        Schedule.generate(LoanTerms(p, f.start, f.firstDue, f.interest, rateBp, n, null)).firstOrNull()?.emi
    }.getOrNull()

    fun save() = viewModelScope.launch {
        val e = build() ?: return@launch
        val f = _form.value
        if (f.isNew) c.loans.create(e, f.currency, f.recordDisbursement) else c.loans.update(e)
        _form.update { it.copy(saved = true) }
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditLoanViewModel(container(), createSavedStateHandle()) } } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditLoanScreen(onDone: () -> Unit, vm: EditLoanViewModel = viewModel(factory = EditLoanViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pick by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val lent = f.direction == LoanDirection.LENT

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(if (f.isNew) "New loan" else "Edit loan") },
            actions = { TextButton(onClick = vm::save) { Text("Save", fontWeight = FontWeight.Bold) } },
        )
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val dirs = listOf(LoanDirection.BORROWED to "I borrowed", LoanDirection.LENT to "I lent")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                dirs.forEachIndexed { i, (dir, l) ->
                    SegmentedButton(selected = f.direction == dir, enabled = f.isNew, onClick = { vm.update { it.copy(direction = dir) } },
                        shape = SegmentedButtonDefaults.itemShape(i, dirs.size)) { Text(l) }
                }
            }
            OutlinedTextField(f.counterparty, { v -> vm.update { it.copy(counterparty = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(if (lent) "Lent to (person)" else "Lender (bank, cooperative or person)") })
            OutlinedTextField(f.principal, { v -> vm.update { it.copy(principal = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                enabled = f.isNew, label = { Text("Amount (${f.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            TextButton(onClick = { pick = "start" }) { Text("Started " + d.date(f.start)) }

            Text("Interest", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(InterestType.NONE to "No interest", InterestType.REDUCING to "Reducing balance", InterestType.FLAT to "Flat").forEach { (t, l) ->
                    FilterChip(f.interest == t, { vm.update { it.copy(interest = t) } }, label = { Text(l) })
                }
            }
            if (f.interest != InterestType.NONE) {
                OutlinedTextField(f.rate, { v -> vm.update { it.copy(rate = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Yearly rate %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Text(if (f.interest == InterestType.REDUCING) "Bank loans: interest on the balance still owed." else "Interest on the full amount for the whole term.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("Repayment", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("TENURE" to "Monthly EMI by months", "EMI" to "Fixed EMI amount", "NONE" to "No fixed plan").forEach { (k, l) ->
                    FilterChip(f.planBy == k, { vm.update { it.copy(planBy = k) } }, label = { Text(l) })
                }
            }
            when (f.planBy) {
                "TENURE" -> {
                    OutlinedTextField(f.tenure, { v -> vm.update { it.copy(tenure = v.filter(Char::isDigit).take(4)) } }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("Number of months") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    vm.previewEmi()?.let { Text("EMI: " + d.money(it, d.currency(f.currency)), style = MaterialTheme.typography.titleMedium) }
                }
                "EMI" -> OutlinedTextField(f.emi, { v -> vm.update { it.copy(emi = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("EMI per month") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                else -> Text("Record repayments whenever they happen (e.g. a friend paying back in parts).", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (f.planBy != "NONE") TextButton(onClick = { pick = "due" }) { Text("First EMI on " + d.date(f.firstDue)) }

            Text(if (lent) "Paid from account" else "Received into / EMIs paid from", style = MaterialTheme.typography.labelLarge)
            AccountChips(accounts.filter { it.currency == f.currency }, f.linkedAccountId) { id -> vm.update { it.copy(linkedAccountId = id) } }
            if (f.isNew && f.linkedAccountId != null) ListItem(
                headlineContent = { Text(if (lent) "Record the money going out now" else "Record the money coming in now") },
                supportingContent = { Text("Turn off if this happened before you started using Khutru and the balance already includes it.") },
                trailingContent = { Switch(f.recordDisbursement, { v -> vm.update { it.copy(recordDisbursement = v) } }) },
            )
            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(24.dp))
        }
    }
    pick?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else f.firstDue, onDismiss = { pick = null }) { date ->
            vm.update { if (which == "start") it.copy(start = date, firstDue = if (it.firstDue.isAfter(date)) it.firstDue else date.plusMonths(1)) else it.copy(firstDue = date) }
            pick = null
        }
    }
}

// ---------------- detail ----------------

class LoanDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val loanId: String = checkNotNull(handle["id"])
    val view: StateFlow<LoanView?> = c.loans.views.map { l -> l.firstOrNull { it.loan.id == loanId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val accounts: StateFlow<List<AccountEntity>> = c.accounts.accounts.map { l -> l.filter { !it.archived && it.kind != AccountKind.LOAN } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val error = MutableStateFlow<String?>(null)

    fun pay(accountId: String, date: LocalDate, principal: Long, interest: Long, onDone: () -> Unit) = viewModelScope.launch {
        try { c.loans.recordPayment(loanId, accountId, date, principal, interest); error.value = null; onDone() }
        catch (e: Exception) { error.value = e.message ?: "Could not record payment" }
    }
    fun setClosed(closed: Boolean) = viewModelScope.launch { c.loans.setClosed(loanId, closed) }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { LoanDetailViewModel(container(), createSavedStateHandle()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanDetailScreen(onBack: () -> Unit, onEdit: (String) -> Unit, vm: LoanDetailViewModel = viewModel(factory = LoanDetailViewModel.Factory)) {
    val v by vm.view.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val loan = v ?: return
    val ccy = d.currency(loan.currency)
    var paying by remember { mutableStateOf(false) }
    val lent = loan.direction == LoanDirection.LENT

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(loan.loan.counterparty) },
            actions = { TextButton(onClick = { onEdit(loan.loan.id) }) { Text("Edit") } },
        )
    }) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (lent) "Still owed to you" else "Still to repay", style = MaterialTheme.typography.labelLarge)
                        Text(d.money(loan.outstanding, ccy), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text("of " + d.money(loan.loan.principal, ccy) + " · started " + d.date(loan.loan.startDate))
                        loan.summary?.let { s ->
                            Text("Interest paid " + d.money(s.paidInterest, ccy) + " · interest left ~" + d.money(s.remainingInterest, ccy))
                            s.payoffDate?.let { Text("Ends " + d.date(it)) }
                        }
                        loan.state?.let { s ->
                            if (s.arrears > 0) Text("Overdue: " + d.money(s.arrears, ccy) + " (${s.overdue.size} EMI)", color = MoneyColors.expense(), fontWeight = FontWeight.SemiBold)
                            else s.nextDue?.let { Text("Next: " + d.money(s.nextDueAmount, ccy) + " on " + d.date(it.dueDate), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { paying = true }, enabled = !loan.loan.closed) { Text(if (lent) "Record repayment" else "Pay EMI / repay") }
                    TextButton(onClick = { vm.setClosed(!loan.loan.closed) }) { Text(if (loan.loan.closed) "Reopen" else "Mark closed") }
                }
            }
            if (loan.payments.isNotEmpty()) {
                item { Text("Payments", style = MaterialTheme.typography.titleMedium) }
                items(loan.payments.reversed(), key = { "p" + it.date }) { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(d.date(p.date), Modifier.weight(1f)); Text(d.money(p.amount, ccy)) }
                }
            }
            loan.state?.let { s ->
                item { HorizontalDivider(); Text("Schedule", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium) }
                item {
                    Row { listOf("#", "Due", "EMI", "Principal", "Interest", "Balance").forEachIndexed { i, h ->
                        Text(h, Modifier.weight(if (i == 0) 0.5f else if (i == 1) 1.4f else 1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    } }
                }
                items(s.plan, key = { "i" + it.no }) { ins ->
                    val done = ins.no <= s.installmentsCovered
                    val color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    Row(Modifier.padding(vertical = 2.dp)) {
                        listOf(ins.no.toString(), d.shortDate(ins.dueDate), d.money(ins.emi, ccy, compact = true, showSymbol = false),
                            d.money(ins.principal, ccy, compact = true, showSymbol = false), d.money(ins.interest, ccy, compact = true, showSymbol = false),
                            d.money(ins.closingBalance, ccy, compact = true, showSymbol = false))
                            .forEachIndexed { i, t ->
                                Text((if (i == 0 && done) "✓" else "") + t, Modifier.weight(if (i == 0) 0.5f else if (i == 1) 1.4f else 1f),
                                    style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
                            }
                    }
                }
            }
        }
    }

    if (paying) PaymentDialog(loan, accounts.filter { it.currency == loan.currency }, vm, onDismiss = { paying = false })
}

@Composable
private fun PaymentDialog(v: LoanView, accounts: List<AccountEntity>, vm: LoanDetailViewModel, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    val ccy = d.currency(v.currency)
    val err by vm.error.collectAsStateWithLifecycle()
    fun fmt(x: Long) = x.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
    // Suggest the next due amount, split interest-first like the bank does.
    val s = v.state
    val suggestedInterest = s?.let { st -> if (st.unpaidInterest > 0) st.unpaidInterest else st.nextDue?.interest ?: 0 } ?: 0
    val suggestedTotal = s?.let { st -> if (st.arrears > 0) st.arrears else st.nextDueAmount } ?: v.outstanding
    var total by remember { mutableStateOf(if (suggestedTotal > 0) fmt(suggestedTotal) else "") }
    var interest by remember { mutableStateOf(if (suggestedInterest > 0) fmt(minOf(suggestedInterest, suggestedTotal))  else "") }
    var account by remember { mutableStateOf(v.loan.linkedAccountId ?: accounts.firstOrNull()?.id) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var pickDate by remember { mutableStateOf(false) }
    val totalMinor = parseMinor(total, v.currency) ?: 0
    val interestMinor = if (interest.isBlank()) 0 else parseMinor(interest, v.currency) ?: -1
    val principal = totalMinor - interestMinor
    val lent = v.direction == LoanDirection.LENT

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (lent) "Repayment received" else "Payment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(total, { total = it }, label = { Text("Total paid") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(interest, { interest = it }, label = { Text("of which interest") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Text("Principal: " + (if (principal >= 0 && interestMinor >= 0) d.money(principal, ccy) else "check amounts"),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Principal is recorded as a transfer, interest as ${if (lent) "income" else "an expense"}.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { pickDate = true }) { Text(d.date(date)) }
                Text(if (lent) "Into account" else "From account", style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts, account) { account = it }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = account != null && totalMinor > 0 && interestMinor >= 0 && principal >= 0,
                onClick = { vm.pay(account!!, date, principal, interestMinor, onDismiss) },
            ) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickDate) KDatePickerDialog(date, onDismiss = { pickDate = false }) { date = it; pickDate = false }
}

