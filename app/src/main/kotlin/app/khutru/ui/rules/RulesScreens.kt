package app.khutru.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import app.khutru.core.money.toMajorUnits
import app.khutru.core.money.toMinorUnits
import app.khutru.core.rules.Actions
import app.khutru.core.rules.Candidate
import app.khutru.core.rules.Conditions
import app.khutru.core.rules.Rule
import app.khutru.core.rules.RuleEngine
import app.khutru.core.sms.Direction
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.RuleEntity
import app.khutru.ui.components.EmptyState
import app.khutru.ui.container
import app.khutru.ui.txn.AccountChips
import app.khutru.ui.txn.CategoryField
import app.khutru.ui.txn.CategoryPickerSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Plain-language summary of a rule: "Contains "bhatbhateni" · money out → Groceries". */
fun describe(r: Rule, cats: Map<String, CategoryEntity>, accs: Map<String, AccountEntity>): String {
    val c = r.conditions; val a = r.actions
    val ccy = Currencies.NPR
    fun rs(x: Long) = "Rs " + x.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
    val whenPart = listOfNotNull(
        c.textContains?.let { "contains \"$it\"" },
        c.direction?.let { if (it == Direction.DEBIT) "money out" else "money in" },
        c.accountId?.let { "in ${accs[it]?.name ?: "an account"}" },
        c.amountMin?.let { "from ${rs(it)}" }, c.amountMax?.let { "up to ${rs(it)}" },
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }
    val thenPart = if (a.ignore == true) "ignore" else listOfNotNull(
        a.setCategory?.let { cats[it]?.name ?: "a category" },
        a.setTitle?.let { "title \"$it\"" },
        a.markTransferTo?.let { "transfer to ${accs[it]?.name ?: "an account"}" },
        a.setAccount?.let { "account ${accs[it]?.name ?: ""}" },
    ).joinToString(", ")
    return "$whenPart → ${thenPart.ifBlank { "nothing" }}"
}

