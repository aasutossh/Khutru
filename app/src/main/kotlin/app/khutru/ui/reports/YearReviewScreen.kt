package app.khutru.ui.reports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.calendar.FiscalYear
import app.khutru.core.calendar.PeriodCalculator
import app.khutru.core.calendar.PeriodType
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.FlowNode
import app.khutru.core.report.FlowTotals
import app.khutru.core.report.Ledger
import app.khutru.core.report.MoneyFlow
import app.khutru.core.report.Reports
import app.khutru.core.report.Slice
import app.khutru.data.db.TagSummary
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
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

/** A category's change against the previous fiscal year. */
data class YearChange(val name: String, val now: Long, val before: Long)

data class YearReview(
    val fy: FiscalYear,
    /** Fiscal years with entries, newest first. */
    val years: List<FiscalYear>,
    /** True while the year is still running ("so far"). */
    val running: Boolean,
    val totals: FlowTotals,
    val previous: FlowTotals,
    val flow: MoneyFlow,
    val months: List<FlowBucket>,
    val changes: List<YearChange>,
    val charges: List<Slice>,
    val largest: List<app.khutru.core.report.Entry>,
    val worthStart: Long,
    val worthEnd: Long,
    val colors: Map<String, Int>,
) {
    val saved: Long get() = totals.income - totals.expense
    val savingsRate: Int? get() = if (totals.income > 0) (saved * 100 / totals.income).toInt() else null
}

