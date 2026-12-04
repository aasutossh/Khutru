package app.khutru.ui.accounts

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.newId
import app.khutru.ui.components.KIcons
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val error: String? = null,
    val saved: Boolean = false,
)

class EditAccountViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private var original: AccountEntity? = null
    private val _form = MutableStateFlow(AccountForm())
    val form = _form.asStateFlow()

    init {
        viewModelScope.launch {
            val a = editId?.let { c.accounts.get(it) }
            original = a
            _form.value = if (a == null) AccountForm(loaded = true) else {
                val ccy = Currencies.find(a.currency) ?: Currencies.NPR
                fun fmt(v: Long?) = v?.toMajorUnits(ccy)?.stripTrailingZeros()?.toPlainString() ?: ""
                AccountForm(true, false, a.id, a.name, a.kind, a.subtype, a.currency, fmt(a.openingBalance), a.locked,
                    a.institution ?: "", a.accountHint ?: "", fmt(a.creditLimit), a.statementDay?.toString() ?: "",
                    a.dueDay?.toString() ?: "", a.archived, notMine = a.excludeFromReports)
            }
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
        c.accounts.save(base.copy(
            name = f.name.trim(), kind = f.kind, subtype = f.subtype, currency = ccy.code,
            // Credit-card opening balance is what you owe, stored as a negative balance.
            openingBalance = if (f.kind == AccountKind.CREDIT_CARD) -kotlin.math.abs(opening) else opening,
            locked = f.locked, institution = f.institution.trim().ifEmpty { null },
            accountHint = f.accountHint.filter { it.isDigit() }.takeLast(4).ifEmpty { null },
            creditLimit = limit, statementDay = day(f.statementDay), dueDay = day(f.dueDay), archived = f.archived,
            excludeFromReports = f.notMine,
        ))
        _form.update { it.copy(saved = true) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditAccountViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditAccountScreen(onDone: () -> Unit, vm: EditAccountViewModel = viewModel(factory = EditAccountViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(if (f.isNew) "New account" else "Edit account") },
            actions = { TextButton(onClick = vm::save) { Text("Save", fontWeight = FontWeight.Bold) } },
        )
    }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(f.name, { v -> vm.update { it.copy(name = v) } }, label = { Text("Name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())

            Text("Type", style = MaterialTheme.typography.labelLarge)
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
                        label = { Text(label) },
                        leadingIcon = { Icon(KIcons.forAccount(k, st), null, Modifier.size(18.dp)) },
                    )
                }
            }

            if (f.subtype != AccountSubtype.CASH) InstitutionField(f.institution) { v -> vm.update { it.copy(institution = v) } }
            if (f.subtype == AccountSubtype.BANK || f.subtype == AccountSubtype.WALLET || f.kind == AccountKind.CREDIT_CARD) {
                OutlinedTextField(f.accountHint, { v -> vm.update { it.copy(accountHint = v) } },
                    label = { Text("Last 4 digits of account (for SMS matching)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            }

            CurrencyField(f.currency) { v -> vm.update { it.copy(currency = v) } }

            OutlinedTextField(f.opening, { v -> vm.update { it.copy(opening = v) } },
                label = { Text(if (f.kind == AccountKind.CREDIT_CARD) "Amount currently owed" else "Opening balance") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())

            if (f.kind == AccountKind.CREDIT_CARD) {
                OutlinedTextField(f.creditLimit, { v -> vm.update { it.copy(creditLimit = v) } }, label = { Text("Credit limit") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(f.statementDay, { v -> vm.update { it.copy(statementDay = v) } }, label = { Text("Statement day") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(f.dueDay, { v -> vm.update { it.copy(dueDay = v) } }, label = { Text("Due day") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
            }

            if (f.kind == AccountKind.NORMAL) {
                ListItem(
                    modifier = Modifier.toggleable(value = f.locked, role = Role.Switch, onValueChange = { v -> vm.update { it.copy(locked = v) } }),
                    headlineContent = { Text("Locked savings") },
                    supportingContent = { Text("Savings you don't spend from (share capital, FD, SSF, CIT).") },
                    trailingContent = { Switch(f.locked, null) },
                )
            }
            ListItem(
                modifier = Modifier.toggleable(value = f.notMine, role = Role.Switch, onValueChange = { v -> vm.update { it.copy(notMine = v) } }),
                headlineContent = { Text("Someone else's money") },
                supportingContent = { Text("An account you look after for a family member. Its entries stay out of your spending, Home, Reports and the forecast; it is listed under \"Held for others\".") },
                trailingContent = { Switch(f.notMine, null) },
            )
            if (!f.isNew) ListItem(
                modifier = Modifier.toggleable(value = f.archived, role = Role.Switch, onValueChange = { v -> vm.update { it.copy(archived = v) } }),
                headlineContent = { Text("Archived") },
                supportingContent = { Text("Hide from lists; history stays in reports.") },
                trailingContent = { Switch(f.archived, null) },
            )
            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstitutionField(value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(value, { onChange(it); open = true }, label = { Text("Bank / wallet / institution") }, singleLine = true,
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
        OutlinedTextField("${c?.code ?: value} — ${c?.name ?: ""}", {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Currencies.all().forEach { cur ->
                DropdownMenuItem(text = { Text("${cur.code} — ${cur.name}") }, onClick = { onChange(cur.code); open = false })
            }
        }
    }
}
