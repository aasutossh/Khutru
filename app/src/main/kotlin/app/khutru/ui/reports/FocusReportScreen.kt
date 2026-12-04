package app.khutru.ui.reports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.khutru.core.calendar.FiscalYear
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.Ledger
import app.khutru.core.report.PayeeTotal
import app.khutru.core.report.Reports
import app.khutru.core.report.Slice
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

/** Ranges for a focus report. */
enum class FocusRange(val label: String) { LAST_12("12 months"), THIS_FY("This fiscal year"), LAST_FY("Last fiscal year") }

data class FocusReport(
    val title: String,
    /** "category" or "person". */
    val kind: String,
    val range: DateRange,
    val total: Long,
    /** Share of all spending in the range. */
    val share: Double,
    val months: List<FlowBucket>,
    val averageMonth: Long,
    /** Subcategories (category report) or categories (person report). */
    val parts: List<Slice>,
    val titles: List<PayeeTotal>,
    /** Person report: each person's spending, to compare. */
    val people: List<Pair<String, Long>> = emptyList(),
)

/**
 * One category or one person over a longer range: month-by-month trend, what it was made of, what was bought most,
 * and its share of all spending. Reached from Reports.
 */
class FocusReportViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val kind: String = checkNotNull(handle["kind"])
    val id: String = checkNotNull(handle["id"])
    private val zone = ZoneId.systemDefault()
    val choice = MutableStateFlow(FocusRange.LAST_12)

    private fun rangeFor(ch: FocusRange, p: PeriodCalculator, today: LocalDate): DateRange = when (ch) {
        FocusRange.THIS_FY -> FiscalYear.of(today).let { DateRange(it.start, minOf(it.endInclusive, today)) }
        FocusRange.LAST_FY -> FiscalYear.of(today).previous().range
        FocusRange.LAST_12 -> {
            var m = p.periodContaining(today, PeriodType.MONTH); repeat(11) { m = p.previous(m) }
            DateRange(m.start, today)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FocusReport?> = combine(choice, c.settings.display) { ch, d -> ch to d }.flatMapLatest { (ch, disp) ->
        val periods = PeriodCalculator(disp.calendar)
        val range = rangeFor(ch, periods, LocalDate.now(zone))
        val from = range.start.atStartOfDay(zone).toInstant().toEpochMilli()
        combine(c.db.txns().observePostedFrom(from), c.accounts.accounts, c.categories.categories, c.people.people) { txns, accs, cats, people ->
            val entries = txns.map { LedgerMapper.entry(it, zone) }
            fun ledgerOf(list: List<app.khutru.core.report.Entry>) =
                Ledger(accs.map(LedgerMapper::account), cats.map(LedgerMapper::category), list, disp.homeCurrency)
            val all = Reports(ledgerOf(entries), periods)
            val allSpend = all.totals(range).expense.coerceAtLeast(1)
            if (kind == "person") {
                val mine = Reports(ledgerOf(entries.filter { it.spentBy == id }), periods)
                val months = mine.incomeExpense(range, PeriodType.MONTH)
                val total = months.sumOf { it.expense }
                val byPerson = entries.filter { it.type == app.khutru.core.report.EntryType.EXPENSE && it.date in range }
                    .groupBy { it.spentBy }.map { (p, v) -> (people.firstOrNull { it.id == p }?.name ?: "Not set") to v.sumOf { it.amount } }
                    .sortedByDescending { it.second }
                FocusReport(people.firstOrNull { it.id == id }?.name ?: "Person", kind, range, total, total.toDouble() / allSpend, months,
                    months.filter { it.expense > 0 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.expense } / m.size },
                    mine.categoryBreakdown(range, income = false), mine.topPayees(range, 8), byPerson)
            } else {
                val monthly = all.categoryMonthly(range, id)
                val total = monthly.sumOf { it.second }
                val months = monthly.map { (p, v) -> FlowBucket(p, 0, v) }
                FocusReport(cats.firstOrNull { it.id == id }?.name ?: "Category", kind, range, total, total.toDouble() / allSpend, months,
                    monthly.filter { it.second > 0 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.second } / m.size },
                    all.categoryBreakdown(range, income = false, parentId = id).takeIf { it.size > 1 }.orEmpty(), all.topTitlesIn(range, id))
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { FocusReportViewModel(container(), createSavedStateHandle()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusReportScreen(onBack: () -> Unit, onOpenCategory: (String) -> Unit, vm: FocusReportViewModel = viewModel(factory = FocusReportViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val choice by vm.choice.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text(s?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) })
    }) { inner ->
        val r = s ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusRange.entries.forEach { f -> FilterChip(f == choice, { vm.choice.value = f }, label = { Text(f.label) }) }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (r.kind == "person") "${r.title} spent" else "Spent on ${r.title}", style = MaterialTheme.typography.labelLarge)
                        Text(d.money(r.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("${d.percent(r.share)} of all spending · about ${d.money(r.averageMonth / 100 * 100)} a month", style = MaterialTheme.typography.bodyMedium)
                        Text(d.date(r.range.start) + " – " + d.date(r.range.endInclusive), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                FocusCard("Month by month") {
                    IncomeExpenseBars(r.months, r.months.map { d.month(it.period.start).take(3) })
                    r.months.maxByOrNull { it.expense }?.takeIf { it.expense > 0 }?.let {
                        Text("Highest: ${d.month(it.period.start)} · ${d.money(it.expense)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (r.people.size > 1) item {
                FocusCard("Everyone's share") {
                    val total = r.people.sumOf { it.second }.coerceAtLeast(1)
                    r.people.forEachIndexed { i, (name, amount) ->
                        Column(Modifier.padding(vertical = 3.dp)) {
                            Row { Text(name, Modifier.weight(1f)); Text(d.money(amount) + "  " + d.percent(amount.toDouble() / total)) }
                            ShareBar(amount.toFloat() / total, ChartPalette[i % ChartPalette.size])
                        }
                    }
                }
            }
            if (r.parts.isNotEmpty()) item {
                FocusCard(if (r.kind == "person") "On what" else "Made up of") {
                    val max = r.parts.first().amount.coerceAtLeast(1)
                    r.parts.forEachIndexed { i, p ->
                        Column(Modifier.fillMaxWidth().then(if (r.kind == "person" && p.categoryId != null) Modifier.clickable { onOpenCategory(p.categoryId!!) } else Modifier)
                            .padding(vertical = 3.dp)) {
                            Row { Text(p.name, Modifier.weight(1f), maxLines = 1); Text(d.money(p.amount)) }
                            ShareBar(p.amount.toFloat() / max, ChartPalette[i % ChartPalette.size])
                        }
                    }
                }
            }
            if (r.titles.isNotEmpty()) item {
                FocusCard("Most spent on") {
                    r.titles.forEach { t ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text(t.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${t.count}× · " + d.money(t.amount))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
