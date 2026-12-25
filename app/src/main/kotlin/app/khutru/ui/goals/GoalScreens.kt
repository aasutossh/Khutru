package app.khutru.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.data.GoalView
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.ui.components.Display
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KConfirmSheet
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun parseMinor(expr: String, code: String): Long? =
    (AmountExpression.evaluate(expr) as? ExprResult.Success)?.toMinor(Currencies.find(code) ?: Currencies.NPR)

private fun Display.goalMoney(v: GoalView, minor: Long, compact: Boolean = false) =
    money(minor, Currencies.find(v.currency) ?: home, compact = compact)

/** Reached goals green; running ones in the theme colour; a passed date in the warning colour. */
@Composable
private fun goalColor(v: GoalView): Color = when {
    v.progress.reached -> Color(0xFF2E7D32)
    v.progress.overdue -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.primary
}

/** One line under the bar: what to put aside, or how it stands. */
private fun paceLine(v: GoalView, d: Display): String {
    val p = v.progress
    val day = v.targetDay
    val perMonth = p.perMonth
    return when {
        p.reached -> t("Reached! {0} saved", d.goalMoney(v, p.saved))
        p.overdue && day != null -> t("{0} to go · was due {1}", d.goalMoney(v, p.remaining), d.date(day))
        perMonth != null && day != null -> t("{0} a month to reach it by {1}", d.goalMoney(v, perMonth), d.date(day))
        else -> t("{0} to go", d.goalMoney(v, p.remaining))
    }
}

// ---------------- list ----------------

class GoalsViewModel(c: AppContainer) : ViewModel() {
    val goals: StateFlow<List<GoalView>?> = c.goals.views.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { GoalsViewModel(container()) } } }
}

@Composable
fun GoalsScreen(onBack: () -> Unit, onOpen: (String) -> Unit, onNew: () -> Unit, vm: GoalsViewModel = viewModel(factory = GoalsViewModel.Factory)) {
    val list by vm.goals.collectAsStateWithLifecycle()
    var showDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val goals = list
    KPage(
        title = t("Savings goals"),
        onBack = onBack,
        floatingActionButton = {
            if (!goals.isNullOrEmpty()) ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(t("New goal")) })
        },
    ) {
        if (goals == null) return@KPage
        if (goals.isEmpty()) {
            item(key = "empty") {
                KCard {
                    EmptyState(Icons.Filled.Flag, t("No goals yet"), t("Save toward a bike, a trip or Dashain, and see how much to put aside each month.")) {
                        Button(onClick = onNew, Modifier.heightIn(min = 48.dp)) { Text(t("New goal")) }
                    }
                }
            }
            return@KPage
        }
        val running = goals.filter { !it.goal.archived }
        val done = goals.filter { it.goal.archived }
        items(running.size, key = { "g-" + running[it].goal.id }) { i -> GoalCard(running[i]) { onOpen(running[i].goal.id) } }
        if (done.isNotEmpty()) {
            item(key = "done-label") { app.khutru.ui.components.KFoldRow(t("Finished"), done.size, showDone) { showDone = !showDone } }
            if (showDone) items(done.size, key = { "d-" + done[it].goal.id }) { i -> GoalCard(done[i]) { onOpen(done[i].goal.id) } }
        }
    }
}

@Composable
private fun GoalCard(v: GoalView, onClick: () -> Unit) {
    val d = LocalDisplay.current
    KCard(onClick = onClick) { GoalProgressBody(v, d) }
}

