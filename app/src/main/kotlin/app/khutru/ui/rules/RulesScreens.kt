package app.khutru.ui.rules

import app.khutru.ui.components.cardRow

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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import app.khutru.ui.txn.AccountChips
import app.khutru.ui.txn.CategoryField
import app.khutru.ui.txn.CategoryPickerSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Plain-language summary of a rule: "Contains "bhatbhateni" · money out → Groceries". */
fun describe(r: Rule, cats: Map<String, CategoryEntity>, accs: Map<String, AccountEntity>, loans: Map<String, String> = emptyMap()): String {
    val c = r.conditions; val a = r.actions
    val ccy = Currencies.NPR
    fun rs(x: Long) = t("Rs {0}", x.toMajorUnits(ccy).stripTrailingZeros().toPlainString())
    val whenPart = listOfNotNull(
        c.textContains?.let { t("contains \"{0}\"", it) },
        c.direction?.let { if (it == Direction.DEBIT) t("money out") else t("money in") },
        c.accountId?.let { t("in {0}", accs[it]?.name ?: t("an account")) },
        c.amountMin?.let { t("from {0}", rs(it)) }, c.amountMax?.let { t("up to {0}", rs(it)) },
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }
    val thenPart = if (a.ignore == true) t("ignore") else listOfNotNull(
        a.setCategory?.let { cats[it]?.name ?: t("a category") },
        a.setTitle?.let { t("title \"{0}\"", it) },
        a.markTransferTo?.let { t("transfer to {0}", accs[it]?.name ?: t("an account")) },
        a.setAccount?.let { t("account {0}", accs[it]?.name ?: "") },
        a.loanPayment?.let { part -> t(loanPartLabel(part)) + (a.loanId?.let { " · " + (loans[it] ?: t("a loan")) } ?: "") },
    ).joinToString(", ")
    return "$whenPart → ${thenPart.ifBlank { t("nothing") }}"
}

