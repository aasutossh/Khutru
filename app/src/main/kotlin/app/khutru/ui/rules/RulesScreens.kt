package app.khutru.ui.rules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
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
    KPage(
        title = "Auto-categorise",
        onBack = onBack,
        subtitle = "Khutru files matching SMS and entries for you.",
        floatingActionButton = {
            if (rules.isNotEmpty()) ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New rule") })
        },
    ) {
        if (rules.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.AutoFixHigh, "No rules yet",
                        "Teach Khutru once, for example: when the SMS says \"Bhatbhateni\", put it in Groceries.") {
                        Button(onClick = { onEdit(null) }, Modifier.heightIn(min = 48.dp)) { Text("Add a rule") }
                    }
                }
            }
            return@KPage
        }
        item(key = "rules") {
            KCard {
                KCardTitle("Your rules", "Checked from the top; the first one that matches wins.")
                rules.forEachIndexed { i, (e, r) ->
                    if (i > 0) KDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onEdit(e.id) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (e.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (e.enabled) describe(r, catMap, accMap) else "Off · " + describe(r, catMap, accMap),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Switch(e.enabled, { vm.setEnabled(e.id, it) },
                            Modifier.padding(start = 12.dp).semantics { contentDescription = "Use rule ${e.name}" })
                    }
                }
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
    val accMap = remember(accs) { accs.associateBy { it.id } }
    val everyday = accs.filter { !it.archived && it.kind != AccountKind.LOAN }
    var menu by remember { mutableStateOf(false) }
    KPage(
        title = if (f.id == null) "New rule" else "Edit rule",
        onBack = onDone,
        actions = {
            if (f.id != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More actions") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Delete rule", color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; confirmDelete = true })
                }
            }
        },
        bottomBar = { if (f.loaded) KBottomAction("Save rule", vm::save) },
    ) {
        if (!f.loaded) return@KPage
        item(key = "main") {
            KCard {
                KField(f.contains, { v -> vm.update { it.copy(contains = v) } }, "When the SMS or title contains",
                    placeholder = "e.g. Bhatbhateni, NEA, Daraz",
                    hint = matches?.let { n ->
                        if (n == 0) "No message from the last year matches yet" else "Matches $n ${if (n == 1) "message" else "messages"} from the last year"
                    })
                when {
                    f.ignore -> RuleNote("These messages will be ignored.")
                    f.transferTo != null -> RuleNote("Recorded as a transfer to ${accMap[f.transferTo]?.name ?: "an account"}.")
                    else -> {
                        Text("Put it in", style = MaterialTheme.typography.labelLarge)
                        CategoryField(f.categoryId?.let { catMap[it] }, catMap) { pickCategory = true }
                        KField(f.title, { v -> vm.update { it.copy(title = v) } }, "Also set the title (optional)",
                            placeholder = "e.g. Groceries at Bhatbhateni")
                    }
                }
                f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "more") {
            val summary = listOfNotNull(
                f.direction?.let { if (it == Direction.DEBIT) "Money out only" else "Money in only" },
                amountRange(f.min, f.max),
                f.accountId?.let { "Only ${accMap[it]?.name ?: "one account"}" },
                f.transferTo?.let { "Transfer to ${accMap[it]?.name ?: "an account"}" },
                "Ignored".takeIf { f.ignore },
                f.name.trim().takeIf { it.isNotEmpty() }?.let { "Named \"$it\"" },
            )
            KMoreOptions(
                summary = summary.joinToString(" · ").ifEmpty { "Money in or out, amount, account, transfer, ignore" },
                initiallyOpen = f.id != null && summary.isNotEmpty(),
            ) {
                Text("Money in or out", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(null to "Either", Direction.DEBIT to "Money out", Direction.CREDIT to "Money in"), f.direction,
                    { d -> vm.update { it.copy(direction = d) } })
                Text("Amount", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KField(f.min, { v -> vm.update { it.copy(min = v) } }, "From Rs", Modifier.weight(1f), number = true)
                    KField(f.max, { v -> vm.update { it.copy(max = v) } }, "Up to Rs", Modifier.weight(1f), number = true)
                }
                Text("Only from this account", style = MaterialTheme.typography.labelLarge)
                FilterChip(f.accountId == null, { vm.update { it.copy(accountId = null) } }, label = { Text("Any account") })
                AccountChips(everyday, f.accountId) { id -> vm.update { it.copy(accountId = if (it.accountId == id) null else id) } }
                KDivider()
                Text("Treat as a transfer to", style = MaterialTheme.typography.labelLarge)
                AccountChips(everyday, f.transferTo) { id -> vm.update { it.copy(transferTo = if (it.transferTo == id) null else id) } }
                Text("For money moving between your own accounts, like an eSewa load.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KDivider()
                KToggleRow("Ignore these messages", f.ignore, { v -> vm.update { it.copy(ignore = v) } },
                    subtitle = "For offers, OTPs and failed payments. Search still finds them.")
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, "Rule name", hint = "Shown in your list of rules")
            }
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
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/** Replaces the category field when a More option (transfer, ignore) decides what the rule does. */
@Composable
private fun RuleNote(text: String) {
    Text("$text Change it under More options.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun amountRange(min: String, max: String): String? {
    val a = min.trim(); val b = max.trim()
    return when {
        a.isNotEmpty() && b.isNotEmpty() -> "Rs $a – $b"
        a.isNotEmpty() -> "From Rs $a"
        b.isNotEmpty() -> "Up to Rs $b"
        else -> null
    }
}
