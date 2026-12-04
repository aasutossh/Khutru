package app.khutru.ui.budgets

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Color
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
import app.khutru.core.budget.BudgetPeriod
import app.khutru.core.budget.BudgetStatus
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.data.BudgetCard
import app.khutru.data.db.BudgetEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.newId
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// ---------------- list ----------------

class BudgetsViewModel(c: AppContainer) : ViewModel() {
    val cards: StateFlow<List<BudgetCard>> = c.budgets.cards(c.categories.categories)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { BudgetsViewModel(container()) } }
    }
}

@Composable
fun statusColor(s: BudgetStatus): Color = when (s) {
    BudgetStatus.OVER -> MoneyColors.expense()
    BudgetStatus.AT_RISK -> Color(0xFFE08A00)
    else -> MaterialTheme.colorScheme.primary
}

@Composable
fun BudgetCardView(card: BudgetCard, onClick: () -> Unit) {
    val d = LocalDisplay.current
    val p = card.progress
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(card.budget.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(d.money(p.spent, compact = true) + " / " + d.money(p.amount, compact = true), style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(
                progress = { p.usedFraction.toFloat().coerceIn(0f, 1f) },
                color = statusColor(p.status), modifier = Modifier.fillMaxWidth().height(8.dp),
            )
            val line = when (p.status) {
                BudgetStatus.OVER -> "Over by " + d.money(-p.remaining)
                BudgetStatus.NOT_STARTED -> "Starts " + d.shortDate(p.range.start)
                BudgetStatus.ENDED -> "Ended · " + d.money(p.remaining) + " left unspent"
                BudgetStatus.AT_RISK -> d.money(p.remaining) + " left · on pace for " + d.money(Math.round(p.projected / 100.0) * 100, compact = true)
                BudgetStatus.ON_TRACK -> d.money(p.remaining) + " left · " + d.money(p.dailyAllowance / 100 * 100) + " a day for ${p.daysLeft} days"
            }
            Text(line, style = MaterialTheme.typography.bodyMedium, color = if (p.status == BudgetStatus.OVER) MoneyColors.expense() else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(d.shortDate(p.range.start) + " – " + d.shortDate(p.range.endInclusive), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetsScreen(onBack: () -> Unit, onEdit: (String?) -> Unit, vm: BudgetsViewModel = viewModel(factory = BudgetsViewModel.Factory)) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Budgets") },
            )
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { onEdit(null) }, modifier = Modifier.semantics { contentDescription = "New budget" },icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New") }) },
    ) { inner ->
        if (cards.isEmpty()) Column(Modifier.padding(inner)) {
            EmptyState(Icons.Filled.Savings, "No budgets yet", "Set a monthly limit, a yearly one, or a festival budget for Dashain and Tihar.")
        }
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards, key = { it.budget.id }) { BudgetCardView(it) { onEdit(it.budget.id) } }
        }
    }
}

// ---------------- edit ----------------

data class BudgetForm(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val id: String = newId(),
    val name: String = "",
    val amount: String = "",
    val period: BudgetPeriod = BudgetPeriod.MONTH,
    val calendar: CalendarMode = CalendarMode.BS,
    val start: LocalDate = LocalDate.now(),
    val end: LocalDate = LocalDate.now().plusDays(14),
    val categoryIds: Set<String> = emptySet(),
    val error: String? = null,
    val saved: Boolean = false,
)

class EditBudgetViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private val zone = ZoneId.systemDefault()
    private var original: BudgetEntity? = null
    private val _form = MutableStateFlow(BudgetForm())
    val form = _form.asStateFlow()
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var homeCurrency = "NPR"

    init {
        viewModelScope.launch {
            val disp = c.settings.display.first()
            homeCurrency = disp.homeCurrency
            val b = editId?.let { c.budgets.get(it) }
            original = b
            val ccy = Currencies.find(homeCurrency) ?: Currencies.NPR
            _form.value = if (b == null) BudgetForm(loaded = true, calendar = disp.calendar)
            else BudgetForm(
                loaded = true, isNew = false, id = b.id, name = b.name,
                amount = b.amount.toMajorUnits(ccy).stripTrailingZeros().toPlainString(),
                period = runCatching { BudgetPeriod.valueOf(b.period) }.getOrDefault(BudgetPeriod.MONTH),
                calendar = if (b.calendar == "AD") CalendarMode.AD else CalendarMode.BS,
                start = b.start?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: LocalDate.now(zone),
                end = b.end?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: LocalDate.now(zone).plusDays(14),
                categoryIds = c.budgets.categoryIds(b).toSet(),
            )
        }
    }

    fun update(f: (BudgetForm) -> BudgetForm) = _form.update { f(it).copy(error = null) }
    fun toggleCategory(id: String) = update { it.copy(categoryIds = if (id in it.categoryIds) it.categoryIds - id else it.categoryIds + id) }

    fun save() = viewModelScope.launch {
        val f = _form.value
        val ccy = Currencies.find(homeCurrency) ?: Currencies.NPR
        val amount = (AmountExpression.evaluate(f.amount) as? ExprResult.Success)?.toMinor(ccy)?.takeIf { it > 0 }
            ?: return@launch _form.update { it.copy(error = "Enter the budget amount") }
        if (f.period == BudgetPeriod.EVENT && f.end.isBefore(f.start)) return@launch _form.update { it.copy(error = "End date is before the start") }
        val name = f.name.trim().ifEmpty {
            when (f.period) { BudgetPeriod.MONTH -> "Monthly budget"; BudgetPeriod.FISCAL_YEAR -> "Yearly budget"; BudgetPeriod.EVENT -> "Event budget" }
        }
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val base = original ?: BudgetEntity(id = f.id, ownerId = "", name = "", period = "", amount = 0, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")
        c.budgets.save(base.copy(
            name = name, period = f.period.name, calendar = f.calendar.name, amount = amount,
            start = if (f.period == BudgetPeriod.EVENT) ms(f.start) else null,
            end = if (f.period == BudgetPeriod.EVENT) ms(f.end) else null,
            categoryIds = c.budgets.encodeIds(f.categoryIds.toList()),
        ))
        _form.update { it.copy(saved = true) }
    }

    fun delete() = viewModelScope.launch { c.budgets.delete(_form.value.id); _form.update { it.copy(saved = true) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditBudgetViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditBudgetScreen(onDone: () -> Unit, vm: EditBudgetViewModel = viewModel(factory = EditBudgetViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickDate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(if (f.isNew) "New budget" else "Edit budget") },
            actions = {
                if (!f.isNew) IconButton(onClick = vm::delete) { Icon(Icons.Filled.Delete, "Delete") }
                TextButton(onClick = vm::save) { Text("Save", fontWeight = FontWeight.Bold) }
            },
        )
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val periods = listOf(BudgetPeriod.MONTH to "Monthly", BudgetPeriod.FISCAL_YEAR to "Yearly", BudgetPeriod.EVENT to "Festival / event")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                periods.forEachIndexed { i, (p, l) ->
                    SegmentedButton(selected = f.period == p, onClick = { vm.update { it.copy(period = p) } },
                        shape = SegmentedButtonDefaults.itemShape(i, periods.size)) { Text(l, maxLines = 1) }
                }
            }
            OutlinedTextField(f.name, { v -> vm.update { it.copy(name = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(if (f.period == BudgetPeriod.EVENT) "Name (e.g. Dashain 2082)" else "Name (e.g. Household)") })
            OutlinedTextField(f.amount, { v -> vm.update { it.copy(amount = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Limit") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

            if (f.period == BudgetPeriod.EVENT) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { pickDate = "start" }) { Text("From " + d.date(f.start)) }
                    TextButton(onClick = { pickDate = "end" }) { Text("To " + d.date(f.end)) }
                }
            } else {
                val cals = listOf(CalendarMode.BS to "BS months", CalendarMode.AD to "AD months")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    cals.forEachIndexed { i, (m, l) ->
                        SegmentedButton(selected = f.calendar == m, onClick = { vm.update { it.copy(calendar = m) } },
                            shape = SegmentedButtonDefaults.itemShape(i, cals.size)) { Text(l) }
                    }
                }
                if (f.period == BudgetPeriod.FISCAL_YEAR) Text(
                    if (f.calendar == CalendarMode.BS) "Nepal fiscal year: 1 Shrawan to end of Asar." else "Calendar year: January to December.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text("Categories", style = MaterialTheme.typography.labelLarge)
            Text(if (f.categoryIds.isEmpty()) "All expenses count. Pick categories to limit this budget (subcategories included)."
                else "${f.categoryIds.size} selected (subcategories included).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                categories.filter { it.type == CategoryType.EXPENSE && it.parentId == null && !it.archived }.sortedBy { it.sort }.forEach { cat ->
                    FilterChip(cat.id in f.categoryIds, { vm.toggleCategory(cat.id) }, label = { Text(cat.name) },
                        leadingIcon = { Icon(KIcons.of(cat.icon), null, Modifier.size(18.dp)) })
                }
            }
            Text("Counts posted expenses in your home currency (${d.settings.homeCurrency}).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            f.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(24.dp))
        }
    }
    pickDate?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else f.end, onDismiss = { pickDate = null }) { date ->
            vm.update { if (which == "start") it.copy(start = date) else it.copy(end = date) }
            pickDate = null
        }
    }
}