class RulesViewModel(private val c: AppContainer) : ViewModel() {
    val rules = c.rules.rules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun setEnabled(id: String, on: Boolean) = viewModelScope.launch { c.rules.setEnabled(id, on) }
    /** Built-in recognitions switched off. */
    val builtinOff = c.settings.builtinHintsOff.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun setBuiltin(name: String, on: Boolean) = viewModelScope.launch { c.settings.setBuiltinHint(name, on) }
    val loans = c.loans.views.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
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
    val off by vm.builtinOff.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val loanNames = remember(loans) { loans.associate { it.loan.id to it.loan.counterparty } }
    KPage(
        title = t("Auto-categorise"),
        onBack = onBack,
        floatingActionButton = {
            if (rules.isNotEmpty()) ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(t("New rule")) })
        },
    ) {
        if (rules.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.AutoFixHigh, t("No rules yet"),
                        t("For example: SMS that say \"Bhatbhateni\" go to Groceries.")) {
                        Button(onClick = { onEdit(null) }, Modifier.heightIn(min = 48.dp)) { Text(t("Add a rule")) }
                    }
                }
            }
        }
        if (rules.isNotEmpty()) item(key = "rules") {
            KCard {
                KCardTitle(t("Your rules"), t("First match wins, from the top"))
                rules.forEachIndexed { i, (e, r) ->
                    if (i > 0) KDivider()
                    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 56.dp).clickable { onEdit(e.id) }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (e.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (e.enabled) describe(r, catMap, accMap, loanNames) else t("Off · {0}", describe(r, catMap, accMap, loanNames)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Switch(e.enabled, { vm.setEnabled(e.id, it) },
                            Modifier.padding(start = 12.dp).semantics { contentDescription = t("Use rule {0}", e.name) })
                    }
                }
            }
        }
        // What the app already knows from bank wording, as templates: each can be switched off (your rules still run first).
        // Folded: most people never change these, so they do not push your own rules off the screen.
        item(key = "builtin") {
            val all = app.khutru.core.sms.RemarkHints.Builtin.entries
            val offCount = all.count { it.name in off }
            app.khutru.ui.components.KMoreOptions(title = t("Built-in recognition"),
                summary = if (offCount == 0) t("All {0} on", all.size) else t("{0} on · {1} off", all.size - offCount, offCount)) {
                Text(t("What Khutru reads from bank messages by itself. Your rules come first."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                all.forEachIndexed { i, b ->
                    if (i > 0) KDivider()
                    val on = b.name !in off
                    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 56.dp).clickable { vm.setBuiltin(b.name, !on) }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t(b.title), style = MaterialTheme.typography.bodyLarge,
                                color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(t("e.g. {0}", b.example), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(on, { vm.setBuiltin(b.name, it) }, Modifier.padding(start = 12.dp).semantics { contentDescription = t(b.title) })
                    }
                }
                Text(t("Applies to messages that arrive from now on."), Modifier.padding(start = 4.dp, top = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    /** "This pays a loan": which part, and which loan (null = worked out from the account and amount). */
    val loanPart: app.khutru.core.rules.LoanPart? = null,
    val loanId: String? = null,
    val error: String? = null,
    val done: Boolean = false,
)

class RuleEditViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: String? = handle.get<String>("id")
    private val prefill: String? = handle.get<String>("contains")
    private val _form = MutableStateFlow(RuleForm())
    val form: StateFlow<RuleForm> = _form
    /** The form as it opened: anything else is an unsaved change (a shown error is not). */
    private var baseline: RuleForm? = null
    fun unsaved(f: RuleForm) = baseline.let { it != null && !f.done && f.copy(error = null) != it }
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Open loans you borrowed: what a "This pays a loan" rule can point at. */
    val loans = c.loans.views.map { l -> l.filter { !it.loan.closed && it.loan.direction == "BORROWED" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
            if (e == null) { _form.value = RuleForm(loaded = true, contains = prefill.orEmpty()); baseline = _form.value; return@launch }
            val r = c.rules.rules.first().firstOrNull { it.first.id == e.id }?.second ?: return@launch
            fun fmt(x: Long?) = x?.toMajorUnits(Currencies.NPR)?.stripTrailingZeros()?.toPlainString().orEmpty()
            _form.value = RuleForm(true, e.id, e.name, r.conditions.textContains.orEmpty(), r.conditions.direction, r.conditions.accountId,
                fmt(r.conditions.amountMin), fmt(r.conditions.amountMax), r.actions.setCategory, r.actions.setTitle.orEmpty(),
                r.actions.markTransferTo, r.actions.ignore == true, r.actions.loanPayment, r.actions.loanId)
            baseline = _form.value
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
        val rule = toRule(f) ?: return@launch update { it.copy(error = t("Add the words to look for (or an amount range)")) }
        if (!f.ignore && f.categoryId == null && f.title.isBlank() && f.transferTo == null && f.loanPart == null)
            return@launch update { it.copy(error = t("Choose what the rule does: a category, a title, a transfer, a loan payment or ignore")) }
        val actions = when {
            f.ignore -> Actions(ignore = true)
            // A loan payment decides the whole entry (principal / interest of the loan): no category or transfer with it.
            f.loanPart != null -> Actions(loanPayment = f.loanPart, loanId = f.loanId, setTitle = f.title.trim().ifBlank { null })
            else -> Actions(setCategory = f.categoryId.takeIf { f.transferTo == null },
                setTitle = f.title.trim().ifBlank { null }, markTransferTo = f.transferTo)
        }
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
    val loans by vm.loans.collectAsStateWithLifecycle()
    var pickCategory by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (f.done) { androidx.compose.runtime.LaunchedEffect(Unit) { onDone() }; return }
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val accMap = remember(accs) { accs.associateBy { it.id } }
    val everyday = accs.filter { !it.archived && it.kind != AccountKind.LOAN }
    var menu by remember { mutableStateOf(false) }
    KPage(
        title = if (f.id == null) t("New rule") else t("Edit rule"),
        onBack = onDone,
        unsaved = vm.unsaved(f),
        actions = {
            if (f.id != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, t("More actions")) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(t("Delete rule"), color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; confirmDelete = true })
                }
            }
        },
        bottomBar = { if (f.loaded) KBottomAction(t("Save rule"), vm::save) },
    ) {
        if (!f.loaded) return@KPage
        item(key = "main") {
            KCard {
                KField(f.contains, { v -> vm.update { it.copy(contains = v) } }, t("When the SMS or title contains"),
                    placeholder = t("e.g. Bhatbhateni, NEA, Daraz"),
                    hint = matches?.let { n ->
                        if (n == 0) t("No message from the last year matches yet") else tCount(n, "Matches {0} message from the last year", "Matches {0} messages from the last year")
                    })
                when {
                    f.ignore -> RuleNote(t("These messages will be ignored."))
                    f.loanPart != null -> RuleNote(t("Recorded as {0} of {1}.", t(loanPartLabel(f.loanPart!!)).lowercase(),
                        f.loanId?.let { id -> loans.firstOrNull { it.loan.id == id }?.loan?.counterparty } ?: t("the loan paid from that account")))
                    f.transferTo != null -> RuleNote(t("Recorded as a transfer to {0}.", accMap[f.transferTo]?.name ?: t("an account")))
                    else -> {
                        Text(t("Put it in"), style = MaterialTheme.typography.labelLarge)
                        CategoryField(f.categoryId?.let { catMap[it] }, catMap) { pickCategory = true }
                        KField(f.title, { v -> vm.update { it.copy(title = v) } }, t("Also set the title (optional)"),
                            placeholder = t("e.g. Groceries at Bhatbhateni"))
                    }
                }
                f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "more") {
            val summary = listOfNotNull(
                f.direction?.let { if (it == Direction.DEBIT) t("Money out only") else t("Money in only") },
                amountRange(f.min, f.max),
                f.accountId?.let { t("Only {0}", accMap[it]?.name ?: t("one account")) },
                f.transferTo?.let { t("Transfer to {0}", accMap[it]?.name ?: t("an account")) },
                f.loanPart?.let { t(loanPartLabel(it)) },
                t("Ignored").takeIf { f.ignore },
                f.name.trim().takeIf { it.isNotEmpty() }?.let { t("Named \"{0}\"", it) },
            )
            KMoreOptions(
                summary = summary.joinToString(" · ").ifEmpty { t("Money in or out, amount, account, transfer, ignore") },
                initiallyOpen = f.id != null && summary.isNotEmpty(),
            ) {
                Text(t("Money in or out"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(null to t("Either"), Direction.DEBIT to t("Money out"), Direction.CREDIT to t("Money in")), f.direction,
                    { d -> vm.update { it.copy(direction = d) } })
                Text(t("Amount"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KField(f.min, { v -> vm.update { it.copy(min = v) } }, t("From Rs"), Modifier.weight(1f), number = true)
                    KField(f.max, { v -> vm.update { it.copy(max = v) } }, t("Up to Rs"), Modifier.weight(1f), number = true)
                }
                Text(t("Only from this account"), style = MaterialTheme.typography.labelLarge)
                FilterChip(f.accountId == null, { vm.update { it.copy(accountId = null) } }, label = { Text(t("Any account")) })
                AccountChips(everyday, f.accountId) { id -> vm.update { it.copy(accountId = if (it.accountId == id) null else id) } }
                KDivider()
                Text(t("Treat as a transfer to"), style = MaterialTheme.typography.labelLarge)
                AccountChips(everyday, f.transferTo) { id -> vm.update { it.copy(transferTo = if (it.transferTo == id) null else id) } }
                KDivider()
                // For banks whose loan wording the built-in recognition misses ("LN INT", "HL PRIN").
                Text(t("This pays a loan"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf<Pair<app.khutru.core.rules.LoanPart?, String>>(null to t("No")) +
                    app.khutru.core.rules.LoanPart.entries.map { it to t(loanPartLabel(it)) }, f.loanPart,
                    { p -> vm.update { it.copy(loanPart = p, loanId = if (p == null) null else it.loanId, transferTo = if (p != null) null else it.transferTo) } })
                if (f.loanPart != null && loans.isNotEmpty()) {
                    FilterChip(f.loanId == null, { vm.update { it.copy(loanId = null) } }, label = { Text(t("The loan paid from that account")) })
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        loans.forEach { l -> FilterChip(f.loanId == l.loan.id, { vm.update { it.copy(loanId = l.loan.id) } }, label = { Text(l.loan.counterparty) }) }
                    }
                }
                KDivider()
                KToggleRow(t("Ignore these messages"), f.ignore, { v -> vm.update { it.copy(ignore = v) } },
                    subtitle = t("For offers, OTPs and failed payments. Search still finds them."))
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, t("Rule name"))
            }
        }
    }
    if (pickCategory) CategoryPickerSheet(
        categories = cats.filter { it.type.fits(if (f.direction == Direction.CREDIT) CategoryType.INCOME else CategoryType.EXPENSE) && !it.archived },
        onDismiss = { pickCategory = false },
        onPick = { id -> vm.update { it.copy(categoryId = id) }; pickCategory = false },
    )
    if (confirmDelete) app.khutru.ui.components.KConfirmSheet(t("Delete this rule?"), t("Delete"),
        onConfirm = { confirmDelete = false; vm.delete() }, onDismiss = { confirmDelete = false },
        body = t("Entries it already filled in stay as they are."))
}

internal fun loanPartLabel(p: app.khutru.core.rules.LoanPart) = when (p) {
    app.khutru.core.rules.LoanPart.PRINCIPAL -> "Loan principal"
    app.khutru.core.rules.LoanPart.INTEREST -> "Loan interest"
    app.khutru.core.rules.LoanPart.EMI -> "Whole EMI"
}

/** Replaces the category field when a More option (transfer, ignore) decides what the rule does. */
@Composable
private fun RuleNote(text: String) {
    Text(text + " " + t("Change it under More options."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun amountRange(min: String, max: String): String? {
    val a = min.trim(); val b = max.trim()
    return when {
        a.isNotEmpty() && b.isNotEmpty() -> t("Rs {0} – {1}", a, b)
        a.isNotEmpty() -> t("From Rs {0}", a)
        b.isNotEmpty() -> t("Up to Rs {0}", b)
        else -> null
    }
}
