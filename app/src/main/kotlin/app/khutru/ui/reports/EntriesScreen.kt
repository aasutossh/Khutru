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
    val days: List<Pair<LocalDate, List<CountedEntry>>> = emptyList(),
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
    private val query = EntriesQuery(
        type = handle.get<String>("type")?.let { runCatching { TxnType.valueOf(it) }.getOrNull() },
        category = handle.get<String>("cat"), exact = handle.get<String>("exact") == "1",
        person = handle.get<String>("person"), account = handle.get<String>("account"),
    )
    /** Entries picked with a long press, to set who spent them. */
    val selected = MutableStateFlow<Set<String>>(emptySet())
    val bulkMessage = MutableStateFlow<String?>(null)

    // The database reads only the date range (and account); the rest is filtered here.
    val state: StateFlow<EntriesState> = combine(
        c.txns.observeRange(query.account, from, to), c.categories.categories, c.accounts.accounts, c.settings.display, c.people.people,
    ) { txns, cats, accs, disp, people ->
        val rows = EntriesFilter.apply(txns, query, cats, accs, disp.homeCurrency)
        EntriesState(
            ready = true,
            days = rows.groupBy { java.time.Instant.ofEpochMilli(it.t.txn.date).atZone(zone).toLocalDate() }
                .toSortedMap(compareByDescending { it }).map { it.key to it.value },
            count = rows.size, total = rows.sumOf { it.counted },
            categories = cats.associateBy { it.id }, accountNames = accs.associate { it.id to it.name },
            accountCurrency = accs.associate { it.id to it.currency }, people = people,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntriesState())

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
    val selecting = selected.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { vm.clearSelection() }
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
            }
        },
    ) {
        if (!s.ready) return@KPage
        if (s.people.isNotEmpty() && !selecting && s.days.isNotEmpty()) item(key = "hint") {
            Text("Long-press entries to set who spent them in bulk.", Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        bulkMessage?.let { msg ->
            item(key = "bulk") {
                Text(msg, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                LaunchedEffect(msg) { delay(3000); vm.bulkMessage.value = null }
            }
        }
        if (s.days.isEmpty()) item(key = "empty") {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, "No entries", "Entries behind this number will show here.")
        }
        s.days.forEach { (day, list) ->
            item(key = "h-$day") {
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
                        onClick = { if (selecting) vm.toggleSelect(t.txn.id) else onOpenTxn(t.txn.id) }, showDate = false,
                        personNames = personNames, onLongClick = { vm.toggleSelect(t.txn.id) }, selected = t.txn.id in selected)
                    if (e.counted != t.txn.amount && (t.txn.type == TxnType.EXPENSE || t.txn.type == TxnType.INCOME)) Text("Counted here: " + d.money(e.counted),
                        Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (pickPerson) AlertDialog(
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