/** Name, saved of target, the bar and the pace line: the goal's card in the list and on Home. */
@Composable
fun GoalProgressBody(v: GoalView, d: Display = LocalDisplay.current) {
    val p = v.progress
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(v.goal.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(d.percent(p.fraction.toDouble()), style = MaterialTheme.typography.labelLarge, color = goalColor(v))
    }
    Text(t("{0} of {1}", d.goalMoney(v, p.saved), d.goalMoney(v, p.target)), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grow = app.khutru.ui.reports.rememberChartGrow()
    LinearProgressIndicator(progress = { p.fraction * grow.value }, color = goalColor(v),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(8.dp), drawStopIndicator = {}, gapSize = 0.dp)
    Text(paceLine(v, d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------- detail ----------------

class GoalDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val id: String = checkNotNull(handle["id"])
    /** Null until read; Missing once the goal is gone (deleted here or on another phone). */
    val goal: StateFlow<Any?> = c.goals.views.map<List<GoalView>, Any?> { l -> l.firstOrNull { g -> g.goal.id == id } ?: Missing }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun add(expr: String, currency: String, takeOut: Boolean): Boolean {
        val minor = parseMinor(expr, currency)?.takeIf { it > 0 } ?: return false
        viewModelScope.launch { c.goals.addSaved(id, if (takeOut) -minor else minor) }
        return true
    }
    fun setArchived(on: Boolean) = viewModelScope.launch { c.goals.setArchived(id, on) }
    fun delete() = viewModelScope.launch { c.goals.delete(id) }
    object Missing
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { GoalDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun GoalDetailScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onOpenAccount: (String) -> Unit,
                     vm: GoalDetailViewModel = viewModel(factory = GoalDetailViewModel.Factory)) {
    val state by vm.goal.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var left by remember { mutableStateOf(false) }
    if (state == GoalDetailViewModel.Missing) { if (!left) LaunchedEffect(Unit) { left = true; onBack() }; return }
    val v = state as? GoalView
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf<String?>(null) } // "add" or "out"
    KPage(
        title = v?.goal?.name ?: t("Goal"),
        onBack = onBack,
        actions = {
            if (v != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, t("More actions")) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(t("Edit goal")) }, onClick = { menu = false; onEdit(vm.id) })
                    DropdownMenuItem(text = { Text(if (v.goal.archived) t("Move back to running") else t("Mark as finished")) },
                        onClick = { menu = false; vm.setArchived(!v.goal.archived) })
                    DropdownMenuItem(text = { Text(t("Delete goal"), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; deleting = true })
                }
            }
        },
    ) {
        if (v == null) return@KPage
        val p = v.progress
        item(key = "progress") {
            KCard {
                Text(t("Saved"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.goalMoney(v, p.saved), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(t("of {0} · {1}", d.goalMoney(v, p.target), d.percent(p.fraction.toDouble())), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val grow = app.khutru.ui.reports.rememberChartGrow()
                LinearProgressIndicator(progress = { p.fraction * grow.value }, color = goalColor(v),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(10.dp), drawStopIndicator = {}, gapSize = 0.dp)
                Text(paceLine(v, d), style = MaterialTheme.typography.bodyMedium)
                // Kept by hand (or its account was deleted, so the hand-kept amount counts again).
                if (v.accountName == null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { moving = "add" }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("Add money")) }
                    FilledTonalButton(onClick = { moving = "out" }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = p.saved > 0) { Text(t("Take out")) }
                }
            }
        }
        item(key = "facts") {
            KCard {
                KNavRow(t("Target date"),
                    value = v.targetDay?.let { d.date(it) } ?: t("No date")) { onEdit(vm.id) }
                KDivider()
                val acc = v.accountName
                if (acc != null && v.goal.accountId != null) KNavRow(t("Saved in"), t("Moves with this account's balance"), value = acc) { onOpenAccount(v.goal.accountId) }
                else KNavRow(t("Saved in"), t("Kept by hand: use Add money and Take out"), value = t("By hand")) { onEdit(vm.id) }
                val months = p.monthsLeft
                if (months != null && !p.reached) {
                    KDivider()
                    KNavRow(t("Time left"), value = tCount(months, "{0} month", "{0} months")) { onEdit(vm.id) }
                }
            }
        }
    }
    moving?.let { which ->
        val g = v ?: return@let
        var amount by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        KSheet(if (which == "add") t("Add money to {0}", g.goal.name) else t("Take out of {0}", g.goal.name), onDismiss = { moving = null },
            primaryLabel = if (which == "add") t("Add money") else t("Take out"), primaryEnabled = amount.isNotBlank(), unsaved = amount.isNotEmpty(),
            onPrimary = { if (vm.add(amount, g.currency, takeOut = which == "out")) moving = null else error = t("Enter an amount") }) {
            KField(amount, { amount = it; error = null }, t("Amount ({0})", g.currency), number = true, error = error,
                hint = if (which == "add") t("Money you put aside for this goal") else null)
        }
    }
    if (deleting) KConfirmSheet(t("Delete {0}?", v?.goal?.name), t("Delete"),
        onConfirm = { vm.delete(); deleting = false; left = true; onBack() }, onDismiss = { deleting = false },
        body = t("Only the goal is removed. Accounts and entries stay as they are."))
}

// ---------------- edit ----------------

data class GoalForm(
    val loaded: Boolean = false,
    val id: String? = null,
    val name: String = "",
    val target: String = "",
    val date: LocalDate? = null,
    /** null = saved by hand. */
    val accountId: String? = null,
    /** New goals saved by hand: what is already put aside. */
    val already: String = "",
    val error: String? = null,
    val saved: Boolean = false,
) { val isNew get() = id == null }

class EditGoalViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle["id"]
    private val _form = MutableStateFlow(GoalForm())
    val form: StateFlow<GoalForm> = _form.asStateFlow()
    /** The form as it opened: anything else is an unsaved change (a shown error is not). */
    private var baseline: GoalForm? = null
    fun unsaved(f: GoalForm) = baseline.let { it != null && !f.saved && f.copy(error = null) != it }
    /** Accounts money can be kept in (not cards or loans). */
    val accounts: StateFlow<List<AccountEntity>> = c.accounts.accounts.map { l ->
        l.filter { !it.archived && !it.deleted && it.kind == AccountKind.NORMAL && it.subtype != app.khutru.data.db.AccountSubtype.RETIREMENT_FUND }
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val g = editId?.let { c.goals.get(it) }
            val ccy = g?.accountId?.let { id -> c.accounts.get(id)?.currency } ?: "NPR"
            val home = Currencies.find(ccy) ?: Currencies.NPR
            _form.value = if (g == null) GoalForm(loaded = true) else GoalForm(
                loaded = true, id = g.id, name = g.name, target = g.target.toMajorUnits(home).stripTrailingZeros().toPlainString(),
                date = g.targetDate?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() },
                accountId = g.accountId)
            baseline = _form.value
        }
    }

    fun update(f: (GoalForm) -> GoalForm) = _form.update { f(it).copy(error = null) }

    fun save() = viewModelScope.launch {
        val f = _form.value
        val ccy = f.accountId?.let { id -> accounts.value.firstOrNull { it.id == id }?.currency } ?: "NPR"
        if (f.name.isBlank()) return@launch _form.update { it.copy(error = "Give the goal a name") }
        val target = parseMinor(f.target, ccy)?.takeIf { it > 0 } ?: return@launch _form.update { it.copy(error = "Enter the amount to save") }
        val already = if (f.isNew && f.accountId == null && f.already.isNotBlank()) parseMinor(f.already, ccy)
            ?: return@launch _form.update { it.copy(error = "Enter the amount already saved") } else 0L
        c.goals.save(f.id, f.name, target, f.date, f.accountId, already)
        _form.update { it.copy(saved = true) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditGoalViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun EditGoalScreen(onDone: () -> Unit, vm: EditGoalViewModel = viewModel(factory = EditGoalViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickDate by remember { mutableStateOf(false) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    KPage(
        title = if (f.isNew) t("New goal") else t("Edit goal"),
        onBack = onDone,
        unsaved = vm.unsaved(f),
        bottomBar = { KBottomAction(t("Save goal"), vm::save) },
    ) {
        item(key = "main") {
            KCard {
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, t("Saving for"), placeholder = t("e.g. Bike, Pokhara trip, Dashain"))
                KField(f.target, { v -> vm.update { it.copy(target = v) } }, t("Amount to save"), number = true)
                f.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "date") {
            KCard {
                KCardTitle(t("By when"), t("Optional. Shows how much to put aside each month."))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.date?.let { d.date(it) } ?: t("No date"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (f.date != null) TextButton(onClick = { vm.update { it.copy(date = null) } }) { Text(t("Clear")) }
                    TextButton(onClick = { pickDate = true }) { Text(t(if (f.date == null) "Pick a date" else "Change")) }
                }
            }
        }
        item(key = "where") {
            KCard {
                KCardTitle(t("Where the money is"),
                    if (f.accountId == null) t("You add and take out money on the goal by hand.")
                    else t("The account's balance is what is saved. Use an account kept for this goal."))
                KChoiceChips(listOf<Pair<String?, String>>(null to t("By hand")) + accounts.map { it.id to it.name }, f.accountId,
                    { id -> vm.update { it.copy(accountId = id) } })
                if (f.isNew && f.accountId == null)
                    KField(f.already, { v -> vm.update { it.copy(already = v) } }, t("Already saved (optional)"), number = true)
            }
        }
    }
    if (pickDate) KDatePickerDialog(f.date ?: LocalDate.now().plusMonths(6), onDismiss = { pickDate = false }) { date ->
        vm.update { it.copy(date = date) }
        pickDate = false
    }
}
