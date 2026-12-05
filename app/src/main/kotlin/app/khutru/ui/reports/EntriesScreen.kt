package app.khutru.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import app.khutru.core.calendar.DateRange
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.PersonEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.Routes
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.txn.NOT_SET
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Which entries a report figure is made of. [type] EXPENSE or INCOME; [category] includes its subcategories unless
 * [exact] ([NOT_SET] = no category); [person] as in Activity ([NOT_SET] = expenses nobody is set for); [account]
 * matches either side of an entry.
 */
data class EntriesQuery(
    val type: TxnType? = null,
    val category: String? = null,
    val exact: Boolean = false,
    val person: String? = null,
    val account: String? = null,
)

/** An entry and the part of it the report counted (only the lines in the category, for a split expense). */
data class CountedEntry(val t: TxnWithLines, val counted: Long)

object EntriesFilter {
    /**
     * The entries behind a report figure, in the order given. Income and expenses count only on accounts the reports
     * include (home currency, not held for others), so the counted amounts add up to the figure tapped.
     */
    fun apply(txns: List<TxnWithLines>, q: EntriesQuery, categories: List<CategoryEntity>, accounts: List<AccountEntity>, currency: String): List<CountedEntry> {
        val included = accounts.filter { it.currency == currency && !it.excludeFromReports }.mapTo(HashSet()) { it.id }
        val known = categories.mapTo(HashSet()) { it.id }
        val cats: Set<String>? = q.category?.takeIf { it != NOT_SET }?.let { root ->
            if (q.exact) setOf(root) else {
                val children = categories.groupBy { it.parentId }
                val out = HashSet<String>(); val todo = ArrayDeque(listOf(root))
                while (todo.isNotEmpty()) { val id = todo.removeFirst(); if (out.add(id)) children[id]?.forEach { todo.add(it.id) } }
                out
            }
        }
        return txns.mapNotNull { t ->
            val x = t.txn
            val flow = x.type == TxnType.EXPENSE || x.type == TxnType.INCOME
            when {
                q.type != null && x.type != q.type -> return@mapNotNull null
                flow && x.accountId !in included -> return@mapNotNull null
                q.account != null && x.accountId != q.account && x.toAccountId != q.account -> return@mapNotNull null
                q.person == NOT_SET && (x.type != TxnType.EXPENSE || x.spentBy != null) -> return@mapNotNull null
                q.person != null && q.person != NOT_SET && x.spentBy != q.person -> return@mapNotNull null
            }
            if (q.category == null) return@mapNotNull CountedEntry(t, if (flow) x.amount else 0)
            val lines = t.lines.filter { !it.deleted }.map { it.categoryId to it.amount }.ifEmpty { listOf(null to x.amount) }
            val hit = lines.filter { (c, _) -> if (cats == null) c == null || c !in known else c in cats }
            if (hit.isEmpty()) null else CountedEntry(t, hit.sumOf { it.second })
        }
    }
}

/** A route to the entries behind a report figure over [range] (whole days). */
fun entriesRoute(title: String, range: DateRange, type: TxnType? = null, category: String? = null, person: String? = null,
                 account: String? = null, exact: Boolean = false): String {
    val zone = ZoneId.systemDefault()
    return Routes.entries(title, range.start.atStartOfDay(zone).toInstant().toEpochMilli(),
        range.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, type?.name, category, person, account, exact)
}

data class EntriesState(
    val ready: Boolean = false,
    /** Day groups; one group with a null day when sorted by amount. */
    val days: List<Pair<LocalDate?, List<CountedEntry>>> = emptyList(),
    val query: String = "",
    val filter: app.khutru.ui.txn.ActivityFilter = app.khutru.ui.txn.ActivityFilter(),
    val personFilter: String? = null,
    val sort: app.khutru.ui.txn.EntrySort = app.khutru.ui.txn.EntrySort.NEWEST,
    val accounts: List<AccountEntity> = emptyList(),
    val count: Int = 0,
    val total: Long = 0,
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val people: List<PersonEntity> = emptyList(),
)

class EntriesViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    val title: String = handle.get<String>("title") ?: "Entries"
    val from: Long = handle.get<String>("from")?.toLongOrNull() ?: 0L
    val to: Long = handle.get<String>("to")?.toLongOrNull() ?: Long.MAX_VALUE
    val query = EntriesQuery(
        type = handle.get<String>("type")?.let { runCatching { TxnType.valueOf(it) }.getOrNull() },
        category = handle.get<String>("cat"), exact = handle.get<String>("exact") == "1",
        person = handle.get<String>("person"), account = handle.get<String>("account"),
    )
    /** Entries picked with a long press, to set who spent them. */
    val selected = MutableStateFlow<Set<String>>(emptySet())
    val bulkMessage = MutableStateFlow<String?>(null)

    /** Search, sort and the extra filters picked on this list, on top of the report's [query]. */
    private val search = MutableStateFlow("")
    private val extra = MutableStateFlow(app.khutru.ui.txn.ActivityFilter())
    private val person = MutableStateFlow<String?>(null)
    private val sort = MutableStateFlow(app.khutru.ui.txn.EntrySort.NEWEST)
    private val tools = combine(search, extra, person, sort) { q, f, p, o -> listOf(q, f, p, o) }

    // The database reads only the date range (and account); the rest is filtered here.
    val state: StateFlow<EntriesState> = combine(
        combine(c.txns.observeRange(query.account, from, to), c.categories.categories, c.accounts.accounts) { t, cs, a -> Triple(t, cs, a) },
        c.settings.display, c.people.people, tools,
    ) { (txns, cats, accs), disp, people, tl ->
        val q = (tl[0] as String).trim()
        val f = tl[1] as app.khutru.ui.txn.ActivityFilter
        val p = tl[2] as String?
        val order = tl[3] as app.khutru.ui.txn.EntrySort
        val catMap = cats.associateBy { it.id }
        val names = accs.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        val catSet = app.khutru.ui.txn.ActivityFilter.categorySet(f.category, cats)
        val rows = EntriesFilter.apply(txns, query, cats, accs, disp.homeCurrency).mapNotNull { e ->
            // An extra category (only offered when the report has none) decides what counts; otherwise the report's part.
            val n = app.khutru.ui.txn.ActivityFilter.counted(e.t, f, catSet, catMap.keys) ?: return@mapNotNull null
            if (f.category != null) e.copy(counted = n) else e
        }.filter { e ->
            val x = e.t.txn
            when (p) { null -> true; NOT_SET -> x.type == TxnType.EXPENSE && x.spentBy == null; else -> x.spentBy == p }
        }.filter { e ->
            q.isEmpty() || (listOf(e.t.txn.title, e.t.txn.note ?: "", names[e.t.txn.accountId] ?: "", e.t.txn.spentBy?.let { personNames[it] } ?: "") +
                e.t.lines.mapNotNull { l -> l.categoryId?.let { catMap[it]?.name } }).any { it.contains(q, ignoreCase = true) }
        }
        EntriesState(
            ready = true,
            days = app.khutru.ui.txn.EntrySort.arrange(rows, order, zone, { it.t.txn.date }, { it.counted }),
            query = tl[0] as String, filter = f, personFilter = p, sort = order, accounts = accs.filter { !it.archived },
            count = rows.size, total = rows.sumOf { it.counted },
            categories = catMap, accountNames = names,
            accountCurrency = accs.associate { it.id to it.currency }, people = people,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntriesState())

    fun setSearch(q: String) { search.value = q }
    fun setFilter(f: app.khutru.ui.txn.ActivityFilter) { extra.value = f }
    fun setPerson(p: String?) { person.value = p }
    fun setSort(o: app.khutru.ui.txn.EntrySort) { sort.value = o }
    fun clearTools() { extra.value = app.khutru.ui.txn.ActivityFilter(); person.value = null; sort.value = app.khutru.ui.txn.EntrySort.NEWEST }

    fun toggleSelect(id: String) = selected.update { if (id in it) it - id else it + id }
    fun clearSelection() { selected.value = emptySet() }
    fun assignSelected(personId: String?) = viewModelScope.launch {
        val n = c.txns.setSpentBy(selected.value, personId)
        bulkMessage.value = "Updated $n ${if (n == 1) "entry" else "entries"}" + (if (n < selected.value.size) " (only expenses have a person)" else "")
        selected.value = emptySet()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EntriesViewModel(container(), createSavedStateHandle()) } }
    }
}

