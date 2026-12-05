package app.khutru.ui.reports

import app.khutru.ui.components.cardRow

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.container
import app.khutru.ui.i18n.t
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
data class YearChange(val name: String, val now: Long, val before: Long, val categoryId: String? = null)

data class YearReview(
    val fy: FiscalYear,
    /** Fiscal years with entries, newest first. */
    val years: List<FiscalYear>,
    /** True while the year is still running ("so far"). */
    val running: Boolean,
    /** The year up to today: what the totals and category shares count. */
    val range: app.khutru.core.calendar.DateRange,
    val totals: FlowTotals,
    val previous: FlowTotals,
    val flow: MoneyFlow,
    val months: List<FlowBucket>,
    val changes: List<YearChange>,
    val charges: List<Slice>,
    val largest: List<app.khutru.core.report.Entry>,
    /** Net worth without loans; [worthStartAfterLoans] and [worthEndAfterLoans] count them. */
    val worthStart: Long,
    val worthEnd: Long,
    val worthStartAfterLoans: Long,
    val worthEndAfterLoans: Long,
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
            val changes = (now.keys + then.keys).map { k -> YearChange((now[k] ?: then[k])!!.name, now[k]?.amount ?: 0, then[k]?.amount ?: 0, k) }
                .sortedByDescending { it.now }.take(8)
            val fees = cats.firstOrNull { it.parentId == null && it.name.equals("Fees & Charges", true) && !it.deleted }?.id
            val chargeNames = app.khutru.data.CHARGE_NAMES.values.map { it.lowercase() }.toSet()
            val current = FiscalYear.of(today)
            val firstYear = first?.let { FiscalYear.of(java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate()) } ?: current
            val years = generateSequence(current) { it.previous() }.takeWhile { it.startYear >= firstYear.startYear }.take(30).toList()
            val startWorth = r.worthAt(year.start.minusDays(1)); val endWorth = r.worthAt(end)
            YearReview(
                fy = year, years = years, running = end < year.endInclusive, range = range,
                totals = r.totals(range), previous = r.totals(prevRange),
                flow = r.moneyFlow(range),
                months = r.incomeExpense(app.khutru.core.calendar.DateRange(year.start, year.endInclusive), PeriodType.MONTH),
                changes = changes,
                charges = fees?.let { r.categoryBreakdown(range, income = false, parentId = it).filter { s -> s.name.lowercase() in chargeNames && s.amount > 0 } }.orEmpty(),
                largest = r.yearSummary(range).largestExpenses,
                worthStart = startWorth.withoutLoans, worthEnd = endWorth.withoutLoans,
                worthStartAfterLoans = startWorth.net, worthEndAfterLoans = endWorth.net,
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

@Composable
fun YearReviewScreen(onBack: () -> Unit, onOpenTxn: (String) -> Unit, onOpenTag: (String) -> Unit, onOpenEntries: (String) -> Unit = {},
                     vm: YearReviewViewModel = viewModel(factory = YearReviewViewModel.Factory)) {
    val s by vm.state.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val chosen by vm.fy.collectAsStateWithLifecycle()
    val features = LocalFeatures.current
    val d = LocalDisplay.current
    KPage(
        title = t("Year in review"),
        onBack = onBack,
        subtitle = s?.let { (if (it.running) t("FY {0} so far", it.fy.label) else t("FY {0}", it.fy.label)) + " · " + d.date(it.fy.start) + " – " + d.date(it.fy.endInclusive) },
    ) {
        val y = s ?: return@KPage
        val fyLabel = t("FY {0}", y.fy.label)
        item(key = "years") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                y.years.forEach { fy -> FilterChip(selected = fy == chosen, onClick = { vm.fy.value = fy }, label = { Text(t("FY {0}", fy.label)) }) }
            }
        }
        item(key = "hero") { Hero(y) }
        if (y.flow.total > 0) item(key = "flow") {
            KCard {
                KCardTitle(t("Where the money went"), t("Left: money in · right: spending"))
                MoneyFlowChart(y.flow, y.colors) { n, income ->
                    onOpenEntries(entriesRoute(engineName(n.key, n.name) + " · " + fyLabel, y.range,
                        if (income) app.khutru.data.db.TxnType.INCOME else app.khutru.data.db.TxnType.EXPENSE, category = n.key ?: app.khutru.ui.txn.NOT_SET))
                }
                if (y.flow.fromSavings > 0) ChartCaption(t("Spending was more than income, so the gap came from savings."))
            }
        }
        if (y.months.any { it.income != 0L || it.expense != 0L }) item(key = "months") {
            KCard {
                KCardTitle(t("Month by month"))
                IncomeExpenseBars(y.months, y.months.map { d.month(it.period.start).take(3) }) { i, income ->
                    val m = y.months[i]
                    val month = d.month(m.period.start)
                    onOpenEntries(entriesRoute(if (income) t("Income · {0}", month) else t("Spent · {0}", month), m.period.range,
                        if (income) app.khutru.data.db.TxnType.INCOME else app.khutru.data.db.TxnType.EXPENSE))
                }
                y.months.filter { it.income != 0L || it.expense != 0L }.let { active ->
                    active.maxByOrNull { it.net }?.let { Text(t("Best: {0} · saved {1}", d.month(it.period.start), d.money(it.net)), style = MaterialTheme.typography.bodyMedium) }
                    active.minByOrNull { it.net }?.takeIf { it.net < 0 }?.let { Text(t("Hardest: {0} · overspent {1}", d.month(it.period.start), d.money(-it.net)), style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        if (y.changes.isNotEmpty()) item(key = "categories") {
            val total = y.totals.expense.coerceAtLeast(1)
            val up = MoneyColors.expense()
            KCard {
                KCardTitle(t("Spending by category"), t("Change vs the same part of FY {0}", y.fy.previous().label))
                ShareList(y.changes.mapIndexed { i, ch ->
                    val name = engineName(ch.categoryId, ch.name)
                    ShareRow(name, ch.now, ch.now.toDouble() / total, chartColor(i), note = changeText(ch.now, ch.before, d.money(kotlin.math.abs(ch.now - ch.before))),
                        noteColor = up.takeIf { ch.now > ch.before && ch.before != 0L },
                        onClick = {
                            onOpenEntries(entriesRoute(name + " · " + fyLabel, y.range, app.khutru.data.db.TxnType.EXPENSE,
                                category = ch.categoryId ?: app.khutru.ui.txn.NOT_SET))
                        })
                })
            }
        }
        item(key = "worth") { WorthCard(y) }
        val hasTags = features[Feature.TAGS] && tags.any { it.spent > 0 }
        val hasCharges = features[Feature.CHARGES] && y.charges.isNotEmpty()
        val parts = listOfNotNull(
            if (hasTags) t("Trips and events") else null,
            if (hasCharges) t("Bank charges") else null,
            if (y.largest.isNotEmpty()) t("Largest expenses") else null,
        )
        if (parts.isNotEmpty()) item(key = "more") {
            KMoreOptions(title = t("More breakdowns"), summary = parts.joinToString(" · ")) {
                var first = true
                fun divider(): Boolean = !first.also { first = false }
                if (hasTags) {
                    if (divider()) KDivider()
                    val spent = tags.filter { it.spent > 0 }
                    val total = spent.sumOf { it.spent }.coerceAtLeast(1)
                    KCardTitle(t("Trips and events"), t("Share of tagged spending"))
                    ShareList(spent.mapIndexed { i, tag -> ShareRow("#" + tag.name, tag.spent, tag.spent.toDouble() / total, chartColor(i), onClick = { onOpenTag(tag.tagId) }) }, maxRows = 5)
                }
                if (hasCharges) {
                    if (divider()) KDivider()
                    val total = y.charges.sumOf { it.amount }
                    KCardTitle(t("Bank charges"))
                    ShareList(y.charges.mapIndexed { i, c -> ShareRow(c.name, c.amount, c.amount.toDouble() / total.coerceAtLeast(1), chartColor(i)) })
                    Row { Text(t("Total"), Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(d.money(total), fontWeight = FontWeight.SemiBold) }
                }
                if (y.largest.isNotEmpty()) {
                    if (divider()) KDivider()
                    KCardTitle(t("Largest expenses"))
                    y.largest.forEach { e ->
                        Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 48.dp).clickable { onOpenTxn(e.id) }.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.title.ifBlank { t("No title") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                ChartCaption(d.date(e.date))
                            }
                            Text(d.money(e.amount), fontWeight = FontWeight.SemiBold)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(y: YearReview) {
    val d = LocalDisplay.current
    KCard {
        KCardTitle(if (y.running) t("FY {0} so far", y.fy.label) else t("FY {0}", y.fy.label))
        Row {
            Stat(t("Earned"), d.money(y.totals.income, compact = true), MoneyColors.income(), Modifier.weight(1f))
            Stat(t("Spent"), d.money(y.totals.expense, compact = true), MoneyColors.expense(), Modifier.weight(1f))
            Stat(if (y.saved >= 0) app.khutru.ui.i18n.tOf("Saved · money", "Saved") else t("Overspent"), d.money(kotlin.math.abs(y.saved), compact = true), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        }
        y.savingsRate?.let { rate ->
            Text(if (rate >= 0) t("You kept {0} of what you earned.", d.percent(rate / 100.0)) else t("You spent {0} more than you earned.", d.percent(-rate / 100.0)),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
        if (y.previous.expense > 0) {
            val pct = ((y.totals.expense - y.previous.expense) * 100 / y.previous.expense).toInt()
            val p = d.percent(kotlin.math.abs(pct) / 100.0); val prev = y.fy.previous().label
            ChartCaption(if (pct >= 0) t("Spending up {0} on the same part of FY {1}.", p, prev) else t("Spending down {0} on the same part of FY {1}.", p, prev))
        }
    }
}

@Composable
private fun WorthCard(y: YearReview) {
    val d = LocalDisplay.current
    KCard {
        KCardTitle(t("Net worth"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Start of year"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(y.worthStart), style = MaterialTheme.typography.titleMedium)
            }
            Text("→", style = MaterialTheme.typography.titleLarge)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(if (y.running) t("Today") else t("End of year"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.money(y.worthEnd), style = MaterialTheme.typography.titleMedium)
            }
        }
        val diff = y.worthEnd - y.worthStart
        Text(if (diff >= 0) t("Up {0}", d.money(diff)) else t("Down {0}", d.money(-diff)),
            color = if (diff >= 0) MoneyColors.income() else MoneyColors.expense(), fontWeight = FontWeight.SemiBold)
        if (y.worthStartAfterLoans != y.worthStart || y.worthEndAfterLoans != y.worthEnd)
            Text(t("Without loans. After loans: {0} → {1}", d.money(y.worthStartAfterLoans, compact = true), d.money(y.worthEndAfterLoans, compact = true)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) = Column(modifier) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold, maxLines = 1)
}

private fun changeText(now: Long, before: Long, diff: String): String = when {
    before == 0L && now > 0 -> t("New this year")
    now == before -> t("Same as last year")
    now > before -> t("▲ {0} more than last year", diff)
    else -> t("▼ {0} less than last year", diff)
}

/**
 * Sankey-style money flow: income categories on the left, spending (and what was saved) on the right, joined
 * through a single bar in the middle. Block heights follow amounts, with a minimum so every label fits. Each label
 * carries the name, amount and share of the total.
 */
@Composable
fun MoneyFlowChart(flow: MoneyFlow, colors: Map<String, Int>, onNode: ((node: FlowNode, income: Boolean) -> Unit)? = null) {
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
    val whole = flow.total.coerceAtLeast(1).toDouble()
    fun label(amount: Long) = d.money(amount, compact = true) + " · " + d.percent(amount / whole)
    val described = t("Money flow. In: {0}. Out: {1}", flow.sources.joinToString(", ") { engineName(it.key, it.name) + " " + d.percent(it.amount / whole) },
        flow.uses.joinToString(", ") { engineName(it.key, it.name) + " " + d.percent(it.amount / whole) })
    // A category block (its label, bar or ribbon end) opens its entries; Saved, From savings and Other have none.
    fun tappable(n: FlowNode) = n.key != app.khutru.core.report.Reports.SAVED && n.key != app.khutru.core.report.Reports.FROM_SAVINGS &&
        n.key != app.khutru.core.report.Reports.OTHER
    val tap by rememberUpdatedState(onNode)
    // Pressed block: a source index, or flow.sources.size + a use index; -1 for none. Read only while drawing.
    var pressed by remember { mutableIntStateOf(-1) }
    val canvasTap = if (onNode == null) Modifier else Modifier.pointerInput(flow) {
        val lt = FloatArray(left.size) { left[it].first.toPx() }; val lh = FloatArray(left.size) { left[it].second.toPx() }
        val rt = FloatArray(right.size) { right[it].first.toPx() }; val rh = FloatArray(right.size) { right[it].second.toPx() }
        fun hit(o: Offset): Int {
            val source = o.x < size.width / 2f
            val i = (if (source) ChartHit.block(o.y, lt, lh) else ChartHit.block(o.y, rt, rh)) ?: return -1
            val n = if (source) flow.sources[i] else flow.uses[i]
            return if (!tappable(n)) -1 else if (source) i else flow.sources.size + i
        }
        detectTapGestures(
            onPress = { o -> pressed = hit(o); tryAwaitRelease(); pressed = -1 },
            onTap = { o ->
                val h = hit(o)
                if (h >= 0) tap?.invoke(if (h < flow.sources.size) flow.sources[h] else flow.uses[h - flow.sources.size], h < flow.sources.size)
            },
        )
    }
    Row(Modifier.fillMaxWidth().height(total).semantics { contentDescription = described }) {
        Labels(flow.sources, left, Modifier.width(104.dp), alignEnd = true, money = ::label,
            onClick = onNode?.let { open -> { i: Int -> flow.sources[i].takeIf(::tappable)?.let { open(it, true) } } })
        Canvas(Modifier.weight(1f).height(total).then(canvasTap)) {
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
            val p = pressed
            flow.sources.forEachIndexed { i, n ->
                val (top, h) = left[i]
                drawRect(leftColors[i], Offset(0f, top.toPx()), Size(if (p == i) barW * 2 else barW, h.toPx()))
                val share = n.amount * scale
                ribbon(barW, top.toPx(), h.toPx(), midX - barW / 2, mid, share, leftColors[i])
                mid += share
            }
            drawRect(other.copy(alpha = 0.6f), Offset(midX - barW / 2, midTop), Size(barW, budget.toPx()))
            mid = midTop
            flow.uses.forEachIndexed { i, n ->
                val (top, h) = right[i]
                val w = if (p == flow.sources.size + i) barW * 2 else barW
                drawRect(rightColors[i], Offset(size.width - w, top.toPx()), Size(w, h.toPx()))
                val share = n.amount * scale
                ribbon(midX + barW / 2, mid, share, size.width - barW, top.toPx(), h.toPx(), rightColors[i])
                mid += share
            }
        }
        Labels(flow.uses, right, Modifier.width(112.dp), alignEnd = false, money = ::label,
            onClick = onNode?.let { open -> { i: Int -> flow.uses[i].takeIf(::tappable)?.let { open(it, false) } } })
    }
}

@Composable
private fun Labels(nodes: List<FlowNode>, pos: List<Pair<Dp, Dp>>, modifier: Modifier, alignEnd: Boolean, money: (Long) -> String,
                   onClick: ((Int) -> Unit)? = null) {
    Box(modifier.fillMaxSize()) {
        nodes.forEachIndexed { i, n ->
            val (top, h) = pos[i]
            Column(Modifier.fillMaxWidth().offset(y = top).height(h).then(if (onClick != null) Modifier.clickable { onClick(i) } else Modifier)
                .padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
                Text(engineName(n.key, n.name), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(money(n.amount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
