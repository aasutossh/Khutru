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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import app.khutru.ui.txn.NOT_SET
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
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
    val tags: List<app.khutru.data.db.TagEntity> = emptyList(),
    val count: Int = 0,
    val total: Long = 0,
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val people: List<PersonEntity> = emptyList(),
    /** Bank charges by the entry they were saved with, counted in [total] but shown on that entry's row. */
    val charges: Map<String, Long> = emptyMap(),
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EntriesViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    val title: String = handle.get<String>("title") ?: t("Entries")
    private val from0: Long = handle.get<String>("from")?.toLongOrNull() ?: 0L
    private val to0: Long = handle.get<String>("to")?.toLongOrNull() ?: Long.MAX_VALUE
    /** A list of one day's entries (a tap on a chart's day) can step to the day before or after. */
    val oneDay: Boolean = from0 > 0 && to0 < Long.MAX_VALUE &&
        java.time.Instant.ofEpochMilli(from0).atZone(zone).toLocalDate() == java.time.Instant.ofEpochMilli(to0).atZone(zone).toLocalDate()
    /** Days moved from the day the list opened on (only for [oneDay]). */
    val dayShift = MutableStateFlow(0L)
    private fun bounds(shift: Long): Pair<Long, Long> = if (shift == 0L) from0 to to0 else {
        val day = java.time.Instant.ofEpochMilli(from0).atZone(zone).toLocalDate().plusDays(shift)
        day.atStartOfDay(zone).toInstant().toEpochMilli() to day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    }
    val from: Long get() = bounds(dayShift.value).first
    val to: Long get() = bounds(dayShift.value).second
    fun shiftDay(by: Long) { if (oneDay) dayShift.value += by }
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
    private val extra = MutableStateFlow(app.khutru.ui.txn.ActivityFilter.decode(handle.get<String>("f")))
    private val person = MutableStateFlow<String?>(null)
    private val sort = MutableStateFlow(app.khutru.ui.txn.EntrySort.NEWEST)
    private val tools = combine(search, extra, person, sort, app.khutru.ui.txn.filterLookups(c, extra)) { q, f, p, o, look -> listOf(q, f, p, o, look) }

    // The database reads only the date range (and account); the rest is filtered here.
    val state: StateFlow<EntriesState> = combine(
        combine(dayShift.flatMapLatest { s -> bounds(s).let { (a, b) -> c.txns.observeRange(query.account, a, b) } },
            c.categories.categories, c.accounts.accounts) { t, cs, a -> Triple(t, cs, a) },
        c.settings.display, c.people.spenders, tools, c.tags.tags,
    ) { (txns, cats, accs), disp, people, tl, tags ->
        val q = (tl[0] as String).trim()
        val f = tl[1] as app.khutru.ui.txn.ActivityFilter
        val p = tl[2] as String?
        val order = tl[3] as app.khutru.ui.txn.EntrySort
        @Suppress("UNCHECKED_CAST") val (tagged, withReceipt) = tl[4] as Pair<Set<String>, Set<String>>
        val catMap = cats.associateBy { it.id }
        val names = accs.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        val catSet = app.khutru.ui.txn.ActivityFilter.categorySet(f.categories, cats)
        val noBounds = f.copy(min = null, max = null)
        val rows = EntriesFilter.apply(txns, query, cats, accs, disp.homeCurrency).mapNotNull { e ->
            // An extra category (only offered when the report has none) decides what counts; otherwise the report's part.
            val n = app.khutru.ui.txn.ActivityFilter.counted(e.t, noBounds, catSet, catMap.keys, tagged, withReceipt) ?: return@mapNotNull null
            val row = if (f.categories.isNotEmpty()) e.copy(counted = n) else e
            row.takeIf { (f.min == null || it.counted >= f.min) && (f.max == null || it.counted <= f.max) }
        }.filter { e ->
            val x = e.t.txn
            when (p) { null -> true; NOT_SET -> x.type == TxnType.EXPENSE && x.spentBy == null; else -> x.spentBy == p }
        }.filter { e ->
            q.isEmpty() || (listOf(e.t.txn.title, e.t.txn.note ?: "", names[e.t.txn.accountId] ?: "", e.t.txn.spentBy?.let { personNames[it] } ?: "") +
                e.t.lines.mapNotNull { l -> l.categoryId?.let { catMap[it]?.name } }).any { it.contains(q, ignoreCase = true) }
        }
        // A charge rides on its entry's row when both are here; the totals still count it.
        val byId = rows.associateBy { it.t.txn.id }
        val charges = HashMap<String, Long>()
        val shown = rows.filter { e ->
            val of = e.t.txn.sourceRef?.takeIf { it.startsWith(app.khutru.data.CHARGE_REF) }?.removePrefix(app.khutru.data.CHARGE_REF)
            // Only an expense on its entry's own account counts as that entry's charge (see withCharges).
            val parent = of?.let { byId[it] }
            if (parent != null && e.t.txn.type == app.khutru.data.db.TxnType.EXPENSE && e.t.txn.accountId == parent.t.txn.accountId) {
                charges[of] = (charges[of] ?: 0) + e.counted; false
            } else true
        }
        EntriesState(
            ready = true, charges = charges,
            days = app.khutru.ui.txn.EntrySort.arrange(shown, order, zone, { it.t.txn.date }, { it.counted }),
            query = tl[0] as String, filter = f, personFilter = p, sort = order, accounts = accs.filter { !it.archived },
            count = rows.size, total = rows.sumOf { it.counted },
            categories = catMap, accountNames = names,
            accountCurrency = accs.associate { it.id to it.currency }, people = people, tags = tags,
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
        bulkMessage.value = tCount(n, "Updated {0} entry", "Updated {0} entries") + (if (n < selected.value.size) " " + t("(only expenses have a person)") else "")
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
    // The search box shows only once the search icon is tapped.
    var searchOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(s.query.isNotBlank()) }
    fun closeSearch() { vm.setSearch(""); searchOpen = false }
    androidx.activity.compose.BackHandler(enabled = !selecting && (searchOpen || s.query.isNotBlank())) { closeSearch() }
    val shift by vm.dayShift.collectAsStateWithLifecycle()
    val day = remember(shift) { java.time.Instant.ofEpochMilli(vm.from).atZone(d.zone).toLocalDate() }
    // A chart's day opens titled with its date: the title follows the day as it steps.
    val title = if (vm.oneDay && shift != 0L && vm.title == d.date(day.minusDays(shift))) d.date(day) else vm.title
    val toolCount = app.khutru.ui.txn.toolCount(s.filter, s.personFilter, s.sort)
    val personNames = s.people.associate { it.id to it.name }
    val choices = remember(s.categories, s.accounts, s.people, s.tags) { app.khutru.ui.txn.FilterChoices(s.categories, s.accounts, s.people, s.tags) }
    val dates = if (vm.oneDay) d.date(vm.from) else if (vm.from > 0 && vm.to < Long.MAX_VALUE) d.date(vm.from) + " – " + d.date(vm.to) else t("All dates")
    // Today and Yesterday get the date after them; decided on the day itself, not on the (translated) header text.
    val today = LocalDate.now(d.zone)
    KPage(
        title = title,
        onBack = onBack,
        // One day: the day row under the title shows the date.
        subtitle = if (!s.ready) dates else (if (vm.oneDay) "" else dates + "\n") + tCount(s.count, "{0} entry", "{0} entries") + " · " + t("{0} total", d.money(s.total)),
        actions = {
            if (selecting) {
                Text(t("{0} selected", selected.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
                TextButton(onClick = { pickPerson = true }) { Icon(Icons.Filled.Person, null); Text(" " + t("Spent by")) }
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, t("Cancel selection")) }
            } else {
                app.khutru.ui.txn.SearchToggle(searchOpen, onOpen = { searchOpen = true }, onClose = ::closeSearch, label = t("Search these entries"))
                app.khutru.ui.txn.FilterButton(toolCount) { filtering = true }
            }
        },
    ) {
        if (!s.ready) return@KPage
        if (searchOpen) item(key = "search") {
            app.khutru.ui.txn.CompactSearchField(s.query, vm::setSearch, placeholder = t("Search these entries"), autoFocus = s.query.isBlank(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        // One day's entries: step to the day before or after.
        if (vm.oneDay) item(key = "day") {
            app.khutru.ui.components.KCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.shiftDay(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Day before")) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(d.date(day), style = MaterialTheme.typography.titleMedium)
                        Text(d.altDate(day), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.shiftDay(1) }, enabled = day < today) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Day after"))
                    }
                }
            }
        }
        // What is on, each with ✕ to take it off; tapping one opens the sheet.
        if (toolCount > 0) item(key = "tools") {
            app.khutru.ui.txn.ActiveFilterChips(s.filter, s.personFilter, s.sort, choices, onOpen = { filtering = true },
                onFilter = vm::setFilter, onPerson = vm::setPerson, onSort = vm::setSort, onClear = vm::clearTools)
        }
        bulkMessage?.let { msg ->
            item(key = "bulk") {
                Text(msg, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                LaunchedEffect(msg) { delay(3000); vm.bulkMessage.value = null }
            }
        }
        if (s.days.isEmpty()) item(key = "empty") {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, t("No entries"),
                if (s.query.isNotBlank()) t("No entry matches \"{0}\".", s.query.trim()) else if (toolCount > 0) t("None match these filters.") else null)
        }
        s.days.forEach { (day, list) ->
            if (day == null) item(key = "h-sorted") {
                Text(t("{0} first", t(s.sort.label)), Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else item(key = "h-$day") {
                val head = d.dayHeader(day)
                Row(Modifier.animateItem().fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Bottom) {
                    Text(if (day == today || day == today.minusDays(1)) "$head · ${d.shortDate(day)}" else head, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val sum = list.sumOf { it.counted + (s.charges[it.t.txn.id] ?: 0) }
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
                Column(Modifier.animateItem().padding(horizontal = 16.dp).fillMaxWidth()
                    .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(top = if (i == 0) 4.dp else 0.dp, bottom = if (i == last) 4.dp else 0.dp)) {
                    if (i > 0) Box(Modifier.padding(start = 68.dp, end = 16.dp)) { KDivider() }
                    TxnRow(t, s.categories, s.accountNames, s.accountCurrency,
                        onClick = { if (selecting) vm.toggleSelect(t.txn.id) else onOpenTxn(t.txn.id) }, showDate = day == null,
                        personNames = personNames, onLongClick = { vm.toggleSelect(t.txn.id) }, selected = t.txn.id in selected,
                        charge = s.charges[t.txn.id])
                    if (e.counted != t.txn.amount && (t.txn.type == TxnType.EXPENSE || t.txn.type == TxnType.INCOME)) Text(app.khutru.ui.i18n.t("Counted here: {0}", d.money(e.counted)),
                        Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    // Only what the report has not already narrowed to (a category report offers no category, and so on).
    if (filtering) app.khutru.ui.txn.EntryFilterSheet(s.filter, s.personFilter, s.sort, choices,
        onDismiss = { filtering = false }, onFilter = vm::setFilter, onPerson = vm::setPerson, onSort = vm::setSort, onClear = vm::clearTools,
        showType = vm.query.type == null, showCategory = vm.query.category == null, showAccount = vm.query.account == null,
        showPerson = vm.query.person == null)
    if (pickPerson) app.khutru.ui.components.KSheet(t("Spent by"), onDismiss = { pickPerson = false },
        secondaryLabel = t("Nobody (clear)"), onSecondary = { vm.assignSelected(null); pickPerson = false }) {
        Text(tCount(selected.size, "For the {0} selected entry (expenses only).", "For the {0} selected entries (expenses only)."), Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.people.isEmpty()) Text(t("Add people first: More → People."), Modifier.padding(start = 4.dp))
        app.khutru.ui.components.KSheetOptions {
            s.people.forEach { p ->
                app.khutru.ui.components.KSheetOption(p.name, false, onClick = { vm.assignSelected(p.id); pickPerson = false },
                    icon = androidx.compose.material.icons.Icons.Filled.Person)
            }
        }
    }
}
