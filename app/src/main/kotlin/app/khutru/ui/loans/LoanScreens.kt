package app.khutru.ui.loans

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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

@Composable
fun LoansScreen(onBack: () -> Unit, onNew: () -> Unit, onOpen: (String) -> Unit, vm: LoansViewModel = viewModel(factory = LoansViewModel.Factory)) {
    val loans by vm.loans.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val borrowed = loans.filter { !it.loan.closed && it.direction == LoanDirection.BORROWED }.sumOf { it.outstanding }
    val lent = loans.filter { !it.loan.closed && it.direction == LoanDirection.LENT }.sumOf { it.outstanding }
    KPage(
        title = "Loans",
        onBack = onBack,
        floatingActionButton = {
            if (loans.isNotEmpty()) ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New loan") })
        },
    ) {
        if (loans.isEmpty()) item(key = "empty") {
            KCard {
                EmptyState(Icons.Filled.Handshake, "No loans yet",
                    "Track a bank loan and its EMIs, money you borrowed from a friend, or money you lent. Interest is optional.") {
                    Button(onClick = onNew) { Text("Add a loan") }
                }
            }
        } else item(key = "totals") {
            KCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("You owe", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.money(borrowed, compact = true), style = MaterialTheme.typography.titleLarge, color = MoneyColors.expense(), fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Owed to you", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.money(lent, compact = true), style = MaterialTheme.typography.titleLarge, color = MoneyColors.income(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        items(loans, key = { it.loan.id }) { v -> KCard(onClick = { onOpen(v.loan.id) }) { LoanCardBody(v) } }
    }
}

@Composable
private fun LoanCardBody(v: LoanView) {
    val d = LocalDisplay.current
    val ccy = d.currency(v.currency)
    val paid = (v.loan.principal - v.outstanding).coerceAtLeast(0)
    val share = paid.toDouble() / v.loan.principal.coerceAtLeast(1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(v.loan.counterparty, style = MaterialTheme.typography.titleMedium)
            Text((if (v.direction == LoanDirection.LENT) "You lent" else "You borrowed") + (if (v.loan.closed) " · closed" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(d.money(v.outstanding, ccy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = if (v.direction == LoanDirection.LENT) MoneyColors.income() else MoneyColors.expense())
    }
    LinearProgressIndicator(progress = { share.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
    Text(d.percent(share) + " repaid · " + d.money(v.outstanding, ccy) + " left of " + d.money(v.loan.principal, ccy, compact = true),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    v.state?.let { s ->
        val next = s.nextDue
        if (s.arrears > 0) Text("Overdue: " + d.money(s.arrears, ccy), color = MoneyColors.expense(), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold)
        else if (next != null && !v.loan.closed) Text("Next ${d.money(s.nextDueAmount, ccy)} on ${d.date(next.dueDate)}", style = MaterialTheme.typography.bodyMedium)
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
            // A new loan starts without a repayment plan, so "who, how much" is enough to save; EMIs are under More options.
            _form.value = if (l == null) LoanForm(loaded = true, currency = home, planBy = "NONE") else {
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

@Composable
fun EditLoanScreen(onDone: () -> Unit, vm: EditLoanViewModel = viewModel(factory = EditLoanViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pick by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val lent = f.direction == LoanDirection.LENT
    val linked = accounts.firstOrNull { it.id == f.linkedAccountId }
    val optionsSet = listOfNotNull(
        ("Started " + d.shortDate(f.start)).takeIf { f.start != LocalDate.now() },
        when (f.interest) {
            InterestType.NONE -> null
            InterestType.REDUCING -> (f.rate.ifBlank { "?" }) + "% reducing"
            InterestType.FLAT -> (f.rate.ifBlank { "?" }) + "% flat"
        },
        when (f.planBy) { "TENURE" -> f.tenure.takeIf { it.isNotBlank() }?.let { "EMI over $it months" }; "EMI" -> "Fixed EMI"; else -> null },
        linked?.name,
    )

    // A new loan is set up step by step; editing one keeps everything on one page.
    if (f.isNew) NewLoanSteps(f, accounts, vm, onDone) { pick = it } else KPage(
        title = if (f.isNew) "New loan" else "Edit loan",
        onBack = onDone,
        bottomBar = { KBottomAction("Save loan", vm::save) },
    ) {
        item(key = "main") {
            KCard {
                if (f.isNew) KChoiceChips(listOf(LoanDirection.BORROWED to "I borrowed", LoanDirection.LENT to "I lent"), f.direction,
                    { dir -> vm.update { it.copy(direction = dir) } })
                else Text(if (lent) "You lent" else "You borrowed", style = MaterialTheme.typography.labelLarge)
                KField(f.counterparty, { v -> vm.update { it.copy(counterparty = v) } }, if (lent) "Lent to" else "Borrowed from",
                    placeholder = if (lent) "Person's name" else "Bank, cooperative or person")
                if (f.isNew) KField(f.principal, { v -> vm.update { it.copy(principal = v) } }, "Amount (${f.currency})", number = true)
                else Column {
                    Text("Amount", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${f.currency} ${f.principal}", style = MaterialTheme.typography.titleMedium)
                    Text("Can't be changed after the loan is saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "more") {
            KMoreOptions(
                title = "Interest, EMI and account",
                summary = optionsSet.joinToString(" · "),
                initiallyOpen = !f.isNew && (f.interest != InterestType.NONE || f.planBy != "NONE" || f.linkedAccountId != null),
            ) {
                KNavRow("Started on", value = d.date(f.start)) { pick = "start" }
                KDivider()
                Text("Interest", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(InterestType.NONE to "No interest", InterestType.REDUCING to "Reducing balance", InterestType.FLAT to "Flat"),
                    f.interest, { t -> vm.update { it.copy(interest = t) } })
                if (f.interest != InterestType.NONE) KField(f.rate, { v -> vm.update { it.copy(rate = v) } }, "Yearly rate %", number = true,
                    hint = if (f.interest == InterestType.REDUCING) "Bank loans: interest on the balance still owed" else "Interest on the full amount for the whole term")
                KDivider()
                Text("Repayment", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf("NONE" to "Whenever", "TENURE" to "EMI by months", "EMI" to "Fixed EMI amount"), f.planBy,
                    { k -> vm.update { it.copy(planBy = k) } })
                when (f.planBy) {
                    "TENURE" -> {
                        KField(f.tenure, { v -> vm.update { it.copy(tenure = v.filter(Char::isDigit).take(4)) } }, "Number of months", number = true)
                        vm.previewEmi()?.let { Text("EMI: " + d.money(it, d.currency(f.currency)), style = MaterialTheme.typography.titleMedium) }
                    }
                    "EMI" -> KField(f.emi, { v -> vm.update { it.copy(emi = v) } }, "EMI per month", number = true)
                    else -> Text("Record repayments whenever they happen, e.g. a friend paying back in parts.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (f.planBy != "NONE") KNavRow("First EMI on", value = d.date(f.firstDue)) { pick = "due" }
                KDivider()
                Text(if (lent) "Paid from account" else "Received into / EMIs paid from", style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts.filter { it.currency == f.currency }, f.linkedAccountId) { id -> vm.update { it.copy(linkedAccountId = id) } }
                if (f.isNew && f.linkedAccountId != null) KToggleRow(
                    if (lent) "Record the money going out now" else "Record the money coming in now",
                    f.recordDisbursement, { v -> vm.update { it.copy(recordDisbursement = v) } },
                    subtitle = "Turn off if the account balance already includes it",
                )
            }
        }
    }
    pick?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else f.firstDue, onDismiss = { pick = null }) { date ->
            vm.update { if (which == "start") it.copy(start = date, firstDue = if (it.firstDue.isAfter(date)) it.firstDue else date.plusMonths(1)) else it.copy(firstDue = date) }
            pick = null
        }
    }
}

/** A new loan, one question per step: who, how much, the repayment plan, dates, then a summary to save. */
@Composable
private fun NewLoanSteps(f: LoanForm, accounts: List<AccountEntity>, vm: EditLoanViewModel, onDone: () -> Unit, onPick: (String) -> Unit) {
    val d = LocalDisplay.current
    val ccy = d.currency(f.currency)
    var step by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val lent = f.direction == LoanDirection.LENT
    val principal = parseMinor(f.principal, f.currency)?.takeIf { it > 0 }
    val rateOk = f.interest == InterestType.NONE || f.rate.toBigDecimalOrNull()?.let { it > BigDecimal.ZERO } == true
    val steps = listOf("Who", "Amount", "Repayment", "Dates", "Summary")
    val why = when (step) {
        0 -> "Who the loan is with, so you can tell your loans apart."
        1 -> "The amount you " + (if (lent) "lent" else "borrowed") + ". Pick the account the money " +
            (if (lent) "left from" else "came into") + " to keep its balance right."
        2 -> "With an EMI plan, Khutru reminds you of each payment and splits it into principal and interest."
        3 -> "Dates place the payments on the calendar. Today and a month from now are fine if you're unsure."
        else -> "Check it over. You can edit everything except the amount later."
    }
    val ok = when (step) {
        0 -> f.counterparty.isNotBlank()
        1 -> principal != null
        2 -> when (f.planBy) {
            "TENURE" -> rateOk && f.tenure.toIntOrNull() in 1..1200
            "EMI" -> rateOk && (parseMinor(f.emi, f.currency) ?: 0) > 0
            else -> true
        }
        else -> true
    }
    KStepper(
        title = "New loan", steps = steps, current = step, why = why,
        onNext = { if (step == steps.lastIndex) vm.save() else step++ },
        onBack = if (step == 0) null else ({ step-- }),
        onClose = onDone, nextEnabled = ok,
        nextLabel = if (step == steps.lastIndex) "Save loan" else "Next",
        onSkip = when (step) {
            2 -> ({ vm.update { it.copy(planBy = "NONE", interest = InterestType.NONE, rate = "") }; step++ })
            3 -> ({ step++ })
            else -> null
        },
    ) {
        item(key = "step$step") {
            KCard {
                when (step) {
                    0 -> {
                        KChoiceChips(listOf(LoanDirection.BORROWED to "I borrowed", LoanDirection.LENT to "I lent"), f.direction,
                            { dir -> vm.update { it.copy(direction = dir) } })
                        KField(f.counterparty, { v -> vm.update { it.copy(counterparty = v) } }, if (lent) "Lent to" else "Borrowed from",
                            placeholder = if (lent) "Person's name" else "Bank, cooperative or person")
                    }
                    1 -> {
                        KField(f.principal, { v -> vm.update { it.copy(principal = v) } }, "Amount (${f.currency})", number = true)
                        Text(if (lent) "Paid from account" else "Received into / EMIs paid from", style = MaterialTheme.typography.labelLarge)
                        val usable = accounts.filter { it.currency == f.currency }
                        if (usable.isNotEmpty()) AccountChips(usable, f.linkedAccountId) { id ->
                            vm.update { it.copy(linkedAccountId = if (it.linkedAccountId == id) null else id) }
                        } else Text("No account yet: you can link one later.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (f.linkedAccountId != null) KToggleRow(
                            if (lent) "Record the money going out now" else "Record the money coming in now",
                            f.recordDisbursement, { v -> vm.update { it.copy(recordDisbursement = v) } },
                            subtitle = "Turn off if the account balance already includes it",
                        )
                    }
                    2 -> {
                        KChoiceChips(listOf("NONE" to "Whenever", "TENURE" to "EMI by months", "EMI" to "Fixed EMI amount"), f.planBy, { k ->
                            vm.update { if (k == "NONE") it.copy(planBy = k, interest = InterestType.NONE, rate = "") else it.copy(planBy = k) }
                        })
                        if (f.planBy == "NONE") Text("Record repayments whenever they happen, e.g. a friend paying back in parts.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else {
                            KField(f.rate, { v ->
                                vm.update {
                                    it.copy(rate = v, interest = when {
                                        v.isBlank() -> InterestType.NONE
                                        it.interest == InterestType.NONE -> InterestType.REDUCING
                                        else -> it.interest
                                    })
                                }
                            }, "Yearly interest % (blank = none)", number = true)
                            if (f.interest != InterestType.NONE) KChoiceChips(
                                listOf(InterestType.REDUCING to "Reducing balance", InterestType.FLAT to "Flat"), f.interest,
                                { t -> vm.update { it.copy(interest = t) } })
                            if (f.planBy == "TENURE") {
                                KField(f.tenure, { v -> vm.update { it.copy(tenure = v.filter(Char::isDigit).take(4)) } }, "Number of months", number = true)
                                vm.previewEmi()?.let { Text("EMI: " + d.money(it, ccy), style = MaterialTheme.typography.titleMedium) }
                            } else KField(f.emi, { v -> vm.update { it.copy(emi = v) } }, "EMI per month", number = true)
                        }
                    }
                    3 -> {
                        KNavRow("Started on", value = d.date(f.start)) { onPick("start") }
                        if (f.planBy != "NONE") { KDivider(); KNavRow("First EMI on", value = d.date(f.firstDue)) { onPick("due") } }
                    }
                    else -> {
                        @Composable fun line(label: String, value: String) = Row {
                            Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, fontWeight = FontWeight.SemiBold)
                        }
                        line(if (lent) "Lent to" else "Borrowed from", f.counterparty.trim())
                        line("Amount", principal?.let { d.money(it, ccy) } ?: "?")
                        line("Account", accounts.firstOrNull { it.id == f.linkedAccountId }?.name ?: "None")
                        line("Repayment", when (f.planBy) {
                            "TENURE" -> (vm.previewEmi()?.let { d.money(it, ccy) + " × " } ?: "") + "${f.tenure} months"
                            "EMI" -> parseMinor(f.emi, f.currency)?.let { d.money(it, ccy) + " a month" } ?: "Fixed EMI"
                            else -> "Whenever"
                        })
                        if (f.interest != InterestType.NONE) line("Interest", f.rate + "% " + if (f.interest == InterestType.FLAT) "flat" else "reducing")
                        line("Started", d.date(f.start))
                        if (f.planBy != "NONE") line("First EMI", d.date(f.firstDue))
                        f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

// ---------------- detail ----------------

class LoanDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val loanId: String = checkNotNull(handle["id"])
    val view: StateFlow<LoanView?> = c.loans.views.map { l -> l.firstOrNull { it.loan.id == loanId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setClosed(closed: Boolean) = viewModelScope.launch { c.loans.setClosed(loanId, closed) }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { LoanDetailViewModel(container(), createSavedStateHandle()) } } }
}

@Composable
fun LoanDetailScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onPay: (String) -> Unit, vm: LoanDetailViewModel = viewModel(factory = LoanDetailViewModel.Factory)) {
    val v by vm.view.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var showAll by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val loan = v ?: return
    val ccy = d.currency(loan.currency)
    val lent = loan.direction == LoanDirection.LENT
    val closed = loan.loan.closed

    KPage(
        title = loan.loan.counterparty,
        subtitle = (if (lent) "You lent" else "You borrowed") + (if (closed) " · closed" else ""),
        onBack = onBack,
        actions = {
            IconButton(onClick = { onEdit(loan.loan.id) }) { Icon(Icons.Filled.Edit, "Edit loan") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More actions") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (closed) "Reopen loan" else "Mark as closed") },
                        onClick = { menu = false; vm.setClosed(!closed) })
                }
            }
        },
        bottomBar = {
            if (closed) KBottomAction("Reopen loan", { vm.setClosed(false) })
            else KBottomAction(if (lent) "Record repayment" else "Pay EMI / repay", { onPay(loan.loan.id) })
        },
    ) {
        item(key = "summary") {
            KCard {
                val share = (loan.loan.principal - loan.outstanding).coerceAtLeast(0).toDouble() / loan.loan.principal.coerceAtLeast(1)
                Text(if (lent) "Still owed to you" else "Still to repay", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(loan.outstanding, ccy), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { share.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
                Text(d.percent(share) + " repaid of " + d.money(loan.loan.principal, ccy) + " · started " + d.date(loan.loan.startDate),
                    style = MaterialTheme.typography.bodyMedium)
                loan.state?.let { s ->
                    if (s.arrears > 0) Text("Overdue: " + d.money(s.arrears, ccy) + " (${s.overdue.size} EMI)", color = MoneyColors.expense(), fontWeight = FontWeight.SemiBold)
                    else if (!closed) s.nextDue?.let { Text("Next: " + d.money(s.nextDueAmount, ccy) + " on " + d.date(it.dueDate), fontWeight = FontWeight.SemiBold) }
                }
                loan.summary?.let { s ->
                    Text("Interest paid " + d.money(s.paidInterest, ccy) + " · about " + d.money(s.remainingInterest, ccy) + " still to come" +
                        (s.payoffDate?.let { " · ends " + d.date(it) } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (loan.payments.isNotEmpty()) item(key = "payments") {
            KCard {
                KCardTitle("Payments", "${loan.payments.size} so far · " + d.money(loan.payments.sumOf { it.amount }, ccy))
                loan.payments.reversed().forEach { p ->
                    KDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(d.date(p.date), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(d.money(p.amount, ccy), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        loan.state?.let { s ->
            item(key = "schedule") {
                KCard {
                    KCardTitle("EMI schedule", "${s.installmentsCovered} of ${s.plan.size} paid")
                    Row { listOf("#", "Due", "EMI", "Principal", "Interest", "Balance").forEachIndexed { i, h ->
                        Text(h, Modifier.weight(if (i == 0) 0.5f else if (i == 1) 1.4f else 1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    } }
                    // Paid rows, then the next 6: a 10-year loan is 120 rows, too many to scroll past by default.
                    val shown = if (showAll) s.plan else s.plan.filter { it.no <= s.installmentsCovered + 6 }
                    shown.forEach { ins ->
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
                    if (s.plan.size > shown.size || showAll) TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Show less" else "Show all ${s.plan.size} (ends ${d.date(s.plan.last().dueDate)})")
                    }
                }
            }
        }
    }
}
