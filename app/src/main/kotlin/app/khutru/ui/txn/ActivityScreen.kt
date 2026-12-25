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
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.AllInclusive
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
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
    /** Day groups; one group with a null day when sorted by amount. */
    val days: List<Pair<LocalDate?, List<TxnWithLines>>> = emptyList(),
    val sort: EntrySort = EntrySort.NEWEST,
    val income: Long = 0,
    val expense: Long = 0,
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val people: List<app.khutru.data.db.PersonEntity> = emptyList(),
    /** Spent-by filter: null = everyone, [NOT_SET] = expenses without a person, else a person id. */
    val personFilter: String? = null,
    val filter: ActivityFilter = ActivityFilter(),
    /** Every date, not one month or range ("All time"). */
    val allTime: Boolean = false,
    /** All time hit [ALL_TIME_LIMIT]: only the newest are listed. */
    val limited: Boolean = false,
    val accounts: List<app.khutru.data.db.AccountEntity> = emptyList(),
    val tags: List<app.khutru.data.db.TagEntity> = emptyList(),
    /** Bank charges by the entry they were saved with (shown on its row, not as rows of their own). */
    val charges: Map<String, Long> = emptyMap(),
)

const val NOT_SET = "-"

/** Search shows at most this many matches, newest first. */
const val SEARCH_LIMIT = 500
/** "All time" lists at most this many entries, newest first. */
const val ALL_TIME_LIMIT = 1000

/** Yes/no conditions an entry can be filtered on. */
enum class EntryExtra(private val en: String) {
    NOTE("Has a note"), RECEIPT("Has a receipt photo"), SMS("Added from SMS or wallet alert"), BILL("Bill or subscription payment"),
    SPLIT("Split across categories");

    /** Shown in the app's language. */
    val label: String get() = t(en)
}

/**
 * Activity's filters besides spent by. Each set is "any of these" (empty = no filter). A category includes its
 * subcategories ([NOT_SET] = no category); an account matches money out of or into it; [min]/[max] are minor units
 * of the part that counts.
 */
