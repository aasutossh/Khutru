package app.khutru.ui.budgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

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

/** A budget on its own (used on Home): name, bar and a plain "44% used · Rs 22,202 left". */
@Composable
fun BudgetCardView(card: BudgetCard, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { BudgetProgressBody(card) }
    }
}

@Composable
internal fun BudgetProgressBody(card: BudgetCard, showName: Boolean = true) {
    val d = LocalDisplay.current
    val p = card.progress
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(if (showName) card.budget.name else t("Spent"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(t("{0} of {1}", d.money(p.spent), d.money(p.amount, compact = true)), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val grow = app.khutru.ui.reports.rememberChartGrow() // fills from empty the first time it shows
    LinearProgressIndicator(
        progress = { p.usedFraction.toFloat().coerceIn(0f, 1f) * grow.value },
        color = statusColor(p.status), modifier = Modifier.fillMaxWidth().height(8.dp),
    )
    val used = t("{0} used", d.percent(p.usedFraction))
    val line = when (p.status) {
        BudgetStatus.OVER -> "$used · " + t("over by {0}", d.money(-p.remaining))
        BudgetStatus.NOT_STARTED -> t("Starts {0}", d.shortDate(p.range.start))
        BudgetStatus.ENDED -> t("Ended · {0} left unspent", d.money(p.remaining))
        BudgetStatus.AT_RISK, BudgetStatus.ON_TRACK -> "$used · " + t("{0} left", d.money(p.remaining))
    }
    Text(line, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
        color = if (p.status == BudgetStatus.OVER) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
    val hint = when (p.status) {
        BudgetStatus.AT_RISK -> t("At this pace you'll spend {0}", d.money(Math.round(p.projected / 100.0) * 100, compact = true))
        BudgetStatus.ON_TRACK -> t("About {0} a day", d.money(p.dailyAllowance / 100 * 100)) + " " +
            tCount(p.daysLeft, "for {0} day", "for {0} days")
        else -> null
    }
    Text(listOfNotNull(hint, d.shortDate(p.range.start) + " – " + d.shortDate(p.range.endInclusive)).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun BudgetsScreen(onBack: () -> Unit, onEdit: (String?) -> Unit, onOpen: (String) -> Unit = { onEdit(it) },
                  vm: BudgetsViewModel = viewModel(factory = BudgetsViewModel.Factory)) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    var showEnded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    KPage(
        title = t("Budgets"),
        onBack = onBack,
        floatingActionButton = {
            if (cards.isNotEmpty()) ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(t("New budget")) })
        },
    ) {
        if (cards.isEmpty()) item(key = "empty") {
            KCard {
                EmptyState(Icons.Filled.Savings, t("No budgets yet"),
                    t("Set a spending limit for a month, a year or a festival like Dashain.")) {
                    Button(onClick = { onEdit(null) }) { Text(t("Create a budget")) }
                }
            }
        }
        // Running budgets most urgent first (over, at risk, on track); upcoming next; ended ones folded at the bottom.
        val urgency = listOf(BudgetStatus.OVER, BudgetStatus.AT_RISK, BudgetStatus.ON_TRACK)
        val running = cards.filter { it.progress.status in urgency }.sortedBy { urgency.indexOf(it.progress.status) }
        val upcoming = cards.filter { it.progress.status == BudgetStatus.NOT_STARTED }
        val ended = cards.filter { it.progress.status == BudgetStatus.ENDED }.reversed()
        items(running, key = { it.budget.id }) { c -> KCard(onClick = { onOpen(c.budget.id) }) { BudgetProgressBody(c) } }
        if (upcoming.isNotEmpty()) {
            item(key = "upcoming-label") { app.khutru.ui.components.KSectionLabel(t("Starting soon")) }
            items(upcoming, key = { it.budget.id }) { c -> KCard(onClick = { onOpen(c.budget.id) }) { BudgetProgressBody(c) } }
        }
        if (ended.isNotEmpty()) {
            item(key = "ended-fold") { app.khutru.ui.components.KFoldRow(t("Ended"), ended.size, showEnded) { showEnded = !showEnded } }
            if (showEnded) items(ended, key = { it.budget.id }) { c -> KCard(onClick = { onOpen(c.budget.id) }) { BudgetProgressBody(c) } }
        }
    }
}

/** Top-right overflow menu with one "Delete…" entry. */
@Composable
private fun DeleteMenu(label: String, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, t("More actions")) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(label, color = MaterialTheme.colorScheme.error) }, onClick = { open = false; onDelete() })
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
    /** The form as it opened: anything else is an unsaved change (a shown error is not). */
    private var baseline: BudgetForm? = null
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
            baseline = _form.value
        }
    }

    fun unsaved(f: BudgetForm) = baseline.let { it != null && !f.saved && f.copy(error = null) != it }

    fun update(f: (BudgetForm) -> BudgetForm) = _form.update { f(it).copy(error = null) }
    fun toggleCategory(id: String) = update { it.copy(categoryIds = if (id in it.categoryIds) it.categoryIds - id else it.categoryIds + id) }

    fun save() = viewModelScope.launch {
        val f = _form.value
        val ccy = Currencies.find(homeCurrency) ?: Currencies.NPR
        val amount = (AmountExpression.evaluate(f.amount) as? ExprResult.Success)?.toMinor(ccy)?.takeIf { it > 0 }
            ?: return@launch _form.update { it.copy(error = "Enter the budget amount") }
        if (f.period == BudgetPeriod.EVENT && f.end.isBefore(f.start)) return@launch _form.update { it.copy(error = "End date is before the start") }
        val name = f.name.trim().ifEmpty {
            when (f.period) { BudgetPeriod.MONTH -> t("Monthly budget"); BudgetPeriod.FISCAL_YEAR -> t("Yearly budget"); BudgetPeriod.EVENT -> t("Event budget") }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditBudgetScreen(onDone: () -> Unit, vm: EditBudgetViewModel = viewModel(factory = EditBudgetViewModel.Factory)) {
    val f by vm.form.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickDate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val event = f.period == BudgetPeriod.EVENT
    val periodName = when (f.period) { BudgetPeriod.MONTH -> t("Every month"); BudgetPeriod.FISCAL_YEAR -> t("Every year"); BudgetPeriod.EVENT -> t("Festival / event") }
    val calName = if (f.calendar == CalendarMode.BS) t("Nepali (BS) months") else t("English (AD) months")
    // Open the fold when this budget already uses something other than the defaults.
    val usesOptions = !f.isNew && (f.period != BudgetPeriod.MONTH || f.calendar != d.settings.calendar)

    KPage(
        title = if (f.isNew) t("New budget") else t("Edit budget"),
        onBack = onDone,
        unsaved = vm.unsaved(f),
        actions = { if (!f.isNew) DeleteMenu(t("Delete budget"), vm::delete) },
        bottomBar = { KBottomAction(t("Save budget"), vm::save) },
    ) {
        item(key = "main") {
            KCard {
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, t("Name"),
                    placeholder = if (event) t("e.g. Dashain 2082") else t("e.g. Household"))
                KField(f.amount, { v -> vm.update { it.copy(amount = v) } },
                    when (f.period) { BudgetPeriod.MONTH -> t("Limit per month"); BudgetPeriod.FISCAL_YEAR -> t("Limit per year"); BudgetPeriod.EVENT -> t("Total limit") },
                    number = true)
                f.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "cats") {
            KCard {
                // Only the chosen categories are listed; the full list opens on request, so the form stays short.
                var picking by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                val all = categories.filter { it.type.fits(CategoryType.EXPENSE) && it.parentId == null && !it.archived }.sortedBy { it.sort }
                KCardTitle(t("What it covers"), if (f.categoryIds.isEmpty()) t("All spending")
                    else tCount(f.categoryIds.size, "{0} category, with its subcategories", "{0} categories, with their subcategories"),
                    action = { androidx.compose.material3.TextButton(onClick = { picking = !picking }) { Text(if (picking) t("Done") else t("Choose")) } })
                val shown = if (picking) all else all.filter { it.id in f.categoryIds }
                if (shown.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    shown.forEach { cat ->
                        FilterChip(cat.id in f.categoryIds, { vm.toggleCategory(cat.id) }, label = { Text(cat.name) },
                            leadingIcon = { Icon(KIcons.of(cat.icon), null, Modifier.size(18.dp)) })
                    }
                }
            }
        }
        item(key = "more") {
            KMoreOptions(
                summary = listOf(periodName, if (event) d.shortDate(f.start) + " – " + d.shortDate(f.end) else calName).joinToString(" · "),
                initiallyOpen = usesOptions,
            ) {
                Text(t("How often"), style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(BudgetPeriod.MONTH to t("Every month"), BudgetPeriod.FISCAL_YEAR to t("Every year"), BudgetPeriod.EVENT to t("Festival / event")),
                    f.period, { p -> vm.update { it.copy(period = p) } })
                if (event) {
                    KNavRow(t("Starts"), value = d.date(f.start)) { pickDate = "start" }
                    KDivider()
                    KNavRow(t("Ends"), value = d.date(f.end)) { pickDate = "end" }
                } else {
                    Text(t("Months follow"), style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf(CalendarMode.BS to t("Nepali (BS)"), CalendarMode.AD to t("English (AD)")), f.calendar,
                        { m -> vm.update { it.copy(calendar = m) } })
                    if (f.period == BudgetPeriod.FISCAL_YEAR) Text(
                        if (f.calendar == CalendarMode.BS) t("Nepal fiscal year: 1 Shrawan to end of Asar.") else t("Calendar year: January to December."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(t("Counts posted expenses in your home currency ({0}).", d.settings.homeCurrency),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    pickDate?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else f.end, onDismiss = { pickDate = null }) { date ->
            vm.update { if (which == "start") it.copy(start = date) else it.copy(end = date) }
            pickDate = null
        }
    }
}