/** The entries behind one report figure, grouped by day like Activity; tap one to open it. */
@Composable
fun EntriesScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, vm: EntriesViewModel = viewModel(factory = EntriesViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val bulkMessage by vm.bulkMessage.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickPerson by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { vm.clearSelection() }
    androidx.activity.compose.BackHandler(enabled = !selecting && s.query.isNotBlank()) { vm.setSearch("") }
    val sorted = s.sort != app.khutru.ui.txn.EntrySort.NEWEST
    val toolCount = s.filter.count + (if (s.personFilter != null) 1 else 0) + (if (sorted) 1 else 0)
    val personNames = s.people.associate { it.id to it.name }
    val dates = if (vm.from > 0 && vm.to < Long.MAX_VALUE) d.date(vm.from) + " – " + d.date(vm.to) else "All dates"
    KPage(
        title = vm.title,
        onBack = onBack,
        subtitle = if (!s.ready) dates else dates + "\n" + "${s.count} ${if (s.count == 1) "entry" else "entries"} · ${d.money(s.total)} total",
        actions = {
            if (selecting) {
                Text("${selected.size} selected", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
                TextButton(onClick = { pickPerson = true }) { Icon(Icons.Filled.Person, null); Text(" Spent by") }
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Cancel selection") }
            } else IconButton(onClick = { filtering = true }) {
                androidx.compose.material3.BadgedBox(badge = { if (toolCount > 0) androidx.compose.material3.Badge { Text("$toolCount") } }) {
                    Icon(Icons.Filled.FilterList, if (toolCount > 0) "Sort and filter, $toolCount on" else "Sort and filter")
                }
            }
        },
    ) {
        if (!s.ready) return@KPage
        item(key = "search") {
            app.khutru.ui.txn.CompactSearchField(s.query, vm::setSearch, placeholder = "Search these entries", autoFocus = false,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        // What is on, each with ✕ to take it off; tapping one opens the sheet.
        if (toolCount > 0) item(key = "tools") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun On(label: String, off: () -> Unit) = androidx.compose.material3.InputChip(selected = true, onClick = { filtering = true },
                    label = { Text(label) }, trailingIcon = {
                        Icon(Icons.Filled.Close, "Remove $label", Modifier.size(18.dp).clip(CircleShape).clickable(onClick = off))
                    })
                if (sorted) On(s.sort.label + " first") { vm.setSort(app.khutru.ui.txn.EntrySort.NEWEST) }
                s.filter.type?.let { On(app.khutru.ui.txn.typeLabel(it)) { vm.setFilter(s.filter.copy(type = null)) } }
                s.filter.category?.let { id -> On(if (id == NOT_SET) "No category" else s.categories[id]?.name ?: "Category") { vm.setFilter(s.filter.copy(category = null)) } }
                s.filter.account?.let { id -> On(s.accountNames[id] ?: "Account") { vm.setFilter(s.filter.copy(account = null)) } }
                s.personFilter?.let { p -> On(if (p == NOT_SET) "Spent by: not set" else personNames[p] ?: "Person") { vm.setPerson(null) } }
                if (toolCount > 1) TextButton(onClick = vm::clearTools) { Text("Clear all") }
            }
        }
        bulkMessage?.let { msg ->
            item(key = "bulk") {
                Text(msg, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                LaunchedEffect(msg) { delay(3000); vm.bulkMessage.value = null }
            }
        }
        if (s.days.isEmpty()) item(key = "empty") {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, "No entries",
                if (s.query.isNotBlank()) "No entry matches \"${s.query.trim()}\"." else if (toolCount > 0) "None match these filters." else null)
        }
        s.days.forEach { (day, list) ->
            if (day == null) item(key = "h-sorted") {
                Text("${s.sort.label} first", Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else item(key = "h-$day") {
                val head = d.dayHeader(day)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Bottom) {
                    Text(if (head == "Today" || head == "Yesterday") "$head · ${d.shortDate(day)}" else head, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val sum = list.sumOf { it.counted }
                    if (sum != 0L) Text(d.money(sum, compact = true), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // One lazy item per entry; the day's white card is drawn by rounding the first and last row's corners.
            val last = list.size - 1
            itemsIndexed(list, key = { _, e -> e.t.txn.id }, contentType = { _, _ -> "row" }) { i, e ->
                val t = e.t
                val big = 24.dp
                val shape = RoundedCornerShape(
                    topStart = if (i == 0) big else 0.dp, topEnd = if (i == 0) big else 0.dp,
                    bottomStart = if (i == last) big else 0.dp, bottomEnd = if (i == last) big else 0.dp)
                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, shape)
                    .padding(top = if (i == 0) 4.dp else 0.dp, bottom = if (i == last) 4.dp else 0.dp)) {
                    if (i > 0) Box(Modifier.padding(start = 68.dp, end = 16.dp)) { KDivider() }
                    TxnRow(t, s.categories, s.accountNames, s.accountCurrency,
                        onClick = { if (selecting) vm.toggleSelect(t.txn.id) else onOpenTxn(t.txn.id) }, showDate = day == null,
                        personNames = personNames, onLongClick = { vm.toggleSelect(t.txn.id) }, selected = t.txn.id in selected)
                    if (e.counted != t.txn.amount && (t.txn.type == TxnType.EXPENSE || t.txn.type == TxnType.INCOME)) Text("Counted here: " + d.money(e.counted),
                        Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    // Only what the report has not already narrowed to (a category report offers no category, and so on).
    if (filtering) app.khutru.ui.txn.EntryFilterSheet(s.filter, s.personFilter, s.sort, s.categories, s.accounts, s.people,
        onDismiss = { filtering = false }, onFilter = vm::setFilter, onPerson = vm::setPerson, onSort = vm::setSort, onClear = vm::clearTools,
        showType = vm.query.type == null, showCategory = vm.query.category == null, showAccount = vm.query.account == null,
        showPerson = vm.query.person == null)
    if (pickPerson) app.khutru.ui.components.KSheet("Spent by", onDismiss = { pickPerson = false },
        secondaryLabel = "Nobody (clear)", onSecondary = { vm.assignSelected(null); pickPerson = false }) {
        Text("For the ${selected.size} selected entries (expenses only).", Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.people.isEmpty()) Text("Add people first: More → People.", Modifier.padding(start = 4.dp))
        app.khutru.ui.components.KSheetOptions {
            s.people.forEach { p ->
                app.khutru.ui.components.KSheetOption(p.name, false, onClick = { vm.assignSelected(p.id); pickPerson = false },
                    icon = androidx.compose.material.icons.Icons.Filled.Person)
            }
        }
    }
}