class RulesViewModel(private val c: AppContainer) : ViewModel() {
    val rules = c.rules.rules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun setEnabled(id: String, on: Boolean) = viewModelScope.launch { c.rules.setEnabled(id, on) }
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { RulesViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(onBack: () -> Unit, onEdit: (String?) -> Unit, vm: RulesViewModel = viewModel(factory = RulesViewModel.Factory)) {
    val rules by vm.rules.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val accs by vm.accounts.collectAsStateWithLifecycle()
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val accMap = remember(accs) { accs.associateBy { it.id } }
    Scaffold(
        topBar = { TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Auto-categorise rules") }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { onEdit(null) }, modifier = Modifier.semantics { contentDescription = "New rule" },icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New rule") }) },
    ) { inner ->
        if (rules.isEmpty()) {
            EmptyState(Icons.Filled.AutoFixHigh, "No rules yet",
                "Teach Khutru once: \"SMS or title contains Bhatbhateni → Groceries\", \"contains NEA → Electricity\", " +
                    "or \"contains offer → ignore\". Rules fill in reviewed SMS and suggest a category while you type.",
                Modifier.padding(inner))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text("Checked from top to bottom; the first rule that sets something wins.", Modifier.padding(16.dp, 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(rules, key = { it.first.id }) { (e, r) ->
                ListItem(
                    modifier = Modifier.clickable { onEdit(e.id) },
                    headlineContent = { Text(e.name) },
                    supportingContent = { Text(describe(r, catMap, accMap)) },
                    trailingContent = { Switch(e.enabled, { vm.setEnabled(e.id, it) }, modifier = Modifier.semantics { contentDescription = e.name }) },
                )
            }
        }
    }
}

data class RuleForm(
    val loaded: Boolean = false,
    val id: String? = null,
    val name: String = "",
    val contains: String = "",
    val direction: Direction? = null,
    val accountId: String? = null,
    val min: String = "",
    val max: String = "",
    val categoryId: String? = null,
    val title: String = "",
    val transferTo: String? = null,
    val ignore: Boolean = false,
    val error: String? = null,
    val done: Boolean = false,
)

class RuleEditViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: String? = handle.get<String>("id")
    private val prefill: String? = handle.get<String>("contains")
    private val _form = MutableStateFlow(RuleForm())
    val form: StateFlow<RuleForm> = _form
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many of the last year's captured messages this rule would catch: a quick check before saving. */
    val matches: StateFlow<Int?> = combine(_form, c.db.inbox().observeAll()) { f, items ->
        val rule = toRule(f) ?: return@combine null
        val since = System.currentTimeMillis() - 365L * 86_400_000
        items.filter { it.receivedAt >= since }.count { item ->
            val p = c.capture.decode(item) ?: return@count false
            RuleEngine.matches(Candidate(p.amountMinor, p.direction, merchant = p.merchant, rawText = item.raw, sender = item.sender, institution = p.institution), rule)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            val e = id?.let { c.rules.get(it) }
            if (e == null) { _form.value = RuleForm(loaded = true, contains = prefill.orEmpty()); return@launch }
            val r = c.rules.rules.first().firstOrNull { it.first.id == e.id }?.second ?: return@launch
            fun fmt(x: Long?) = x?.toMajorUnits(Currencies.NPR)?.stripTrailingZeros()?.toPlainString().orEmpty()
            _form.value = RuleForm(true, e.id, e.name, r.conditions.textContains.orEmpty(), r.conditions.direction, r.conditions.accountId,
                fmt(r.conditions.amountMin), fmt(r.conditions.amountMax), r.actions.setCategory, r.actions.setTitle.orEmpty(),
                r.actions.markTransferTo, r.actions.ignore == true)
        }
    }

    fun update(f: (RuleForm) -> RuleForm) = _form.update { f(it).copy(error = null) }

    private fun money(s: String): Long? = s.trim().takeIf { it.isNotEmpty() }?.let { runCatching { BigDecimal(it).toMinorUnits(Currencies.NPR) }.getOrNull() }

    private fun toRule(f: RuleForm): Rule? {
        val cond = Conditions(textContains = f.contains.trim().ifBlank { null }, direction = f.direction, accountId = f.accountId,
            amountMin = money(f.min), amountMax = money(f.max))
        if (cond.textContains == null && cond.amountMin == null && cond.amountMax == null) return null
        return Rule(id = f.id ?: "draft", conditions = cond)
    }

    fun save() = viewModelScope.launch {
        val f = _form.value
        val rule = toRule(f) ?: return@launch update { it.copy(error = "Add the words to look for (or an amount range)") }
        if (!f.ignore && f.categoryId == null && f.title.isBlank() && f.transferTo == null)
            return@launch update { it.copy(error = "Choose what the rule does: a category, a title, a transfer or ignore") }
        val actions = if (f.ignore) Actions(ignore = true) else Actions(setCategory = f.categoryId.takeIf { f.transferTo == null },
            setTitle = f.title.trim().ifBlank { null }, markTransferTo = f.transferTo)
        val name = f.name.trim().ifBlank { rule.conditions.textContains?.replaceFirstChar { it.uppercase() } ?: "Amount rule" }
        c.rules.save(f.id, name, rule.conditions, actions)
        _form.update { it.copy(done = true) }
    }

    fun delete() = viewModelScope.launch {
        val id = _form.value.id ?: return@launch
        c.rules.delete(id)
        _form.update { it.copy(done = true) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { RuleEditViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRuleScreen(onDone: () -> Unit, vm: RuleEditViewModel = viewModel(factory = RuleEditViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val accs by vm.accounts.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    var pickCategory by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (f.done) { androidx.compose.runtime.LaunchedEffect(Unit) { onDone() }; return }
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val everyday = accs.filter { !it.archived && it.kind != AccountKind.LOAN }
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(if (f.id == null) "New rule" else "Edit rule") },
            actions = { TextButton(onClick = vm::save) { Text("Save") } })
    }) { inner ->
        if (!f.loaded) return@Scaffold
        Column(Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("When", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(f.contains, { v -> vm.update { it.copy(contains = v) } }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("SMS or title contains") }, placeholder = { Text("e.g. Bhatbhateni, NEA, Daraz") })
            val dirs = listOf(null to "Any", Direction.DEBIT to "Money out", Direction.CREDIT to "Money in")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                dirs.forEachIndexed { i, (d, label) ->
                    SegmentedButton(f.direction == d, { vm.update { it.copy(direction = d) } }, SegmentedButtonDefaults.itemShape(i, dirs.size)) { Text(label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(f.min, { v -> vm.update { it.copy(min = v) } }, Modifier.weight(1f), singleLine = true, label = { Text("From Rs (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(f.max, { v -> vm.update { it.copy(max = v) } }, Modifier.weight(1f), singleLine = true, label = { Text("Up to Rs") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            Text("Only in account", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(f.accountId == null, { vm.update { it.copy(accountId = null) } }, label = { Text("Any account") })
            }
            AccountChips(everyday, f.accountId) { id -> vm.update { it.copy(accountId = if (it.accountId == id) null else id) } }
            matches?.let { n ->
                Text(if (n == 0) "Matches none of the last year's captured messages." else "Matches $n of the last year's captured messages.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Spacer(Modifier.height(4.dp))
            Text("Then", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().toggleable(value = f.ignore, role = Role.Switch, onValueChange = { v -> vm.update { it.copy(ignore = v) } }), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ignore these messages")
                    Text("Filed as dismissed (search still finds them): offers, OTPs, failed payments.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(f.ignore, null)
            }
            if (!f.ignore) {
                if (f.transferTo == null) {
                    Text("Category", style = MaterialTheme.typography.labelLarge)
                    CategoryField(f.categoryId?.let { catMap[it] }, catMap) { pickCategory = true }
                }
                OutlinedTextField(f.title, { v -> vm.update { it.copy(title = v) } }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Title (optional)") }, placeholder = { Text("e.g. Groceries at Bhatbhateni") })
                Text("Or treat as a transfer to", style = MaterialTheme.typography.labelLarge)
                AccountChips(everyday, f.transferTo) { id -> vm.update { it.copy(transferTo = if (it.transferTo == id) null else id) } }
                Text("For money moving between your own accounts, e.g. \"contains eSewa load\" → transfer to eSewa.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(f.name, { v -> vm.update { it.copy(name = v) } }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Rule name (optional)") })
            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (f.id != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete rule", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (pickCategory) CategoryPickerSheet(
        categories = cats.filter { it.type == (if (f.direction == Direction.CREDIT) CategoryType.INCOME else CategoryType.EXPENSE) && !it.archived },
        onDismiss = { pickCategory = false },
        onPick = { id -> vm.update { it.copy(categoryId = id) }; pickCategory = false },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this rule?") },
        text = { Text("Entries it already filled in stay as they are.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
