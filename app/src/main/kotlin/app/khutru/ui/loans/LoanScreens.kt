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
import app.khutru.ui.i18n.t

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
    var showSettled by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    KPage(
        title = t("Loans"),
        onBack = onBack,
        floatingActionButton = {
            if (loans.isNotEmpty()) ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(t("New loan")) })
        },
    ) {
        if (loans.isEmpty()) item(key = "empty") {
            KCard {
                EmptyState(Icons.Filled.Handshake, t("No loans yet"),
                    t("Bank loans with EMIs, or money borrowed from or lent to friends.")) {
                    Button(onClick = onNew) { Text(t("Add a loan")) }
                }
            }
        } else item(key = "totals") {
            KCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(t("You owe"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.money(borrowed, compact = true), style = MaterialTheme.typography.titleLarge, color = MoneyColors.expense(), fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(t("Owed to you"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.money(lent, compact = true), style = MaterialTheme.typography.titleLarge, color = MoneyColors.income(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        // Live loans by direction; settled ones folded at the bottom, newest first.
        val open = loans.filter { !it.loan.closed }
        val settled = loans.filter { it.loan.closed }.sortedByDescending { it.loan.startDate }
        listOf(LoanDirection.BORROWED to t("You owe"), LoanDirection.LENT to t("Owed to you")).forEach { (dir, label) ->
            val group = open.filter { it.direction == dir }
            if (group.isNotEmpty()) {
                item(key = "label-$dir") { app.khutru.ui.components.KSectionLabel(label) }
                items(group, key = { it.loan.id }) { v -> KCard(onClick = { onOpen(v.loan.id) }) { LoanCardBody(v) } }
            }
        }
        if (settled.isNotEmpty()) {
            item(key = "settled-fold") { app.khutru.ui.components.KFoldRow(t("Settled"), settled.size, showSettled) { showSettled = !showSettled } }
            if (showSettled) item(key = "settled") {
                KCard {
                    settled.forEachIndexed { i, v ->
                        if (i > 0) app.khutru.ui.components.KDivider()
                        app.khutru.ui.components.KNavRow(v.loan.counterparty,
                            (if (v.direction == LoanDirection.LENT) t("You lent") else t("You borrowed")) + " · " + d.date(v.loan.startDate),
                            value = d.money(v.loan.principal, d.currency(v.currency), compact = true)) { onOpen(v.loan.id) }
                    }
                }
            }
        }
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
            Text((if (v.direction == LoanDirection.LENT) t("You lent") else t("You borrowed")) + (if (v.loan.closed) " · " + t("Settled") else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(d.money(v.outstanding, ccy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = if (v.direction == LoanDirection.LENT) MoneyColors.income() else MoneyColors.expense())
    }
    LinearProgressIndicator(progress = { share.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
    Text(t("{0} repaid · {1} left of {2}", d.percent(share), d.money(v.outstanding, ccy), d.money(v.loan.principal, ccy, compact = true)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    v.state?.let { s ->
        val next = s.nextDue
        if (s.arrears > 0) Text(t("Overdue: {0}", d.money(s.arrears, ccy)), color = MoneyColors.expense(), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold)
        else if (next != null && !v.loan.closed) Text(t("Next {0} on {1}", d.money(s.nextDueAmount, ccy), d.date(next.dueDate)), style = MaterialTheme.typography.bodyMedium)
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
    /** Fixed premium over the lender's base rate (%), blank for a fixed-rate loan. */
    val premium: String = "",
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
    /** The form as it opened: anything else is an unsaved change (a shown error is not). */
    private var baseline: LoanForm? = null
    fun unsaved(f: LoanForm) = baseline.let { it != null && !f.saved && f.copy(error = null) != it }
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
                    premium = l.premiumBp?.let { app.khutru.data.LoanRates.percent(it) } ?: "",
                    planBy = when { l.tenureMonths != null -> "TENURE"; l.emiAmount != null -> "EMI"; else -> "NONE" },
                    tenure = l.tenureMonths?.toString() ?: "", emi = l.emiAmount?.let(::fmt) ?: "",
                    linkedAccountId = l.linkedAccountId, recordDisbursement = false,
                )
            }
            baseline = _form.value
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
        val premium = if (f.interest == InterestType.NONE || f.premium.isBlank()) null
            else app.khutru.data.LoanRates.bp(f.premium)?.takeIf { it <= rateBp } ?: run { fail("The premium over the base rate must be a % no bigger than the rate"); return null }
        fun ms(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val e = LoanEntity(
            id = f.id, accountId = "", direction = f.direction.name, counterparty = name, principal = principal,
            startDate = ms(f.start), firstDueDate = if (f.planBy == "NONE") null else ms(f.firstDue),
            interestType = f.interest.name, annualRateBp = rateBp, tenureMonths = tenure, emiAmount = emi,
            linkedAccountId = f.linkedAccountId, premiumBp = premium, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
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
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val lent = f.direction == LoanDirection.LENT
    val linked = accounts.firstOrNull { it.id == f.linkedAccountId }
    val optionsSet = listOfNotNull(
        t("Started {0}", d.shortDate(f.start)).takeIf { f.start != LocalDate.now() },
        when (f.interest) {
            InterestType.NONE -> null
            InterestType.REDUCING -> t("{0}% reducing", f.rate.ifBlank { "?" })
            InterestType.FLAT -> t("{0}% flat", f.rate.ifBlank { "?" })
        },
        when (f.planBy) { "TENURE" -> f.tenure.takeIf { it.isNotBlank() }?.let { t("EMI over {0} months", it) }; "EMI" -> t("Fixed EMI"); else -> null },
        linked?.name,
    )

    // A new loan asks one question at a time in front of this page, filling it in as it goes.
    var prompt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (f.isNew) 0 else null) }
    KPage(
        title = if (f.isNew) t("New loan") else t("Edit loan"),
        onBack = onDone,
        unsaved = vm.unsaved(f),
        bottomBar = { KBottomAction(t("Save loan"), vm::save) },
    ) {
        // One list item: the prompt's answers change this form while it is behind the sheet, and an M3 Surface in a lazy
        // item that changes while deactivated crashed Compose ("visitAncestors called on an unattached node").
        item(key = "form") { Column {
            KCard {
                if (f.isNew) KChoiceChips(listOf(LoanDirection.BORROWED to t("I borrowed"), LoanDirection.LENT to t("I lent")), f.direction,
                    { dir -> vm.update { it.copy(direction = dir) } })
                else Text(if (lent) t("You lent") else t("You borrowed"), style = MaterialTheme.typography.labelLarge)
                KField(f.counterparty, { v -> vm.update { it.copy(counterparty = v) } }, if (lent) t("Lent to") else t("Borrowed from"),
                    placeholder = if (lent) t("Person's name") else t("Bank, cooperative or person"))
                if (f.isNew) KField(f.principal, { v -> vm.update { it.copy(principal = v) } }, t("Amount ({0})", f.currency), number = true)
                else Column {
                    Text(t("Amount"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${f.currency} ${f.principal}", style = MaterialTheme.typography.titleMedium)
                    Text(t("Can't be changed after the loan is saved"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                f.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            KMoreOptions(
                title = t("Interest, EMI and account"),
                summary = optionsSet.joinToString(" · "),
                initiallyOpen = !f.isNew && (f.interest != InterestType.NONE || f.planBy != "NONE" || f.linkedAccountId != null),
            ) {
                KNavRow(t("Started on"), value = d.date(f.start)) { pick = "start" }
                KDivider()
                Text(t("Interest"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(InterestType.NONE to t("No interest"), InterestType.REDUCING to t("Reducing balance"), InterestType.FLAT to t("Flat")),
                    f.interest, { ty -> vm.update { it.copy(interest = ty) } })
                if (f.interest != InterestType.NONE) KField(f.rate, { v -> vm.update { it.copy(rate = v) } }, t("Yearly rate %"), number = true,
                    hint = if (f.interest == InterestType.REDUCING) t("Bank loans: interest on the balance still owed") else t("Interest on the full amount for the whole term"))
                if (f.interest != InterestType.NONE) KField(f.premium, { v -> vm.update { it.copy(premium = v) } }, t("Premium over base rate % (optional)"), number = true,
                    hint = t("For a base rate + premium loan, e.g. 3: new base rates can then be typed as the bank publishes them"))
                KDivider()
                Text(t("Repayment"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf("NONE" to t("Whenever"), "TENURE" to t("EMI by months"), "EMI" to t("Fixed EMI amount")), f.planBy,
                    { k -> vm.update { it.copy(planBy = k) } })
                when (f.planBy) {
                    "TENURE" -> {
                        KField(f.tenure, { v -> vm.update { it.copy(tenure = v.filter(Char::isDigit).take(4)) } }, t("Number of months"), number = true)
                        vm.previewEmi()?.let { Text(t("EMI: {0}", d.money(it, d.currency(f.currency))), style = MaterialTheme.typography.titleMedium) }
                    }
                    "EMI" -> KField(f.emi, { v -> vm.update { it.copy(emi = v) } }, t("EMI per month"), number = true)
                    else -> Text(t("Repayments whenever they happen"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (f.planBy != "NONE") KNavRow(t("First EMI on"), value = d.date(f.firstDue)) { pick = "due" }
                KDivider()
                Text(if (lent) t("Paid from account") else t("Received into / EMIs paid from"), style = MaterialTheme.typography.labelLarge)
                AccountChips(accounts.filter { it.currency == f.currency }, f.linkedAccountId) { id -> vm.update { it.copy(linkedAccountId = id) } }
                if (f.isNew && f.linkedAccountId != null) KToggleRow(
                    if (lent) t("Record the money going out now") else t("Record the money coming in now"),
                    f.recordDisbursement, { v -> vm.update { it.copy(recordDisbursement = v) } },
                    subtitle = t("Turn off if the account balance already includes it"),
                )
            }
        } }
    }
    prompt?.let { step ->
        NewLoanPrompt(f, step, accounts, vm, onStep = { prompt = it }, onPick = { pick = it }, onSave = {
            // Not saved (something missing or wrong): close the prompt so the page shows the error.
            scope.launch { vm.save().join(); if (!vm.form.value.saved) prompt = null }
        })
    }
    pick?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else f.firstDue, onDismiss = { pick = null }) { date ->
            vm.update { if (which == "start") it.copy(start = date, firstDue = if (it.firstDue.isAfter(date)) it.firstDue else date.plusMonths(1)) else it.copy(firstDue = date) }
            pick = null
        }
    }
}

/**
 * A new loan, one question at a time in front of the loan page: who, how much, the repayment plan, dates, then a last
 * look to save. Every answer goes into the page's form, so closing the prompt early leaves the page filled in.
 */
@Composable
private fun NewLoanPrompt(f: LoanForm, step: Int, accounts: List<AccountEntity>, vm: EditLoanViewModel,
                          onStep: (Int?) -> Unit, onPick: (String) -> Unit, onSave: () -> Unit) {
    val d = LocalDisplay.current
    val ccy = d.currency(f.currency)
    val lent = f.direction == LoanDirection.LENT
    val principal = parseMinor(f.principal, f.currency)?.takeIf { it > 0 }
    val rateOk = f.interest == InterestType.NONE || f.rate.toBigDecimalOrNull()?.let { it > BigDecimal.ZERO } == true
    // Each question is also the label of the button that leads to it.
    val questions = listOf(t("Who is it with?"), t("Enter amount"), t("Set repayment"), t("Set dates"), t("Check and save"))
    val last = step == questions.lastIndex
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
    app.khutru.ui.components.KPromptSheet(
        question = questions[step],
        primaryLabel = if (last) t("Save loan") else questions[step + 1],
        onPrimary = { if (last) onSave() else onStep(step + 1) },
        onDismiss = { onStep(null) },
        primaryEnabled = ok,
        onSkip = when (step) {
            2 -> ({ vm.update { it.copy(planBy = "NONE", interest = InterestType.NONE, rate = "") }; onStep(step + 1) })
            3 -> ({ onStep(step + 1) })
            else -> null
        },
    ) {
        when (step) {
            0 -> {
                KChoiceChips(listOf(LoanDirection.BORROWED to t("I borrowed"), LoanDirection.LENT to t("I lent")), f.direction,
                    { dir -> vm.update { it.copy(direction = dir) } })
                KField(f.counterparty, { v -> vm.update { it.copy(counterparty = v) } }, if (lent) t("Lent to") else t("Borrowed from"),
                    placeholder = if (lent) t("Person's name") else t("Bank, cooperative or person"))
            }
            1 -> {
                KField(f.principal, { v -> vm.update { it.copy(principal = v) } }, t("Amount ({0})", f.currency), number = true)
                Text(if (lent) t("Paid from account") else t("Received into / EMIs paid from"), style = MaterialTheme.typography.labelLarge)
                val usable = accounts.filter { it.currency == f.currency }
                if (usable.isNotEmpty()) AccountChips(usable, f.linkedAccountId) { id ->
                    vm.update { it.copy(linkedAccountId = if (it.linkedAccountId == id) null else id) }
                } else Text(t("No account yet: you can link one later."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (f.linkedAccountId != null) KToggleRow(
                    if (lent) t("Record the money going out now") else t("Record the money coming in now"),
                    f.recordDisbursement, { v -> vm.update { it.copy(recordDisbursement = v) } },
                    subtitle = t("Turn off if the account balance already includes it"),
                )
            }
            2 -> {
                KChoiceChips(listOf("NONE" to t("Whenever"), "TENURE" to t("EMI by months"), "EMI" to t("Fixed EMI amount")), f.planBy, { k ->
                    vm.update { if (k == "NONE") it.copy(planBy = k, interest = InterestType.NONE, rate = "") else it.copy(planBy = k) }
                })
                if (f.planBy == "NONE") Text(t("Repayments whenever they happen"),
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
                    }, t("Yearly interest % (blank = none)"), number = true)
                    if (f.interest != InterestType.NONE) KChoiceChips(
                        listOf(InterestType.REDUCING to t("Reducing balance"), InterestType.FLAT to t("Flat")), f.interest,
                        { ty -> vm.update { it.copy(interest = ty) } })
                    if (f.planBy == "TENURE") {
                        KField(f.tenure, { v -> vm.update { it.copy(tenure = v.filter(Char::isDigit).take(4)) } }, t("Number of months"), number = true)
                        vm.previewEmi()?.let { Text(t("EMI: {0}", d.money(it, ccy)), style = MaterialTheme.typography.titleMedium) }
                    } else KField(f.emi, { v -> vm.update { it.copy(emi = v) } }, t("EMI per month"), number = true)
                }
            }
            3 -> {
                KNavRow(t("Started on"), value = d.date(f.start)) { onPick("start") }
                if (f.planBy != "NONE") { KDivider(); KNavRow(t("First EMI on"), value = d.date(f.firstDue)) { onPick("due") } }
            }
            else -> {
                @Composable fun line(label: String, value: String) = Row {
                    Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, fontWeight = FontWeight.SemiBold)
                }
                line(if (lent) t("Lent to") else t("Borrowed from"), f.counterparty.trim())
                line(t("Amount"), principal?.let { d.money(it, ccy) } ?: "?")
                line(t("Account"), accounts.firstOrNull { it.id == f.linkedAccountId }?.name ?: t("None"))
                line(t("Repayment"), when (f.planBy) {
                    "TENURE" -> (vm.previewEmi()?.let { d.money(it, ccy) + " × " } ?: "") + t("{0} months", f.tenure)
                    "EMI" -> parseMinor(f.emi, f.currency)?.let { t("{0} a month", d.money(it, ccy)) } ?: t("Fixed EMI")
                    else -> t("Whenever")
                })
                if (f.interest != InterestType.NONE) line(t("Interest"),
                    if (f.interest == InterestType.FLAT) t("{0}% flat", f.rate) else t("{0}% reducing", f.rate))
                line(t("Started"), d.date(f.start))
                if (f.planBy != "NONE") line(t("First EMI"), d.date(f.firstDue))
                f.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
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
    fun setRates(changes: List<app.khutru.core.loan.RateChange>) = viewModelScope.launch { c.loans.setRates(loanId, changes) }
    /** "Add EMI automatically": this loan's EMI from a bank SMS is recorded without asking. */
    val autoEmi: StateFlow<Boolean> = c.settings.autoEmiLoans.map { loanId in it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setAutoEmi(on: Boolean) = viewModelScope.launch { c.settings.setAutoEmi(loanId, on) }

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
    val smsOn = app.khutru.settings.LocalFeatures.current[app.khutru.settings.Feature.SMS]

    KPage(
        title = loan.loan.counterparty,
        subtitle = (if (lent) t("You lent") else t("You borrowed")) + (if (closed) " · " + t("Settled") else ""),
        onBack = onBack,
        actions = {
            IconButton(onClick = { onEdit(loan.loan.id) }) { Icon(Icons.Filled.Edit, t("Edit loan")) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, t("More actions")) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (closed) t("Reopen loan") else t("Mark as settled")) },
                        onClick = { menu = false; vm.setClosed(!closed) })
                }
            }
        },
        bottomBar = {
            if (closed) KBottomAction(t("Reopen loan"), { vm.setClosed(false) })
            else KBottomAction(if (lent) t("Record repayment") else t("Pay EMI / repay"), { onPay(loan.loan.id) })
        },
    ) {
        item(key = "summary") {
            KCard {
                val share = (loan.loan.principal - loan.outstanding).coerceAtLeast(0).toDouble() / loan.loan.principal.coerceAtLeast(1)
                Text(if (lent) t("Still owed to you") else t("Still to repay"), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(loan.outstanding, ccy), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { share.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
                Text(t("{0} repaid of {1} · started {2}", d.percent(share), d.money(loan.loan.principal, ccy), d.date(loan.loan.startDate)),
                    style = MaterialTheme.typography.bodyMedium)
                loan.state?.let { s ->
                    if (s.arrears > 0) Text(t("Overdue: {0} ({1} EMI)", d.money(s.arrears, ccy), s.overdue.size), color = MoneyColors.expense(), fontWeight = FontWeight.SemiBold)
                    else if (!closed) s.nextDue?.let { Text(t("Next: {0} on {1}", d.money(s.nextDueAmount, ccy), d.date(it.dueDate)), fontWeight = FontWeight.SemiBold) }
                }
                loan.summary?.let { s ->
                    // Interest as recorded with the payments when there is any; the schedule's figure otherwise.
                    val paidInterest = loan.paid.sumOf { it.interest }.takeIf { it > 0 } ?: s.paidInterest
                    Text(t("Interest paid {0} · about {1} still to come", d.money(paidInterest, ccy), d.money(s.remainingInterest, ccy)) +
                        (s.payoffDate?.let { " · " + t("ends {0}", d.date(it)) } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // A floating rate moves: each change from its day, so every month's interest uses the rate then in force.
        if (loan.loan.interestType != InterestType.NONE.name) item(key = "rate") { LoanRateCard(loan, vm::setRates) }
        // EMIs the bank takes: recognised in its SMS (with Bank SMS on) and, if wanted, recorded without asking.
        if (!lent && !closed && smsOn) item(key = "auto-emi") {
            val auto by vm.autoEmi.collectAsStateWithLifecycle()
            KCard {
                KToggleRow(t("Add EMI automatically"), auto, vm::setAutoEmi,
                    subtitle = if (loan.loan.linkedAccountId == null) t("Set the account the EMI is taken from (Edit) so the bank's SMS can be matched")
                        else t("When the bank's EMI SMS arrives, record it here without asking"))
            }
        }
        if (loan.paid.isNotEmpty()) item(key = "payments") {
            KCard {
                val interest = loan.paid.sumOf { it.interest }
                KCardTitle(t("Payments"), t("{0} so far · {1}", loan.paid.size, d.money(loan.paid.sumOf { it.total }, ccy)) +
                    (if (interest > 0) " · " + t("interest {0}", d.money(interest, ccy)) else ""))
                loan.paid.reversed().forEach { p ->
                    KDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(d.date(p.date), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Column(horizontalAlignment = Alignment.End) {
                            Text(d.money(p.total, ccy), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            // Principal lowers what is owed; interest is the cost (an expense, or income when lent).
                            if (p.interest > 0) Text(t("Principal {0} · Interest {1}", d.money(p.principal, ccy), d.money(p.interest, ccy)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        loan.state?.let { s ->
            item(key = "schedule") {
                KCard {
                    KCardTitle(t("EMI schedule"), t("{0} of {1} paid", s.installmentsCovered, s.plan.size))
                    Row { listOf("#", t("Due"), t("EMI"), t("Principal"), t("Interest"), t("Balance")).forEachIndexed { i, h ->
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
                                .forEachIndexed { i, cell ->
                                    Text((if (i == 0 && done) "✓" else "") + cell, Modifier.weight(if (i == 0) 0.5f else if (i == 1) 1.4f else 1f),
                                        style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
                                }
                        }
                    }
                    if (s.plan.size > shown.size || showAll) TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) t("Show less") else t("Show all {0} (ends {1})", s.plan.size, d.date(s.plan.last().dueDate)))
                    }
                }
            }
        }
    }
}
