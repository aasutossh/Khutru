package app.khutru.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.newId
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KField
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.khutru.ui.i18n.t

/** Preset institutions; free text is also allowed. */
val INSTITUTIONS = listOf(
    "NIC Asia Bank", "NIMB (Nepal Investment Mega Bank)", "Global IME Bank", "Nabil Bank", "Nepal Bank", "NMB Bank",
    "Siddhartha Bank", "Everest Bank", "Laxmi Sunrise Bank", "Himalayan Bank", "Prabhu Bank", "Kumari Bank",
    "Sanima Bank", "Machhapuchchhre Bank", "Prime Commercial Bank", "Citizens Bank", "Agricultural Development Bank",
    "Rastriya Banijya Bank", "Standard Chartered Nepal", "eSewa", "Khalti", "Social Security Fund (SSF)",
    "Citizen Investment Trust (CIT)", "Employees Provident Fund (EPF)", "Cooperative",
)

data class AccountForm(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val id: String = newId(),
    val name: String = "",
    val kind: AccountKind = AccountKind.NORMAL,
    val subtype: AccountSubtype = AccountSubtype.CASH,
    val currency: String = "NPR",
    val opening: String = "",
    val locked: Boolean = false,
    val institution: String = "",
    val accountHint: String = "",
    val creditLimit: String = "",
    val statementDay: String = "",
    val dueDay: String = "",
    val archived: Boolean = false,
    /** Money looked after for someone else (a family member's account): kept out of your spending and reports. */
    val notMine: Boolean = false,
    /** This phone's default account (kept on the phone: each family member picks their own). */
    val isDefault: Boolean = false,
    /** A family member's account shared with me: [inMyTotals] counts it in my totals (kept on the phone). */
    val sharedWithMe: Boolean = false,
    val inMyTotals: Boolean = false,
    /** Whose money it is (a person, synced to everyone); null: the account owner's. */
    val holder: String? = null,
    val error: String? = null,
    val saved: Boolean = false,
)

class EditAccountViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private var original: AccountEntity? = null
    private val _form = MutableStateFlow(AccountForm())
    val form = _form.asStateFlow()
    /** People an account can be held for ("Whose money"). */
    val people = c.people.people.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    /** The form as it opened: anything else is an unsaved change (a shown error is not). */
    private var baseline: AccountForm? = null
    fun unsaved(f: AccountForm) = baseline.let { it != null && !f.saved && f.copy(error = null) != it }

    init {
        viewModelScope.launch {
            val a = editId?.let { c.accounts.get(it) }
            original = a
            _form.value = if (a == null) AccountForm(loaded = true) else {
                val ccy = Currencies.find(a.currency) ?: Currencies.NPR
                fun fmt(v: Long?) = v?.toMajorUnits(ccy)?.stripTrailingZeros()?.toPlainString() ?: ""
                AccountForm(true, false, a.id, a.name, a.kind, a.subtype, a.currency, fmt(a.openingBalance), a.locked,
                    a.institution ?: "", a.accountHint ?: "", fmt(a.creditLimit), a.statementDay?.toString() ?: "",
                    a.dueDay?.toString() ?: "", a.archived, notMine = a.excludeFromReports,
                    isDefault = c.settings.defaultAccountId.first() == a.id,
                    sharedWithMe = a.id !in c.accounts.mineIds.first(), inMyTotals = a.id in c.settings.sharedInTotals.first(),
                    holder = a.holderPersonId)
            }
            baseline = _form.value
        }
    }

    fun update(f: (AccountForm) -> AccountForm) = _form.update { f(it).copy(error = null) }

    fun save() = viewModelScope.launch {
        val f = _form.value
        if (f.name.isBlank()) return@launch _form.update { it.copy(error = "Give the account a name") }
        val ccy = Currencies.find(f.currency) ?: Currencies.NPR
        val opening = if (f.opening.isBlank()) 0L else MoneyParser.parse(f.opening, ccy)
            ?: return@launch _form.update { it.copy(error = "Opening balance is not a number") }
        val limit = if (f.kind == AccountKind.CREDIT_CARD && f.creditLimit.isNotBlank())
            MoneyParser.parse(f.creditLimit, ccy) ?: return@launch _form.update { it.copy(error = "Credit limit is not a number") } else null
        fun day(s: String) = s.toIntOrNull()?.takeIf { it in 1..31 }
        val base = original ?: AccountEntity(id = f.id, ownerId = "", name = "", createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")
        // Only the phone-only switches changed: the account itself is not touched (nor synced).
        fun shared(x: AccountForm) = x.copy(isDefault = false, inMyTotals = false, error = null)
        val accountChanged = original == null || baseline?.let { shared(it) != shared(f) } != false
        if (accountChanged) c.accounts.save(base.copy(
            name = f.name.trim(), kind = f.kind, subtype = f.subtype, currency = ccy.code,
            // Credit-card opening balance is what you owe, stored as a negative balance.
            openingBalance = if (f.kind == AccountKind.CREDIT_CARD) -kotlin.math.abs(opening) else opening,
            locked = f.locked, institution = f.institution.trim().ifEmpty { null },
            accountHint = f.accountHint.filter { it.isDigit() }.takeLast(4).ifEmpty { null },
            creditLimit = limit, statementDay = day(f.statementDay), dueDay = day(f.dueDay), archived = f.archived,
            excludeFromReports = f.notMine, holderPersonId = f.holder,
        ))
        // Phone-only choices: never synced, so each family member keeps their own.
        val wasDefault = c.settings.defaultAccountId.first() == f.id
        if (f.isDefault && !wasDefault) c.settings.setDefaultAccountId(f.id)
        else if (!f.isDefault && wasDefault) c.settings.setDefaultAccountId(null)
        if (f.sharedWithMe) c.settings.setSharedInTotals(f.id, f.inMyTotals)
        _form.update { it.copy(saved = true) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditAccountViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditAccountScreen(onDone: () -> Unit, vm: EditAccountViewModel = viewModel(factory = EditAccountViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val card = f.kind == AccountKind.CREDIT_CARD
    val hasDigits = f.subtype == AccountSubtype.BANK || f.subtype == AccountSubtype.WALLET || card
    val optionsSet = listOfNotNull(
        f.institution.takeIf { it.isNotBlank() && f.subtype != AccountSubtype.CASH },
        f.accountHint.takeIf { it.isNotBlank() && hasDigits }?.let { "SMS ••" + it.takeLast(4) },
        f.currency.takeIf { it != d.settings.homeCurrency },
        f.creditLimit.takeIf { card && it.isNotBlank() }?.let { t("Limit {0}", it) },
        f.dueDay.takeIf { card && it.isNotBlank() }?.let { t("Due day {0}", it) },
        t("Locked").takeIf { f.locked && f.kind == AccountKind.NORMAL },
        t("Someone else's money").takeIf { f.notMine },
        t("Archived").takeIf { f.archived },
    )

    KPage(
        title = if (f.isNew) t("New account") else t("Edit account"),
        onBack = onDone,
        unsaved = vm.unsaved(f),
        bottomBar = { KBottomAction(if (f.isNew) t("Add account") else t("Save account"), vm::save) },
    ) {
        item(key = "main") {
            KCard {
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, t("Name"), placeholder = t("e.g. Wallet cash, NIC Asia savings"))
                Text(t("Type"), style = MaterialTheme.typography.labelLarge)
                AccountTypeChips(f, vm)
                KField(f.opening, { v -> vm.update { it.copy(opening = v) } },
                    when { card -> t("Amount currently owed"); f.isNew -> t("Balance right now"); else -> t("Opening balance") }, number = true,
                    hint = when { card -> null; f.isNew -> t("What it holds today; leave empty for 0"); else -> t("The balance before your first entry") })
                f.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "mine") {
            val people by vm.people.collectAsStateWithLifecycle()
            KCard {
                if (people.size > 1 || f.holder != null) {
                    Text(t("Whose money"), style = MaterialTheme.typography.labelLarge)
                    app.khutru.ui.components.KChoiceChips(listOf<Pair<String?, String>>(null to t("Account owner")) + people.map { it.id to it.name },
                        f.holder, { v -> vm.update { it.copy(holder = v) } })
                    Text(t("Their phone lists it first, picks it for new entries and counts it in their total. Everyone else leaves it out of theirs."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                KToggleRow(t("Default account"), f.isDefault, { v -> vm.update { it.copy(isDefault = v) } },
                    subtitle = t("Picked first for your new entries and listed first everywhere. Just for you, on this phone."))
                if (f.sharedWithMe) KToggleRow(t("Count in my totals"), f.inMyTotals, { v -> vm.update { it.copy(inMyTotals = v) } },
                    subtitle = t("Someone else's money: it stays out of your total unless you turn this on. Just for you, on this phone."))
            }
        }
        item(key = "more") {
            KMoreOptions(summary = optionsSet.joinToString(" · "), initiallyOpen = !f.isNew && optionsSet.isNotEmpty()) {
                if (f.subtype != AccountSubtype.CASH) InstitutionField(f.institution) { v -> vm.update { it.copy(institution = v) } }
                if (hasDigits) KField(f.accountHint, { v -> vm.update { it.copy(accountHint = v) } }, t("Last 4 digits of the account"),
                    hint = t("Lets Khutru match bank SMS to this account"), number = true)
                CurrencyField(f.currency) { v -> vm.update { it.copy(currency = v) } }
                if (card) {
                    KField(f.creditLimit, { v -> vm.update { it.copy(creditLimit = v) } }, t("Credit limit"), number = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KField(f.statementDay, { v -> vm.update { it.copy(statementDay = v) } }, t("Statement day"), Modifier.weight(1f), number = true)
                        KField(f.dueDay, { v -> vm.update { it.copy(dueDay = v) } }, t("Due day"), Modifier.weight(1f), number = true)
                    }
                }
                if (f.kind == AccountKind.NORMAL) KToggleRow(t("Locked savings"), f.locked, { v -> vm.update { it.copy(locked = v) } },
                    subtitle = t("Money you don't spend from: share capital, FD, SSF, CIT"))
                KToggleRow(t("Someone else's money"), f.notMine, { v -> vm.update { it.copy(notMine = v) } },
                    subtitle = t("Kept for a family member: left out of your spending, Home and reports"))
                if (!f.isNew) KToggleRow(t("Archived"), f.archived, { v -> vm.update { it.copy(archived = v) } },
                    subtitle = t("Hidden from lists; history stays in reports"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountTypeChips(f: AccountForm, vm: EditAccountViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val kinds = listOf(
            Triple(AccountKind.NORMAL, AccountSubtype.CASH, "Cash"),
            Triple(AccountKind.NORMAL, AccountSubtype.BANK, "Bank"),
            Triple(AccountKind.NORMAL, AccountSubtype.WALLET, "Wallet"),
            Triple(AccountKind.NORMAL, AccountSubtype.COOPERATIVE, "Cooperative"),
            Triple(AccountKind.NORMAL, AccountSubtype.RETIREMENT_FUND, "SSF / CIT / EPF"),
            Triple(AccountKind.NORMAL, AccountSubtype.FIXED_DEPOSIT, "Fixed deposit"),
            Triple(AccountKind.CREDIT_CARD, AccountSubtype.OTHER, "Credit card"),
            Triple(AccountKind.NORMAL, AccountSubtype.OTHER, "Other"),
        ).filter { it.second != AccountSubtype.RETIREMENT_FUND || app.khutru.settings.LocalFeatures.current[app.khutru.settings.Feature.SALARY] || f.subtype == AccountSubtype.RETIREMENT_FUND }
        kinds.forEach { (k, st, label) ->
            FilterChip(
                selected = f.kind == k && f.subtype == st,
                onClick = { vm.update { it.copy(kind = k, subtype = st,
                    locked = st == AccountSubtype.RETIREMENT_FUND || st == AccountSubtype.FIXED_DEPOSIT || (it.locked && k == AccountKind.NORMAL)) } },
                label = { Text(t(label)) },
                leadingIcon = { Icon(KIcons.forAccount(k, st), null, Modifier.size(18.dp)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstitutionField(value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(value, { onChange(it); open = true }, label = { Text(t("Bank / wallet / institution")) }, singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable))
        val matches = INSTITUTIONS.filter { value.isBlank() || it.contains(value, ignoreCase = true) }
        ExposedDropdownMenu(expanded = open && matches.isNotEmpty(), onDismissRequest = { open = false }) {
            matches.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { onChange(m); open = false }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurrencyField(value: String, label: String = "Currency", modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        val c = Currencies.find(value)
        OutlinedTextField("${c?.code ?: value} — ${c?.name ?: ""}", {}, readOnly = true, label = { Text(t(label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Currencies.all().forEach { cur ->
                DropdownMenuItem(text = { Text("${cur.code} — ${cur.name}") }, onClick = { onChange(cur.code); open = false })
            }
        }
    }
}
