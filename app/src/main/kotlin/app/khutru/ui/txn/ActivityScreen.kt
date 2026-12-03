package app.khutru.ui.txn

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.ZoneId

data class ActivityState(
    val monthAnchor: LocalDate = LocalDate.now(),
    val query: String = "",
    val days: List<Pair<LocalDate, List<TxnWithLines>>> = emptyList(),
    val income: Long = 0,
    val expense: Long = 0,
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(private val c: AppContainer) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    private val anchor = MutableStateFlow(LocalDate.now(zone))
    private val query = MutableStateFlow("")

    /** Month containing the anchor, in the user's calendar. */
    private fun monthRange(anchor: LocalDate, mode: CalendarMode): Pair<LocalDate, LocalDate> =
        if (mode == CalendarMode.BS) {
            val b = BsDate.fromLocalDate(anchor)
            b.firstDayOfMonth().toLocalDate() to b.lastDayOfMonth().toLocalDate()
        } else anchor.withDayOfMonth(1) to anchor.withDayOfMonth(anchor.lengthOfMonth())

    private val txns = combine(anchor, c.settings.display) { a, d -> monthRange(a, d.calendar) }
        .flatMapLatest { (from, to) ->
            c.txns.observeRange(null, from.atStartOfDay(zone).toInstant().toEpochMilli(),
                to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
        }

    val state: StateFlow<ActivityState> = combine(txns, query, anchor, c.accounts.accounts, c.categories.categories) { list, q, a, accs, cats ->
        val catMap = cats.associateBy { it.id }
        val names = accs.associate { it.id to it.name }
        val filtered = if (q.isBlank()) list else list.filter { t ->
            val catNames = t.lines.mapNotNull { l -> l.categoryId?.let { catMap[it]?.name } }
            (listOf(t.txn.title, t.txn.note ?: "", names[t.txn.accountId] ?: "") + catNames).any { it.contains(q, ignoreCase = true) }
        }
        ActivityState(
            monthAnchor = a, query = q,
            days = filtered.groupBy { java.time.Instant.ofEpochMilli(it.txn.date).atZone(zone).toLocalDate() }
                .toSortedMap(compareByDescending { it }).map { it.key to it.value },
            income = filtered.filter { it.txn.type == TxnType.INCOME }.sumOf { it.txn.amount },
            expense = filtered.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount },
            categories = catMap, accountNames = names, accountCurrency = accs.associate { it.id to it.currency },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityState())

    fun shiftMonth(delta: Long, mode: CalendarMode) = anchor.update {
        if (mode == CalendarMode.BS) BsDate.fromLocalDate(it).firstDayOfMonth().plusMonths(delta).toLocalDate()
        else it.withDayOfMonth(1).plusMonths(delta)
    }
    fun setQuery(q: String) { query.value = q }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { ActivityViewModel(container()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(onOpenTxn: (String) -> Unit, contentPadding: PaddingValues, vm: ActivityViewModel = viewModel(factory = ActivityViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        TopAppBar(title = { Text("Activity", fontWeight = FontWeight.Bold) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.shiftMonth(-1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(d.month(s.monthAnchor), style = MaterialTheme.typography.titleMedium)
                Row {
                    Text("In " + d.money(s.income, compact = true), color = MoneyColors.income(), style = MaterialTheme.typography.labelMedium)
                    Text("   Out " + d.money(s.expense, compact = true), color = MoneyColors.expense(), style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = { vm.shiftMonth(1, d.settings.calendar) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
        }
        OutlinedTextField(
            value = s.query, onValueChange = vm::setQuery, singleLine = true, placeholder = { Text("Search title, note, category") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (s.days.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, "Nothing here", "No entries this month. Tap + to add one.")
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            s.days.forEach { (day, list) ->
                item(key = "h-$day") {
                    val net = list.sumOf { when (it.txn.type) { TxnType.INCOME -> it.txn.amount; TxnType.EXPENSE -> -it.txn.amount; else -> 0 } }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
                        Text(d.dayHeader(day), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (net != 0L) Text(d.money(net, compact = true), style = MaterialTheme.typography.labelLarge,
                            color = if (net > 0) MoneyColors.income() else MoneyColors.expense())
                    }
                }
                items(list, key = { it.txn.id }) { t ->
                    androidx.compose.foundation.layout.Box(Modifier.animateItem()) {
                        TxnRow(t, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(t.txn.id) }, showDate = false)
                    }
                }
            }
        }
    }
}