class YearReviewViewModel(private val c: AppContainer) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    val fy = MutableStateFlow(FiscalYear.of(LocalDate.now(zone)))

    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<YearReview?> = fy.flatMapLatest { year ->
        // Only this year and the one before are loaded; older history enters as each account's balance.
        val from = ms(year.previous().start)
        combine(
            combine(c.db.txns().observePostedFrom(from), c.db.accounts().observeBalancesBefore(from)) { t, b -> t to b },
            c.accounts.accounts, c.categories.categories, c.settings.display, c.db.txns().firstDate(),
        ) { (txns, before), accsAll, cats, disp, first ->
            val opening = before.associate { it.accountId to it.balance }
            val accs = accsAll.map { a -> a.copy(openingBalance = opening[a.id] ?: a.openingBalance) }
            val ledger = Ledger(accs.map(LedgerMapper::account), cats.map(LedgerMapper::category), txns.map { LedgerMapper.entry(it, zone) }, disp.homeCurrency)
            val periods = PeriodCalculator(disp.calendar)
            val r = Reports(ledger, periods)
            val today = LocalDate.now(zone)
            val end = minOf(year.endInclusive, today)
            val range = app.khutru.core.calendar.DateRange(year.start, end)
            val prevRange = app.khutru.core.calendar.DateRange(year.previous().start, minOf(year.previous().endInclusive, year.previous().start.plusDays(range.days - 1L)))
            val now = r.categoryBreakdown(range, income = false).associateBy { it.categoryId }
            val then = r.categoryBreakdown(prevRange, income = false).associateBy { it.categoryId }
            val changes = (now.keys + then.keys).map { k -> YearChange((now[k] ?: then[k])!!.name, now[k]?.amount ?: 0, then[k]?.amount ?: 0) }
                .sortedByDescending { it.now }.take(8)
            val fees = cats.firstOrNull { it.parentId == null && it.name.equals("Fees & Charges", true) && !it.deleted }?.id
            val chargeNames = app.khutru.data.CHARGE_NAMES.values.map { it.lowercase() }.toSet()
            val current = FiscalYear.of(today)
            val firstYear = first?.let { FiscalYear.of(java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate()) } ?: current
            val years = generateSequence(current) { it.previous() }.takeWhile { it.startYear >= firstYear.startYear }.take(30).toList()
            fun worth(d: LocalDate) = r.worthAt(d).let { it.assets - it.liabilities }
            YearReview(
                fy = year, years = years, running = end < year.endInclusive,
                totals = r.totals(range), previous = r.totals(prevRange),
                flow = r.moneyFlow(range),
                months = r.incomeExpense(app.khutru.core.calendar.DateRange(year.start, year.endInclusive), PeriodType.MONTH),
                changes = changes,
                charges = fees?.let { r.categoryBreakdown(range, income = false, parentId = it).filter { s -> s.name.lowercase() in chargeNames && s.amount > 0 } }.orEmpty(),
                largest = r.yearSummary(range).largestExpenses,
                worthStart = worth(year.start.minusDays(1)), worthEnd = worth(end),
                colors = cats.mapNotNull { cat -> cat.color?.let { cat.id to it } }.toMap(),
            )
        }.flowOn(Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Trips and events tagged in the year. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val tags: StateFlow<List<TagSummary>> = fy.flatMapLatest { y -> c.tags.totalsIn(ms(y.start), ms(y.endInclusive.plusDays(1)) - 1) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { YearReviewViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearReviewScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, onOpenTag: (String) -> Unit,
                     vm: YearReviewViewModel = viewModel(factory = YearReviewViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val chosen by vm.fy.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val d = LocalDisplay.current
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Year in review") })
    }) { inner ->
        val y = s ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    y.years.forEach { fy -> FilterChip(selected = fy == chosen, onClick = { vm.fy.value = fy }, label = { Text("FY " + fy.label) }) }
                }
            }
            item { Hero(y) }
            if (y.flow.total > 0) item {
                ReviewCard("Where the money went") {
                    MoneyFlowChart(y.flow, y.colors)
                    Text("Left: money in by category. Right: where it went." + if (y.flow.fromSavings > 0) " Spending was more than income, so the gap came from savings." else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (y.months.any { it.income != 0L || it.expense != 0L }) item {
                ReviewCard("Month by month") {
                    IncomeExpenseBars(y.months, y.months.map { d.month(it.period.start).take(3) })
                    y.months.filter { it.income != 0L || it.expense != 0L }.let { active ->
                        active.maxByOrNull { it.net }?.let { Text("Best: ${d.month(it.period.start)} · saved ${d.money(it.net)}", style = MaterialTheme.typography.bodyMedium) }
                        active.minByOrNull { it.net }?.takeIf { it.net < 0 }?.let { Text("Hardest: ${d.month(it.period.start)} · overspent ${d.money(-it.net)}", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            if (y.changes.isNotEmpty()) item {
                ReviewCard("Spending by category") {
                    Text("Against the same part of FY ${y.fy.previous().label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val max = y.changes.maxOf { it.now }.coerceAtLeast(1)
                    y.changes.forEach { ch ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row {
                                Text(ch.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(d.money(ch.now))
                            }
                            LinearProgressIndicator(progress = { ch.now.toFloat() / max }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                            ChangeText(ch.now, ch.before, d.money(kotlin.math.abs(ch.now - ch.before)))
                        }
                    }
                }
            }
            if (features[app.khutru.settings.Feature.TAGS] && tags.any { it.spent > 0 }) item {
                ReviewCard("Trips and events") {
                    tags.filter { it.spent > 0 }.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { onOpenTag(t.tagId) }.padding(vertical = 4.dp)) {
                            Text("#" + t.name, Modifier.weight(1f)); Text(d.money(t.spent))
                        }
                    }
                }
            }
            if (features[app.khutru.settings.Feature.CHARGES] && y.charges.isNotEmpty()) item {
                ReviewCard("Bank charges") {
                    y.charges.forEach { c -> Row { Text(c.name, Modifier.weight(1f)); Text(d.money(c.amount)) } }
                    Row { Text("Total", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(d.money(y.charges.sumOf { it.amount }), fontWeight = FontWeight.SemiBold) }
                }
            }
            if (y.largest.isNotEmpty()) item {
                ReviewCard("Largest expenses") {
                    y.largest.forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { onOpenTxn(e.id) }.padding(vertical = 4.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(e.title.ifBlank { "No title" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(d.date(e.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(d.money(e.amount))
                        }
                    }
                }
            }
            item {
                ReviewCard("Net worth") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Start of year", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(d.money(y.worthStart), style = MaterialTheme.typography.titleMedium)
                        }
                        Text("→", style = MaterialTheme.typography.titleLarge)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(if (y.running) "Today" else "End of year", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(d.money(y.worthEnd), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    val diff = y.worthEnd - y.worthStart
                    Text((if (diff >= 0) "Up " else "Down ") + d.money(kotlin.math.abs(diff)),
                        color = if (diff >= 0) MoneyColors.income() else MoneyColors.expense(), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun Hero(y: YearReview) {
    val d = LocalDisplay.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("FY ${y.fy.label}" + if (y.running) " so far" else "", style = MaterialTheme.typography.titleMedium)
            Text(d.date(y.fy.start) + " – " + d.date(y.fy.endInclusive), style = MaterialTheme.typography.bodySmall)
            Row {
                Stat("Earned", d.money(y.totals.income), Modifier.weight(1f))
                Stat("Spent", d.money(y.totals.expense), Modifier.weight(1f))
                Stat(if (y.saved >= 0) "Saved" else "Overspent", d.money(kotlin.math.abs(y.saved)), Modifier.weight(1f))
            }
            y.savingsRate?.let { rate ->
                Text(if (rate >= 0) "You kept ${d.percent(rate / 100.0)} of what you earned." else "You spent ${d.percent(-rate / 100.0)} more than you earned.",
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            if (y.previous.expense > 0) {
                val pct = ((y.totals.expense - y.previous.expense) * 100 / y.previous.expense).toInt()
                Text("Spending ${if (pct >= 0) "up" else "down"} ${d.percent(kotlin.math.abs(pct) / 100.0)} on the same part of FY ${y.fy.previous().label}.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) = Column(modifier) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
private fun ChangeText(now: Long, before: Long, diff: String) {
    val text = when {
        before == 0L && now > 0 -> "new this year"
        now == before -> "same as last year"
        now > before -> "▲ $diff more than last year"
        else -> "▼ $diff less than last year"
    }
    Text(text, style = MaterialTheme.typography.labelSmall,
        color = if (now > before && before != 0L) MoneyColors.expense() else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ReviewCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/**
 * Sankey-style money flow: income categories on the left, spending (and what was saved) on the right, joined
 * through a single bar in the middle. Block heights follow amounts, with a minimum so every label fits.
 */
@Composable
fun MoneyFlowChart(flow: MoneyFlow, colors: Map<String, Int>) {
    val d = LocalDisplay.current
    val saved = MoneyColors.income(); val short = MoneyColors.expense()
    val other = MaterialTheme.colorScheme.outline
    fun colorOf(n: FlowNode, i: Int): Color = when (n.key) {
        app.khutru.core.report.Reports.SAVED -> saved
        app.khutru.core.report.Reports.FROM_SAVINGS -> short
        app.khutru.core.report.Reports.OTHER -> other
        else -> n.key?.let { colors[it] }?.let { Color(it) } ?: ChartPalette[i % ChartPalette.size]
    }
    val gap = 6.dp; val minH = 34.dp; val budget = 300.dp
    fun layout(nodes: List<FlowNode>): List<Pair<Dp, Dp>> {
        var y = 0.dp
        return nodes.map { n ->
            val h = maxOf(minH, budget * (n.amount.toFloat() / flow.total.coerceAtLeast(1)))
            (y to h).also { y += h + gap }
        }
    }
    val left = layout(flow.sources); val right = layout(flow.uses)
    fun height(l: List<Pair<Dp, Dp>>) = l.lastOrNull()?.let { it.first + it.second } ?: 0.dp
    val total = maxOf(height(left), height(right))
    val leftColors = flow.sources.mapIndexed { i, n -> colorOf(n, i) }
    val rightColors = flow.uses.mapIndexed { i, n -> colorOf(n, i + 2) }
    Row(Modifier.fillMaxWidth().height(total)) {
        Labels(flow.sources, left, Modifier.width(104.dp), alignEnd = true) { d.money(it, compact = true) }
        Canvas(Modifier.weight(1f).height(total)) {
            val barW = 10.dp.toPx()
            val midX = size.width / 2
            val midTop = (size.height - budget.toPx()) / 2
            val scale = budget.toPx() / flow.total.coerceAtLeast(1)
            fun ribbon(x0: Float, y0: Float, h0: Float, x1: Float, y1: Float, h1: Float, color: Color) {
                val cx = (x0 + x1) / 2
                val p = Path().apply {
                    moveTo(x0, y0); cubicTo(cx, y0, cx, y1, x1, y1); lineTo(x1, y1 + h1); cubicTo(cx, y1 + h1, cx, y0 + h0, x0, y0 + h0); close()
                }
                drawPath(p, color.copy(alpha = 0.35f))
            }
            var mid = midTop
            flow.sources.forEachIndexed { i, n ->
                val (top, h) = left[i]
                drawRect(leftColors[i], Offset(0f, top.toPx()), Size(barW, h.toPx()))
                val share = n.amount * scale
                ribbon(barW, top.toPx(), h.toPx(), midX - barW / 2, mid, share, leftColors[i])
                mid += share
            }
            drawRect(other.copy(alpha = 0.6f), Offset(midX - barW / 2, midTop), Size(barW, budget.toPx()))
            mid = midTop
            flow.uses.forEachIndexed { i, n ->
                val (top, h) = right[i]
                drawRect(rightColors[i], Offset(size.width - barW, top.toPx()), Size(barW, h.toPx()))
                val share = n.amount * scale
                ribbon(midX + barW / 2, mid, share, size.width - barW, top.toPx(), h.toPx(), rightColors[i])
                mid += share
            }
        }
        Labels(flow.uses, right, Modifier.width(112.dp), alignEnd = false) { d.money(it, compact = true) }
    }
}

@Composable
private fun Labels(nodes: List<FlowNode>, pos: List<Pair<Dp, Dp>>, modifier: Modifier, alignEnd: Boolean, money: (Long) -> String) {
    Box(modifier.fillMaxSize()) {
        nodes.forEachIndexed { i, n ->
            val (top, h) = pos[i]
            Column(Modifier.fillMaxWidth().offset(y = top).height(h).padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
                Text(n.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(money(n.amount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

