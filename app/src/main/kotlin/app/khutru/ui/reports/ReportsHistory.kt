package app.khutru.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.khutru.core.calendar.FiscalYear
import app.khutru.core.calendar.PeriodType
import app.khutru.core.report.FlowBucket
import app.khutru.ui.components.Display
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

/** History's place in the Reports tab row. */
internal const val HISTORY_TAB = 1

/** The cycles History can step through. */
internal val HISTORY_TYPES = listOf(PeriodType.WEEK, PeriodType.MONTH, PeriodType.FISCAL_YEAR)

internal fun PeriodType.cycleName(): String = when (this) {
    PeriodType.WEEK -> t("Weeks")
    PeriodType.FISCAL_YEAR -> t("Fiscal years")
    else -> t("Months")
}

private fun periodName(d: Display, b: FlowBucket, current: Boolean): String = when {
    current && b.period.type == PeriodType.WEEK -> t("This week")
    current && b.period.type == PeriodType.FISCAL_YEAR -> t("This fiscal year")
    current -> t("This month")
    b.period.type == PeriodType.WEEK -> d.shortDate(b.period.start) + " – " + d.shortDate(b.period.endInclusive)
    b.period.type == PeriodType.FISCAL_YEAR -> t("FY {0}", FiscalYear.of(b.period.start).label)
    else -> d.month(b.period.start)
}

private fun barName(d: Display, b: FlowBucket): String = when (b.period.type) {
    PeriodType.WEEK -> d.shortDate(b.period.start)
    PeriodType.FISCAL_YEAR -> FiscalYear.of(b.period.start).label
    else -> d.month(b.period.start).take(3)
}

/**
 * History (Cashew's "History" summary): the same cycle (weeks, months or fiscal years) going back from today, as bars
 * of money in and out, then one card per period with what was left. "Running total" adds the periods up from the
 * oldest; "Average" shows the average of the finished periods. Tap a period for its entries.
 */
internal fun LazyListScope.historyTab(s: ReportsState, cycle: HistoryCycle, onCycle: (HistoryCycle) -> Unit, act: ReportActions) {
    item(key = "history-options") { HistoryOptions(cycle, onCycle) }
    val h = s.history
    if (h.isEmpty()) return
    item(key = "history-chart") { HistoryChart(s, h, act) }
    // Newest first, like Cashew: the running period on top.
    items(h.indices.reversed().toList(), key = { "hp-" + h[it].period.start }) { i -> PeriodCard(s, h, i, act) }
}

@Composable
private fun HistoryOptions(cycle: HistoryCycle, onCycle: (HistoryCycle) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Periods shown"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        IconButton(onClick = { onCycle(cycle.copy(count = cycle.count - 1)) }, enabled = cycle.count > HistoryCycle.MIN) {
            Icon(Icons.Filled.Remove, t("Fewer periods"))
        }
        Text(cycle.count.toString(), Modifier.width(32.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onCycle(cycle.copy(count = cycle.count + 1)) }, enabled = cycle.count < HistoryCycle.MAX) {
            Icon(Icons.Filled.Add, t("More periods"))
        }
    }
}

/** Running totals: each period's figures added to all the older ones shown. */
private fun running(h: List<FlowBucket>): List<FlowBucket> {
    var i = 0L; var e = 0L
    return h.map { b -> i += b.income; e += b.expense; b.copy(income = i, expense = e) }
}

@Composable
private fun HistoryChart(s: ReportsState, h: List<FlowBucket>, act: ReportActions) {
    val d = LocalDisplay.current
    var mode by rememberSaveable { mutableStateOf(0) } // 0 = each period, 1 = running total
    var showAverage by rememberSaveable { mutableStateOf(true) }
    val shown = if (mode == 1) running(h) else h
    KCard {
        KCardTitle(t("Money in and out"), if (mode == 1) t("Running total") else t("Each period"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == 0, { mode = 0 }, label = { Text(t("Each period")) })
            FilterChip(mode == 1, { mode = 1 }, label = { Text(t("Running total")) })
            FilterChip(showAverage, { showAverage = !showAverage }, label = { Text(t("Average")) })
        }
        IncomeExpenseBars(shown, shown.map { barName(d, it) }) { i, income ->
            val b = h[i]
            val p = periodName(d, b, i == h.lastIndex)
            act.onOpenEntries(entriesRoute(if (income) t("Income · {0}", p) else t("Spent · {0}", p),
                b.period.range, if (income) app.khutru.data.db.TxnType.INCOME else app.khutru.data.db.TxnType.EXPENSE, person = s.personFilter))
        }
        // The running period is not over yet, so it stays out of the average; so do empty periods before the first
        // entry (before the app was used). With no finished period there is no average yet. Whole rupees only.
        val done = h.dropLast(1).dropWhile { it.income == 0L && it.expense == 0L }
        if (showAverage && done.isEmpty()) ChartCaption(t("No finished period yet to average."))
        if (showAverage && done.isNotEmpty()) {
            val avgIn = done.sumOf { it.income } / done.size / 100 * 100
            val avgOut = done.sumOf { it.expense } / done.size / 100 * 100
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Full amounts (shrunk to fit), so "Rs. 1L" never sits beside "Rs. 93,750".
                Average(t("Average spent"), d.money(avgOut), MoneyColors.expense(), Modifier.weight(1f))
                Average(t("Average in"), d.money(avgIn), MoneyColors.income(), Modifier.weight(1f))
                Average(t("Average left"), d.money(avgIn - avgOut), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
            ChartCaption(tCount(done.size, "Over the last {0} finished period", "Over the last {0} finished periods"))
        }
    }
}

@Composable
private fun Average(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 16.sp))
    }
}

@Composable
private fun PeriodCard(s: ReportsState, h: List<FlowBucket>, i: Int, act: ReportActions) {
    val d = LocalDisplay.current
    val b = h[i]
    val name = periodName(d, b, i == h.lastIndex)
    KCard(onClick = { act.onOpenEntries(entriesRoute(name, b.period.range, person = s.personFilter)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(d.money(b.net, compact = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = when { b.net < 0 -> MoneyColors.expense(); b.net > 0 -> MoneyColors.income(); else -> MaterialTheme.colorScheme.onSurfaceVariant })
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("▼ " + d.money(b.expense), color = MoneyColors.expense(), style = MaterialTheme.typography.bodyMedium)
                Text("▲ " + d.money(b.income), color = MoneyColors.income(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
