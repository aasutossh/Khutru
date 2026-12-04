package app.khutru.ui.txn

import kotlinx.coroutines.flow.debounce
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

data class ActivityState(
    val monthAnchor: LocalDate = LocalDate.now(),
    /** A chosen day or date range; null = the month of [monthAnchor]. */
    val range: Pair<LocalDate, LocalDate>? = null,
    val query: String = "",
    val days: List<Pair<LocalDate, List<TxnWithLines>>> = emptyList(),
    val income: Long = 0,
    val expense: Long = 0,
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val people: List<app.khutru.data.db.PersonEntity> = emptyList(),
    /** Spent-by filter: null = everyone, [NOT_SET] = expenses without a person, else a person id. */
    val personFilter: String? = null,
)

const val NOT_SET = "-"

/** Search shows at most this many matches, newest first. */
const val SEARCH_LIMIT = 500

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(private val c: AppContainer) : ViewModel() {
    private val born = System.nanoTime()
    private val zone = ZoneId.systemDefault()
    private val anchor = MutableStateFlow(LocalDate.now(zone))
    private val query = MutableStateFlow("")
    private val range = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    private val personFilter = MutableStateFlow<String?>(null)
    /** Entries picked with a long press, for bulk actions. */
    val selected = MutableStateFlow<Set<String>>(emptySet())
    private val filters = combine(query, personFilter, c.people.people) { q, p, people -> Triple(q, p, people) }

    /** Month containing the anchor, in the user's calendar. */
    private fun monthRange(anchor: LocalDate, mode: CalendarMode): Pair<LocalDate, LocalDate> =
        if (mode == CalendarMode.BS) {
            val b = BsDate.fromLocalDate(anchor)
            b.firstDayOfMonth().toLocalDate() to b.lastDayOfMonth().toLocalDate()
        } else anchor.withDayOfMonth(1) to anchor.withDayOfMonth(anchor.lengthOfMonth())

    // Searching asks the database across every entry (newest SEARCH_LIMIT matches), a moment after typing stops;
    // otherwise the chosen range, or the month.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private val txns = combine(anchor, c.settings.display, range, query.debounce { if (it.isBlank()) 0L else 250L }) { a, d, r, q ->
        if (q.isNotBlank()) Triple(q.trim(), null, null) else (r ?: monthRange(a, d.calendar)).let { Triple(null, it.first, it.second) }
    }.distinctUntilChanged()
        .flatMapLatest { (q, from, to) ->
            if (q != null) c.db.txns().observeSearch("%" + q.replace("\\", "").replace("%", "").replace("_", "") + "%", SEARCH_LIMIT)
            else c.txns.observeRange(null, from!!.atStartOfDay(zone).toInstant().toEpochMilli(),
                to!!.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
        }

    private val period = combine(anchor, range) { a, r -> a to r }
    val state: StateFlow<ActivityState> = combine(txns, filters, period, c.accounts.accounts, c.categories.categories) { list, f, per, accs, cats -> app.khutru.perf("activity ${list.size} entries, ${(System.nanoTime() - born) / 1_000_000} ms after open") {
        val (a, r) = per
        val (q, pf, people) = f
        val catMap = cats.associateBy { it.id }
        val names = accs.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        val byPerson = when (pf) {
            null -> list
            NOT_SET -> list.filter { it.txn.type == TxnType.EXPENSE && it.txn.spentBy == null }
            else -> list.filter { it.txn.spentBy == pf }
        }
        val filtered = if (q.isBlank()) byPerson else byPerson.filter { t ->
            val catNames = t.lines.mapNotNull { l -> l.categoryId?.let { catMap[it]?.name } }
            (listOf(t.txn.title, t.txn.note ?: "", names[t.txn.accountId] ?: "", t.txn.spentBy?.let { personNames[it] } ?: "") + catNames)
                .any { it.contains(q, ignoreCase = true) }
        }
        ActivityState(
            monthAnchor = a, range = r, query = q,
            days = filtered.groupBy { java.time.Instant.ofEpochMilli(it.txn.date).atZone(zone).toLocalDate() }
                .toSortedMap(compareByDescending { it }).map { it.key to it.value },
            // Totals leave out accounts held for others; their entries are still listed.
            income = filtered.filter { it.txn.type == TxnType.INCOME && it.txn.accountId !in othersIds(accs) }.sumOf { it.txn.amount },
            expense = filtered.filter { it.txn.type == TxnType.EXPENSE && it.txn.accountId !in othersIds(accs) }.sumOf { it.txn.amount },
            categories = catMap, accountNames = names, accountCurrency = accs.associate { it.id to it.currency },
            people = people, personFilter = pf,
        )
    } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityState())

    fun setRange(from: LocalDate, to: LocalDate) {
        range.value = from to to
    }
    fun clearRange() { range.value?.let { anchor.value = it.second }; range.value = null }
    /** Arrows: the next month, or the next range of the same length. */
    fun shift(delta: Long, mode: CalendarMode) {
        val r = range.value
        if (r == null) return shiftMonth(delta, mode)
        val len = java.time.temporal.ChronoUnit.DAYS.between(r.first, r.second) + 1
        range.value = r.first.plusDays(delta * len) to r.second.plusDays(delta * len)
    }
    fun shiftMonth(delta: Long, mode: CalendarMode) = anchor.update {
        if (mode == CalendarMode.BS) BsDate.fromLocalDate(it).firstDayOfMonth().plusMonths(delta).toLocalDate()
        else it.withDayOfMonth(1).plusMonths(delta)
    }
    fun setQuery(q: String) { query.value = q }
    fun setPersonFilter(p: String?) { personFilter.value = p }
    fun toggleSelect(id: String) = selected.update { if (id in it) it - id else it + id }
    fun clearSelection() { selected.value = emptySet() }
    /** Selects every expense currently shown (spent-by applies to expenses only). */
    fun selectAllShown() {
        selected.value = state.value.days.flatMap { it.second }.filter { it.txn.type == TxnType.EXPENSE }.map { it.txn.id }.toSet()
    }
    val bulkMessage = MutableStateFlow<String?>(null)
    fun assignSelected(personId: String?) = viewModelScope.launch {
        val n = c.txns.setSpentBy(selected.value, personId)
        bulkMessage.value = "Updated $n ${if (n == 1) "entry" else "entries"}" + (if (n < selected.value.size) " (only expenses have a person)" else "")
        selected.value = emptySet()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ActivityViewModel(container()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(onOpenTxn: (String) -> Unit, contentPadding: PaddingValues, vm: ActivityViewModel = viewModel(factory = ActivityViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val bulkMessage by vm.bulkMessage.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickPerson by remember { mutableStateOf(false) }
    var pickRange by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    // Typing in the search box searches every entry; the month switcher steps aside meanwhile.
    val searching = s.query.isNotBlank()
    androidx.activity.compose.BackHandler(enabled = selecting) { vm.clearSelection() }
    androidx.activity.compose.BackHandler(enabled = !selecting && searching) { vm.setQuery("") }
    val personNames = s.people.associate { it.id to it.name }
    KPage(
        title = "Activity",
        contentPadding = contentPadding,
        actions = {
            if (selecting) {
                Text("${selected.size} selected", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
                TextButton(onClick = vm::selectAllShown) { Text("All") }
                TextButton(onClick = { pickPerson = true }) { Icon(Icons.Filled.Person, null); Text(" Spent by") }
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Cancel selection") }
            } else IconButton(onClick = { pickRange = true }) { Icon(Icons.Filled.DateRange, "Pick dates") }
        },
    ) {
        item(key = "search") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                CompactSearchField(s.query, vm::setQuery, placeholder = "Search all entries", autoFocus = false, modifier = Modifier.fillMaxWidth())
                if (searching) Text(
                    s.days.sumOf { it.second.size }.let { n -> if (n >= SEARCH_LIMIT) "Newest $n matches shown: add a word to narrow it down" else "$n found in all entries" },
                    Modifier.padding(start = 8.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!searching) item(key = "period") {
            KCard(padding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.shift(-1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") }
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Pick dates") { pickRange = true }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(periodLabel(s, d), style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Filled.ArrowDropDown, null)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("In " + d.money(s.income, compact = true), color = MoneyColors.income(), style = MaterialTheme.typography.labelLarge)
                            Text("Out " + d.money(s.expense, compact = true), color = MoneyColors.expense(), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    IconButton(onClick = { vm.shift(1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next") }
                }
                if (s.range != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    androidx.compose.material3.InputChip(selected = true, onClick = vm::clearRange, label = { Text("Back to whole month") },
                        trailingIcon = { Icon(Icons.Filled.Close, "Clear dates", Modifier.size(18.dp)) })
                }
            }
        }
        if (s.people.isNotEmpty()) item(key = "people") {
            Column {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.personFilter == null, { vm.setPersonFilter(null) }, label = { Text("Everyone") })
                    s.people.forEach { p -> FilterChip(s.personFilter == p.id, { vm.setPersonFilter(p.id) }, label = { Text(p.name) }) }
                    FilterChip(s.personFilter == NOT_SET, { vm.setPersonFilter(NOT_SET) }, label = { Text("Not set") })
                }
                if (!selecting && s.days.isNotEmpty()) Text("Long-press entries to set who spent them in bulk.",
                    Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        bulkMessage?.let { msg ->
            item(key = "bulk") {
                Text(msg, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                androidx.compose.runtime.LaunchedEffect(msg) { kotlinx.coroutines.delay(3000); vm.bulkMessage.value = null }
            }
        }
        if (s.days.isEmpty()) item(key = "empty") {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, "Nothing here",
                if (searching) "No entry matches \"${s.query}\"." else "Your entries for these dates will show here. Tap + to add one.")
        }
        s.days.forEach { (day, list) ->
            item(key = "h-$day") {
                val net = list.sumOf { when (it.txn.type) { TxnType.INCOME -> it.txn.amount; TxnType.EXPENSE -> -it.txn.amount; else -> 0 } }
                val head = d.dayHeader(day)
                // Tapping a day's label shows just that day.
                Row(Modifier.fillMaxWidth().clickable(enabled = s.range?.let { it.first == day && it.second == day } != true, onClickLabel = "Show only this day") {
                    vm.setQuery(""); vm.setRange(day, day)
                }.heightIn(min = 48.dp).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                    Text(if (head == "Today" || head == "Yesterday") "$head · ${d.shortDate(day)}" else head, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (net != 0L) Text((if (net > 0) "+" else "−") + d.money(kotlin.math.abs(net), compact = true), style = MaterialTheme.typography.labelLarge,
                        color = if (net > 0) MoneyColors.income() else MoneyColors.expense())
                }
            }
            // One lazy item per entry (only rows on screen are built while scrolling); the day's white card is drawn by
            // rounding the first and last row's corners.
            val last = list.size - 1
            itemsIndexed(list, key = { _, t -> t.txn.id }, contentType = { _, _ -> "row" }) { i, t ->
                val big = 24.dp
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(
                    topStart = if (i == 0) big else 0.dp, topEnd = if (i == 0) big else 0.dp,
                    bottomStart = if (i == last) big else 0.dp, bottomEnd = if (i == last) big else 0.dp)
                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, shape)
                    .padding(top = if (i == 0) 4.dp else 0.dp, bottom = if (i == last) 4.dp else 0.dp)) {
                    if (i > 0) Box(Modifier.padding(start = 68.dp, end = 16.dp)) { KDivider() }
                    TxnRow(t, s.categories, s.accountNames, s.accountCurrency,
                        onClick = { if (selecting) vm.toggleSelect(t.txn.id) else onOpenTxn(t.txn.id) }, showDate = false,
                        personNames = personNames, onLongClick = { vm.toggleSelect(t.txn.id) }, selected = t.txn.id in selected)
                }
            }
        }
    }
    if (pickRange) {
        val (a, b) = s.range ?: d.monthBounds(s.monthAnchor)
        app.khutru.ui.components.KDateRangePickerDialog(a, b, onDismiss = { pickRange = false }) { from, to -> pickRange = false; vm.setRange(from, to) }
    }
    if (pickPerson) androidx.compose.material3.AlertDialog(
        onDismissRequest = { pickPerson = false },
        title = { Text("Spent by") },
        text = {
            Column {
                Text("For the ${selected.size} selected entries (expenses only).", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.people.isEmpty()) Text("Add people first: More → People.")
                s.people.forEach { p ->
                    TextButton(onClick = { vm.assignSelected(p.id); pickPerson = false }, modifier = Modifier.fillMaxWidth()) {
                        Text(p.name, Modifier.fillMaxWidth())
                    }
                }
                TextButton(onClick = { vm.assignSelected(null); pickPerson = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("Nobody (clear)", Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { pickPerson = false }) { Text("Cancel") } },
    )
}

private fun periodLabel(s: ActivityState, d: app.khutru.ui.components.Display): String {
    val r = s.range ?: return d.month(s.monthAnchor)
    return d.range(r.first, r.second)
}

/** Rounded, borderless search box: a 48dp pill, not a full 56dp text field. */
@Composable
fun CompactSearchField(query: String, onChange: (String) -> Unit, placeholder: String = "Search entries", modifier: Modifier = Modifier, autoFocus: Boolean = true) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    androidx.compose.foundation.text.BasicTextField(
        value = query, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { fm.clearFocus() }),
        modifier = modifier.focusRequester(focus),
        decorationBox = { inner ->
            Row(
                Modifier.height(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                }
                if (query.isNotEmpty()) IconButton(onClick = { onChange("") }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, "Clear", Modifier.size(18.dp))
                }
            }
        },
    )
}

private fun othersIds(accs: List<app.khutru.data.db.AccountEntity>): Set<String> = accs.filter { it.excludeFromReports }.mapTo(HashSet()) { it.id }
