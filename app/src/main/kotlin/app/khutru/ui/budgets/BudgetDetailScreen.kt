package app.khutru.ui.budgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.khutru.data.BudgetCard
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.cardRow
import app.khutru.ui.components.colorOf
import app.khutru.ui.container
import app.khutru.ui.txn.TxnRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import app.khutru.ui.i18n.t

/** One top-level category's share of a budget. */
data class BudgetSlice(val category: CategoryEntity?, val amount: Long)

data class BudgetDetailState(
    val loaded: Boolean = false,
    /** Null once loaded = the budget was deleted. */
    val card: BudgetCard? = null,
    val slices: List<BudgetSlice> = emptyList(),
    /** The entries it counts, newest first by day; the Long is the part counted (a split counts its matching lines). */
    val days: List<Pair<LocalDate, List<Pair<TxnWithLines, Long>>>> = emptyList(),
    val categories: Map<String, CategoryEntity> = emptyMap(),
    val accountNames: Map<String, String> = emptyMap(),
    val accountCurrency: Map<String, String> = emptyMap(),
    val personNames: Map<String, String> = emptyMap(),
)

/**
 * A budget's own page: how it is going, which categories took it, and the entries it counts, for the current period.
 * Counts what the budget card counts: expense lines in its categories (all when none), on home-currency accounts the
 * reports include.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetDetailViewModel(c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    private val zone = ZoneId.systemDefault()

    private val card = c.budgets.cards(c.categories.categories).map { cards -> cards.firstOrNull { it.budget.id == id } }

    val state: StateFlow<BudgetDetailState> = card.distinctUntilChanged().flatMapLatest { card ->
        if (card == null) return@flatMapLatest flowOf(BudgetDetailState(loaded = true))
        val r = card.progress.range
        val from = r.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = r.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        combine(c.txns.observeRange(null, from, to), c.categories.categories, c.accounts.accounts, c.settings.display, c.people.spenders) { txns, cats, accs, disp, people ->
            val included = accs.filter { it.currency == disp.homeCurrency && !it.excludeFromReports }.mapTo(HashSet()) { it.id }
            val counted = card.spec.categoryIds
            val rows = txns.mapNotNull { t ->
                if (t.txn.type != TxnType.EXPENSE || t.txn.accountId !in included) return@mapNotNull null
                val lines = t.lines.filter { !it.deleted && (counted.isEmpty() || it.categoryId in counted) }
                if (lines.isEmpty()) null else t to lines
            }
            val catMap = cats.associateBy { it.id }
            fun top(id: String?): CategoryEntity? = id?.let { catMap[it] }?.let { c -> c.parentId?.let { catMap[it] } ?: c }
            val slices = rows.flatMap { it.second }.groupBy { top(it.categoryId)?.id }
                .map { (k, ls) -> BudgetSlice(k?.let { catMap[it] }, ls.sumOf { it.amount }) }
                .filter { it.amount > 0 }.sortedByDescending { it.amount }
            BudgetDetailState(
                loaded = true, card = card, slices = slices,
                days = rows.map { (t, ls) -> t to ls.sumOf { it.amount } }
                    .groupBy { java.time.Instant.ofEpochMilli(it.first.txn.date).atZone(zone).toLocalDate() }
                    .toSortedMap(compareByDescending { it }).map { it.key to it.value },
                categories = catMap, accountNames = accs.associate { it.id to it.name },
                accountCurrency = accs.associate { it.id to it.currency }, personNames = people.associate { it.id to it.name },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetDetailState())

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { BudgetDetailViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun BudgetDetailScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onOpenTxn: (String) -> Unit,
                       vm: BudgetDetailViewModel = viewModel(factory = BudgetDetailViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    // Deleted from its edit page: nothing left to show.
    LaunchedEffect(s.loaded, s.card) { if (s.loaded && s.card == null) onBack() }
    val card = s.card ?: return
    KPage(
        title = card.budget.name, onBack = onBack,
        actions = { IconButton(onClick = { onEdit(card.budget.id) }) { Icon(Icons.Filled.Edit, t("Edit budget")) } },
    ) {
        item(key = "progress") {
            KCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { BudgetProgressBody(card, showName = false) } }
        }
        if (s.slices.isNotEmpty()) {
            item(key = "cats-h") { KSectionLabel(t("Where it went")) }
            item(key = "cats") {
                KCard {
                    val total = s.slices.sumOf { it.amount }.coerceAtLeast(1)
                    s.slices.forEachIndexed { i, sl ->
                        if (i > 0) KDivider()
                        val tint = colorOf(sl.category?.color, MaterialTheme.colorScheme.primary)
                        Row(Modifier.fillMaxWidth().cardRow().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBadge(KIcons.of(sl.category?.icon), tint)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row {
                                    Text(sl.category?.name ?: t("No category"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                    Text(d.money(sl.amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                }
                                LinearProgressIndicator(progress = { sl.amount.toFloat() / total }, color = tint,
                                    trackColor = tint.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth().height(6.dp), drawStopIndicator = {})
                            }
                        }
                    }
                }
            }
        }
        item(key = "entries-h") { KSectionLabel(t("Entries")) }
        if (s.days.isEmpty()) item(key = "empty") { EmptyState(Icons.AutoMirrored.Filled.ReceiptLong, t("Nothing spent yet"), t("Entries in this budget show here.")) }
        s.days.forEach { (day, list) ->
            item(key = "h-$day") {
                val head = d.dayHeader(day)
                // Today and Yesterday also show the date; decided by the day, not by the words shown.
                val recent = !day.isBefore(LocalDate.now().minusDays(1)) && !day.isAfter(LocalDate.now())
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                    Text(if (recent) "$head · ${d.shortDate(day)}" else head, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(d.money(list.sumOf { it.second }, compact = true), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val last = list.size - 1
            itemsIndexed(list, key = { _, e -> e.first.txn.id }, contentType = { _, _ -> "row" }) { i, (tx, part) ->
                val big = 24.dp
                val shape = RoundedCornerShape(topStart = if (i == 0) big else 0.dp, topEnd = if (i == 0) big else 0.dp,
                    bottomStart = if (i == last) big else 0.dp, bottomEnd = if (i == last) big else 0.dp)
                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(top = if (i == 0) 4.dp else 0.dp, bottom = if (i == last) 4.dp else 0.dp)) {
                    if (i > 0) Box(Modifier.padding(start = 68.dp, end = 16.dp)) { KDivider() }
                    TxnRow(tx, s.categories, s.accountNames, s.accountCurrency, onClick = { onOpenTxn(tx.txn.id) }, showDate = false,
                        personNames = s.personNames)
                    if (part != tx.txn.amount) Text(t("Counted here: {0}", d.money(part)), Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