data class ActivityFilter(
    val types: Set<TxnType> = emptySet(),
    val categories: Set<String> = emptySet(),
    val accounts: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val min: Long? = null,
    val max: Long? = null,
    val extras: Set<EntryExtra> = emptySet(),
) {
    /** Chips shown for what is on: one per chosen item. */
    val count get() = types.size + categories.size + accounts.size + tags.size + extras.size + (if (min != null || max != null) 1 else 0)

    /** For a route: "t=EXPENSE,INCOME;c=id,id;a=…;g=…;lo=100;hi=900;x=NOTE" (empty parts left out). */
    fun encode(): String = listOfNotNull(
        types.takeIf { it.isNotEmpty() }?.joinToString(",", "t=") { it.name },
        categories.takeIf { it.isNotEmpty() }?.joinToString(",", "c="),
        accounts.takeIf { it.isNotEmpty() }?.joinToString(",", "a="),
        tags.takeIf { it.isNotEmpty() }?.joinToString(",", "g="),
        min?.let { "lo=$it" }, max?.let { "hi=$it" },
        extras.takeIf { it.isNotEmpty() }?.joinToString(",", "x=") { it.name },
    ).joinToString(";")

    companion object {
        fun decode(s: String?): ActivityFilter {
            if (s.isNullOrBlank()) return ActivityFilter()
            val parts = s.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            fun list(k: String) = parts[k]?.split(',')?.filter { it.isNotBlank() }.orEmpty()
            return ActivityFilter(
                types = list("t").mapNotNullTo(HashSet()) { runCatching { TxnType.valueOf(it) }.getOrNull() },
                categories = list("c").toSet(), accounts = list("a").toSet(), tags = list("g").toSet(),
                min = parts["lo"]?.toLongOrNull(), max = parts["hi"]?.toLongOrNull(),
                extras = list("x").mapNotNullTo(HashSet()) { runCatching { EntryExtra.valueOf(it) }.getOrNull() },
            )
        }

        /** The chosen categories and their subcategories; null when none chosen (or only [NOT_SET]). */
        fun categorySet(chosen: Set<String>, categories: List<CategoryEntity>): Set<String>? {
            val ids = chosen - NOT_SET
            if (ids.isEmpty()) return null
            return ids + categories.filter { it.parentId in ids }.map { it.id }
        }

        /**
         * Whether [t] passes [f], and the part of it that counts toward In/Out: the lines in the chosen categories (a
         * split bill counts only its Groceries part), else the whole amount. Null = filtered out. [tagged] and
         * [withReceipt] are the entries with a chosen tag / a receipt (needed only when those filters are on).
         */
        fun counted(t: TxnWithLines, f: ActivityFilter, cats: Set<String>?, known: Set<String>,
                    tagged: Set<String> = emptySet(), withReceipt: Set<String> = emptySet()): Long? {
            val x = t.txn
            if (f.types.isNotEmpty() && x.type !in f.types) return null
            if (f.accounts.isNotEmpty() && x.accountId !in f.accounts && x.toAccountId !in f.accounts) return null
            if (f.tags.isNotEmpty() && x.id !in tagged) return null
            val lines = t.lines.filter { !it.deleted }
            for (e in f.extras) when (e) {
                EntryExtra.NOTE -> if (x.note.isNullOrBlank()) return null
                EntryExtra.RECEIPT -> if (x.id !in withReceipt) return null
                EntryExtra.SMS -> if (x.source != app.khutru.data.db.TxnSource.SMS && x.source != app.khutru.data.db.TxnSource.NOTIFICATION) return null
                EntryExtra.BILL -> if (x.recurringId == null) return null
                EntryExtra.SPLIT -> if (lines.size < 2) return null
            }
            val amount = if (f.categories.isEmpty()) x.amount else {
                val none = NOT_SET in f.categories
                if (lines.isEmpty()) { if (none) x.amount else return null }
                else {
                    val hit = lines.filter { l -> (cats != null && l.categoryId in cats) || (none && (l.categoryId == null || l.categoryId !in known)) }
                    if (hit.isEmpty()) return null
                    hit.sumOf { it.amount }
                }
            }
            if (f.min != null && amount < f.min) return null
            if (f.max != null && amount > f.max) return null
            return amount
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(private val c: AppContainer) : ViewModel() {
    private val born = System.nanoTime()
    private val zone = ZoneId.systemDefault()
    private val anchor = MutableStateFlow(LocalDate.now(zone))
    private val query = MutableStateFlow("")
    private val range = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    private val personFilter = MutableStateFlow<String?>(null)
    private val filter = MutableStateFlow(ActivityFilter())
    private val allTime = MutableStateFlow(false)
    private val sort = MutableStateFlow(EntrySort.NEWEST)
    /** Entries picked with a long press, for bulk actions. */
    val selected = MutableStateFlow<Set<String>>(emptySet())
    private val filters = combine(query, personFilter, c.people.spenders, filterLookups(c, filter), c.tags.tags) { q, p, people, look, tags ->
        Filters(q, p, people, look.first, look.second, tags)
    }
    private data class Filters(val q: String, val person: String?, val people: List<app.khutru.data.db.PersonEntity>,
                               val tagged: Set<String>, val withReceipt: Set<String>, val tags: List<app.khutru.data.db.TagEntity>)

    private data class Load(val q: String?, val from: Long, val to: Long, val limit: Int, val f: ActivityFilter, val cats: Set<String>?)

    /** Month containing the anchor, in the user's calendar. */
    private fun monthRange(anchor: LocalDate, mode: CalendarMode): Pair<LocalDate, LocalDate> =
        if (mode == CalendarMode.BS) {
            val b = BsDate.fromLocalDate(anchor)
            b.firstDayOfMonth().toLocalDate() to b.lastDayOfMonth().toLocalDate()
        } else anchor.withDayOfMonth(1) to anchor.withDayOfMonth(anchor.lengthOfMonth())

    // Searching asks the database across every entry (newest SEARCH_LIMIT matches), a moment after typing stops;
    // otherwise the chosen range, or the month.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    // The type, account and category filters run in the database too, so "All time" lists the newest matches.
    private val dates = combine(anchor, c.settings.display, range, allTime) { a, d, r, all ->
        if (all) Triple(0L, Long.MAX_VALUE, ALL_TIME_LIMIT)
        else (r ?: monthRange(a, d.calendar)).let { (from, to) ->
            Triple(from.atStartOfDay(zone).toInstant().toEpochMilli(), to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, Int.MAX_VALUE)
        }
    }
    private val txns = combine(dates, query.debounce { if (it.isBlank()) 0L else 250L }, filter, c.categories.categories) { (from, to, limit), q, f, cats ->
        Load(q.trim().ifBlank { null }, from, to, limit, f, ActivityFilter.categorySet(f.categories, cats))
    }.distinctUntilChanged()
        .flatMapLatest { l ->
            if (l.q != null) c.db.txns().observeSearch("%" + l.q.replace("\\", "").replace("%", "").replace("_", "") + "%", SEARCH_LIMIT)
            else {
                val f = l.f
                // "No category" needs entries without a matching line, so the database leaves categories to us then.
                val dbCats = l.cats?.takeIf { NOT_SET !in f.categories }
                c.db.txns().observeFiltered(l.from, l.to, f.types.isEmpty(), f.types.map { it.name }, f.accounts.isEmpty(), f.accounts.toList(),
                    dbCats == null, dbCats?.toList() ?: emptyList(), f.tags.isEmpty(), f.tags.toList(),
                    // The amount bounds apply to the category's part; the whole entry is at least that, so only min is safe here then.
                    f.min, if (f.categories.isEmpty()) f.max else null, l.limit)
            }
        }

    private val period = combine(anchor, range, allTime, filter, sort) { a, r, all, f, o -> listOf(a, r, all, f, o) }
    val state: StateFlow<ActivityState> = combine(txns, filters, period, combine(c.accounts.accounts, c.owed.book) { x, y -> x to y }, c.categories.categories) { list, f, per, (accs, book), cats -> app.khutru.perf("activity ${list.size} entries, ${(System.nanoTime() - born) / 1_000_000} ms after open") {
        val a = per[0] as LocalDate
        @Suppress("UNCHECKED_CAST") val r = per[1] as Pair<LocalDate, LocalDate>?
        val all = per[2] as Boolean
        val af = per[3] as ActivityFilter
        val order = per[4] as EntrySort
        val q = f.q; val pf = f.person; val people = f.people
        val catMap = cats.associateBy { it.id }
        val names = accs.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        val catSet = ActivityFilter.categorySet(af.categories, cats)
        val known = catMap.keys
        // Each entry with the amount that counts toward In/Out (its category part, for a category filter).
        val amounts = HashMap<String, Long>()
        val byFilter = list.filter { t -> ActivityFilter.counted(t, af, catSet, known, f.tagged, f.withReceipt)?.also { amounts[t.txn.id] = it } != null }
        val byPerson = when (pf) {
            null -> byFilter
            NOT_SET -> byFilter.filter { it.txn.type == TxnType.EXPENSE && it.txn.spentBy == null }
            else -> byFilter.filter { it.txn.spentBy == pf }
        }
        val filtered = if (q.isBlank()) byPerson else byPerson.filter { t ->
            val catNames = t.lines.mapNotNull { l -> l.categoryId?.let { catMap[it]?.name } }
            (listOf(t.txn.title, t.txn.note ?: "", names[t.txn.accountId] ?: "", t.txn.spentBy?.let { personNames[it] } ?: "") + catNames)
                .any { it.contains(q, ignoreCase = true) }
        }
        val others = othersIds(accs)
        val (rows, charges) = withCharges(filtered, book)
        ActivityState(
            monthAnchor = a, range = r, query = q, charges = charges,
            days = EntrySort.arrange(rows, order, zone, { it.txn.date }, { amounts[it.txn.id] ?: it.txn.amount }), sort = order,
            // Totals leave out accounts held for others; their entries are still listed.
            income = filtered.filter { it.txn.type == TxnType.INCOME && it.txn.accountId !in others }.sumOf { amounts[it.txn.id] ?: it.txn.amount },
            expense = filtered.filter { it.txn.type == TxnType.EXPENSE && it.txn.accountId !in others }.sumOf { amounts[it.txn.id] ?: it.txn.amount },
            categories = catMap, accountNames = names, accountCurrency = accs.associate { it.id to it.currency },
            people = people, personFilter = pf, filter = af, allTime = all,
            limited = all && q.isBlank() && list.size >= ALL_TIME_LIMIT, accounts = accs.filter { !it.archived }, tags = f.tags,
        )
    } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityState())

    fun setRange(from: LocalDate, to: LocalDate) {
        allTime.value = false
        range.value = from to to
    }
    fun clearRange() { range.value?.let { anchor.value = it.second }; range.value = null; allTime.value = false }
    /** This month (0) or one before (-1), as a whole month. */
    fun showMonth(delta: Long, mode: CalendarMode) {
        range.value = null; allTime.value = false; anchor.value = LocalDate.now(zone); if (delta != 0L) shiftMonth(delta, mode)
    }
    fun showAllTime() { range.value = null; allTime.value = true }
    fun setFilter(f: ActivityFilter) { filter.value = f }
    fun setSort(o: EntrySort) { sort.value = o }
    fun clearFilters() { filter.value = ActivityFilter(); personFilter.value = null; sort.value = EntrySort.NEWEST }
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
        bulkMessage.value = tCount(n, "Updated {0} entry", "Updated {0} entries") + (if (n < selected.value.size) t(" (only expenses have a person)") else "")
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
    var pickPeriod by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    val filterCount = toolCount(s.filter, s.personFilter, s.sort)
    val choices = remember(s.categories, s.accounts, s.people, s.tags) { FilterChoices(s.categories, s.accounts, s.people, s.tags) }
    val selecting = selected.isNotEmpty()
    // Typing in the search box searches every entry; the month switcher steps aside meanwhile.
    val searching = s.query.isNotBlank()
    // The search box shows only once the search icon is tapped (it took a row of space on every visit).
    var searchOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(searching) }
    fun closeSearch() { vm.setQuery(""); searchOpen = false }
    androidx.activity.compose.BackHandler(enabled = selecting) { vm.clearSelection() }
    androidx.activity.compose.BackHandler(enabled = !selecting && (searching || searchOpen)) { closeSearch() }
    val personNames = s.people.associate { it.id to it.name }
    KPage(
        title = t("Activity"),
        contentPadding = contentPadding,
        actions = {
            if (selecting) {
                Text(t("{0} selected", selected.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
                TextButton(onClick = vm::selectAllShown) { Text(t("All")) }
                TextButton(onClick = { pickPerson = true }) { Icon(Icons.Filled.Person, null); Text(" " + t("Spent by")) }
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, t("Cancel selection")) }
            } else {
                SearchToggle(searchOpen, onOpen = { searchOpen = true }, onClose = ::closeSearch, label = t("Search all entries"))
                FilterButton(filterCount) { filtering = true }
            }
        },
    ) {
        if (searchOpen) item(key = "search") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                CompactSearchField(s.query, vm::setQuery, placeholder = t("Search all entries"), autoFocus = !searching, modifier = Modifier.fillMaxWidth())
                if (searching) Text(
                    s.days.sumOf { it.second.size }.let { n -> if (n >= SEARCH_LIMIT) t("Newest {0} matches shown: add a word to narrow it down", n) else t("{0} found in all entries", n) },
                    Modifier.padding(start = 8.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!searching) item(key = "period") {
            KCard(padding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!s.allTime) IconButton(onClick = { vm.shift(-1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Previous")) }
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Change dates")) { pickPeriod = true }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(periodLabel(s, d), style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Filled.ArrowDropDown, null)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(t("In {0}", d.money(s.income, compact = true)), color = MoneyColors.income(), style = MaterialTheme.typography.labelLarge)
                            Text(t("Out {0}", d.money(s.expense, compact = true)), color = MoneyColors.expense(), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (!s.allTime) IconButton(onClick = { vm.shift(1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Next")) }
                }
                if (s.range != null || s.allTime) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    androidx.compose.material3.InputChip(selected = true, onClick = vm::clearRange, label = { Text(t("Back to this month")) },
                        trailingIcon = { Icon(Icons.Filled.Close, t("Clear dates"), Modifier.size(18.dp)) })
                }
                if (s.limited) Text(t("Newest {0} shown", ALL_TIME_LIMIT), Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // The filters that are on, each with ✕ to take it off; tapping one opens the filter sheet.
        if (filterCount > 0) item(key = "filters") {
            ActiveFilterChips(s.filter, s.personFilter, s.sort, choices, onOpen = { filtering = true },
                onFilter = vm::setFilter, onPerson = vm::setPersonFilter, onSort = vm::setSort, onClear = vm::clearFilters)
        }
        bulkMessage?.let { msg ->
            item(key = "bulk") {
                Text(msg, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                androidx.compose.runtime.LaunchedEffect(msg) { kotlinx.coroutines.delay(3000); vm.bulkMessage.value = null }
            }
        }
        if (s.days.isEmpty()) item(key = "empty") {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, t("Nothing here"),
                when {
                    searching -> t("No entry matches \"{0}\".", s.query)
                    filterCount > 0 && !s.allTime -> t("None in these dates. Tap the dates above for All time.")
                    filterCount > 0 -> t("No entry matches these filters.")
                    else -> t("Tap + to add one.")
                })
        }
        // Today and yesterday also show the date beside their name.
        val today = LocalDate.now(d.zone)
        s.days.forEach { (day, list) ->
            if (day == null) item(key = "h-sorted") {
                Text(tCount(list.size, "{0} entry, {1} first", "{0} entries, {1} first").replace("{1}", s.sort.label.lowercase()),
                    Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else item(key = "h-$day") {
                val net = list.sumOf { when (it.txn.type) { TxnType.INCOME -> it.txn.amount; TxnType.EXPENSE -> -it.txn.amount; else -> 0 } - (s.charges[it.txn.id] ?: 0) }
                val head = d.dayHeader(day)
                // Tapping a day's label shows just that day.
                // Pressed area inset and rounded like the day's card below, not a band across the screen.
                Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 16.dp).clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = s.range?.let { it.first == day && it.second == day } != true, onClickLabel = t("Show only this day")) {
                    vm.setQuery(""); vm.setRange(day, day)
                }.heightIn(min = 48.dp).padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                    Text(if (day == today || day == today.minusDays(1)) "$head · ${d.shortDate(day)}" else head, Modifier.weight(1f),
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
                // animateItem: on add, delete or filter, rows glide to their new place and new ones fade in.
                Column(Modifier.animateItem().padding(horizontal = 16.dp).fillMaxWidth()
                    .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(top = if (i == 0) 4.dp else 0.dp, bottom = if (i == last) 4.dp else 0.dp)) {
                    if (i > 0) Box(Modifier.padding(start = 68.dp, end = 16.dp)) { KDivider() }
                    TxnRow(t, s.categories, s.accountNames, s.accountCurrency,
                        onClick = { if (selecting) vm.toggleSelect(t.txn.id) else onOpenTxn(t.txn.id) }, showDate = day == null,
                        personNames = personNames, onLongClick = { vm.toggleSelect(t.txn.id) }, selected = t.txn.id in selected, charge = s.charges[t.txn.id])
                }
            }
        }
    }
    if (pickRange) {
        val (a, b) = s.range ?: d.monthBounds(s.monthAnchor)
        app.khutru.ui.components.KDateRangePickerDialog(a, b, onDismiss = { pickRange = false }) { from, to -> pickRange = false; vm.setRange(from, to) }
    }
    if (pickPeriod) app.khutru.ui.components.KSheet(t("Show"), onDismiss = { pickPeriod = false }) {
        val now = LocalDate.now()
        val thisMonth = !s.allTime && s.range == null && d.monthBounds(s.monthAnchor) == d.monthBounds(now)
        app.khutru.ui.components.KSheetOptions {
            app.khutru.ui.components.KSheetOption(t("This month"), thisMonth, { vm.showMonth(0, d.settings.calendar); pickPeriod = false }, Icons.Filled.Today)
            app.khutru.ui.components.KSheetOption(t("Last month"), false, { vm.showMonth(-1, d.settings.calendar); pickPeriod = false }, Icons.Filled.CalendarMonth)
            app.khutru.ui.components.KSheetOption(t("All time"), s.allTime, { vm.showAllTime(); pickPeriod = false }, Icons.Filled.AllInclusive)
            app.khutru.ui.components.KSheetOption(t("Pick dates…"), s.range != null, { pickPeriod = false; pickRange = true }, Icons.Filled.DateRange)
        }
    }
    if (filtering) EntryFilterSheet(s.filter, s.personFilter, s.sort, choices, onDismiss = { filtering = false },
        onFilter = vm::setFilter, onPerson = vm::setPersonFilter, onSort = vm::setSort, onClear = vm::clearFilters)
    if (pickPerson) app.khutru.ui.components.KSheet(t("Spent by"), onDismiss = { pickPerson = false },
        secondaryLabel = t("Nobody (clear)"), onSecondary = { vm.assignSelected(null); pickPerson = false }) {
        Text(tCount(selected.size, "For the {0} selected entry (expenses only).", "For the {0} selected entries (expenses only)."), Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.people.isEmpty()) Text(t("Add people first: More → People."), Modifier.padding(start = 4.dp))
        app.khutru.ui.components.KSheetOptions {
            s.people.forEach { p ->
                app.khutru.ui.components.KSheetOption(p.name, false, onClick = { vm.assignSelected(p.id); pickPerson = false },
                    icon = Icons.Filled.Person)
            }
        }
    }
}

internal fun typeLabel(type: TxnType) = t(when (type) {
    TxnType.EXPENSE -> "Expenses"; TxnType.INCOME -> "Income"; TxnType.TRANSFER -> "Transfers"; TxnType.ADJUSTMENT -> "Adjustments"
})

/**
 * The entries with a chosen tag and those with a receipt, for [ActivityFilter.counted]; read only while those filters
 * are on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun filterLookups(c: AppContainer, filter: kotlinx.coroutines.flow.Flow<ActivityFilter>): kotlinx.coroutines.flow.Flow<Pair<Set<String>, Set<String>>> =
    filter.map { it.tags to (EntryExtra.RECEIPT in it.extras) }.distinctUntilChanged().flatMapLatest { (tags, receipts) ->
        combine(
            if (tags.isEmpty()) kotlinx.coroutines.flow.flowOf(emptyList()) else c.db.tags().observeTxnIdsWith(tags.toList()),
            if (receipts) c.db.attachments().observeTxnIds() else kotlinx.coroutines.flow.flowOf(emptyList()),
        ) { a, b -> a.toSet() to b.toSet() }
    }

/** How many sort/filter choices are on (the badge on the button). */
internal fun toolCount(f: ActivityFilter, person: String?, sort: EntrySort) =
    f.count + (if (person != null) 1 else 0) + (if (sort != EntrySort.NEWEST) 1 else 0)


/** The Sort and filter button: a badge counts what is on. */
@Composable
internal fun FilterButton(count: Int, onClick: () -> Unit) = IconButton(onClick = onClick) {
    androidx.compose.material3.BadgedBox(badge = { if (count > 0) androidx.compose.material3.Badge { Text("$count") } }) {
        Icon(Icons.Filled.FilterList, if (count > 0) t("Sort and filter, {0} on", count) else t("Sort and filter"))
    }
}

/** Order of an entry list. Newest/oldest keep the day headings; by amount it is one list with dates on the rows. */
enum class EntrySort(private val en: String) {
    NEWEST("Newest"), OLDEST("Oldest"), LARGEST("Largest"), SMALLEST("Smallest");

    /** Shown in the app's language. */
    val label: String get() = t(en)

    val byDay get() = this == NEWEST || this == OLDEST

    companion object {
        /** [items] grouped by day (null day = one group, for amount order), in [sort] order. */
        fun <T> arrange(items: List<T>, sort: EntrySort, zone: ZoneId, date: (T) -> Long, amount: (T) -> Long): List<Pair<LocalDate?, List<T>>> =
            when (sort) {
                NEWEST, OLDEST -> items.groupBy { java.time.Instant.ofEpochMilli(date(it)).atZone(zone).toLocalDate() }
                    .toSortedMap(if (sort == NEWEST) compareByDescending { it } else compareBy { it })
                    .map { (k, v) -> k to (if (sort == NEWEST) v.sortedByDescending(date) else v.sortedBy(date)) }
                LARGEST -> if (items.isEmpty()) emptyList() else listOf(null to items.sortedByDescending(amount))
                SMALLEST -> if (items.isEmpty()) emptyList() else listOf(null to items.sortedBy(amount))
            }
    }
}


private fun periodLabel(s: ActivityState, d: app.khutru.ui.components.Display): String {
    if (s.allTime) return t("All time")
    val r = s.range ?: return d.month(s.monthAnchor)
    return d.range(r.first, r.second)
}

/** The top-bar search icon: opens the search box (which then shows under the title); ✕ closes and clears it. */
@Composable
internal fun SearchToggle(open: Boolean, onOpen: () -> Unit, onClose: () -> Unit, label: String) =
    if (open) IconButton(onClick = onClose) { Icon(Icons.Filled.Close, t("Close search")) }
    else IconButton(onClick = onOpen) { Icon(Icons.Filled.Search, label) }

/** Rounded, borderless search box: a 48dp pill, not a full 56dp text field. */
@Composable
fun CompactSearchField(query: String, onChange: (String) -> Unit, placeholder: String = t("Search entries"), modifier: Modifier = Modifier, autoFocus: Boolean = true) {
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
                    Icon(Icons.Filled.Close, t("Clear"), Modifier.size(18.dp))
                }
            }
        },
    )
}

private fun othersIds(accs: List<app.khutru.data.db.AccountEntity>): Set<String> = accs.filter { it.excludeFromReports }.mapTo(HashSet()) { it.id }
