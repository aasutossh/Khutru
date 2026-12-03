package app.khutru.ui.reports

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.WorthPoint
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Fixed categorical palette, distinguishable in light and dark themes. */
val ChartPalette = listOf(
    Color(0xFFC8642D), Color(0xFF2E7D9A), Color(0xFF7B5EA7), Color(0xFF3F8F4F),
    Color(0xFFD4A017), Color(0xFFB03A5B), Color(0xFF5C6B73),
)

/** Income (green) and expense (red) bars per period. */
@Composable
fun IncomeExpenseBars(buckets: List<FlowBucket>, labels: List<String>) {
    val inc = MoneyColors.income(); val exp = MoneyColors.expense()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = buckets.maxOfOrNull { maxOf(it.income, it.expense) }?.takeIf { it > 0 } ?: 1L
    Column {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val n = buckets.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = (slot * 0.32f).coerceAtMost(28.dp.toPx())
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            buckets.forEachIndexed { i, b ->
                val cx = slot * i + slot / 2
                val hi = size.height * b.income / max
                val he = size.height * b.expense / max
                drawRoundRect(inc, Offset(cx - barW - 1.dp.toPx(), size.height - hi), Size(barW, hi), CornerRadius(4.dp.toPx()))
                drawRoundRect(exp, Offset(cx + 1.dp.toPx(), size.height - he), Size(barW, he), CornerRadius(4.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { l ->
                Text(l, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Donut of shares; colours follow [ChartPalette] in order. */
@Composable
fun Donut(values: List<Long>, modifier: Modifier = Modifier.size(150.dp)) {
    val total = values.filter { it > 0 }.sum().takeIf { it > 0 } ?: 1L
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val stroke = size.minDimension * 0.18f
        val inset = stroke / 2
        val arcSize = Size(size.minDimension - stroke, size.minDimension - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        var start = -90f
        values.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val sweep = 360f * v / total
            drawArc(ChartPalette[i % ChartPalette.size], start, (sweep - 1f).coerceAtLeast(0.5f), false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            start += sweep
        }
    }
}

@Composable
fun LegendDot(color: Color) = Box(Modifier.size(10.dp).clip(CircleShape).background(color))

/** Net-worth line with a shaded area; liquid (excluding locked savings) as a dashed second line. */
@Composable
fun WorthLine(points: List<WorthPoint>) {
    val line = MaterialTheme.colorScheme.primary
    val liquid = MaterialTheme.colorScheme.tertiary
    val zero = MaterialTheme.colorScheme.outlineVariant
    if (points.isEmpty()) return
    val values = points.flatMap { listOf(it.net, it.liquid) } + 0L
    val min = values.min(); val max = values.max().takeIf { it != min } ?: (min + 1)
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        fun x(i: Int) = if (points.size == 1) size.width / 2 else size.width * i / (points.size - 1)
        fun y(v: Long) = size.height - size.height * (v - min).toFloat() / (max - min)
        drawLine(zero, Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx())
        val path = Path(); val area = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) { path.moveTo(x(i), y(p.net)); area.moveTo(x(i), size.height); area.lineTo(x(i), y(p.net)) }
            else { path.lineTo(x(i), y(p.net)); area.lineTo(x(i), y(p.net)) }
        }
        area.lineTo(x(points.lastIndex), size.height); area.close()
        drawPath(area, line.copy(alpha = 0.12f))
        drawPath(path, line, style = Stroke(3.dp.toPx()))
        val lp = Path()
        points.forEachIndexed { i, p -> if (i == 0) lp.moveTo(x(i), y(p.liquid)) else lp.lineTo(x(i), y(p.liquid)) }
        drawPath(lp, liquid, style = Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
        points.forEachIndexed { i, p -> drawCircle(line, 3.dp.toPx(), Offset(x(i), y(p.net))) }
    }
}

/** GitHub-style calendar: columns are weeks (Sunday first), cells shaded by spend quartile. */
@Composable
fun SpendHeatmap(start: LocalDate, end: LocalDate, daily: Map<LocalDate, Long>) {
    val d = LocalDisplay.current
    val base = MoneyColors.expense()
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val days = ChronoUnit.DAYS.between(start, end).toInt() + 1
    if (days > 400) return
    val sorted = daily.values.filter { it > 0 }.sorted()
    fun q(p: Double) = sorted.getOrNull(((sorted.size - 1) * p).toInt()) ?: 0L
    val cuts = listOf(q(0.25), q(0.5), q(0.75))
    val firstSunday = start.minusDays((start.dayOfWeek.value % 7).toLong())
    val weeks = (ChronoUnit.DAYS.between(firstSunday, end).toInt() / 7) + 1
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Up to ~2 months: a calendar (weeks as rows, Sunday to Saturday across), big enough to read.
        // Longer ranges: weeks as columns, like a contribution graph.
        val calendar = weeks <= 10
        if (calendar) Row(Modifier.fillMaxWidth()) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Canvas(if (calendar) Modifier.fillMaxWidth().aspectRatio(7f / weeks) else Modifier.fillMaxWidth().height((7 * 16).dp)) {
            val cell = if (calendar) size.width / 7 else minOf(size.width / weeks, size.height / 7)
            for (w in 0 until weeks) for (r in 0 until 7) {
                val date = firstSunday.plusDays((w * 7 + r).toLong())
                if (date.isBefore(start) || date.isAfter(end)) continue
                val v = daily[date] ?: 0L
                val color = when {
                    v <= 0 -> empty
                    v <= cuts[0] -> base.copy(alpha = 0.25f)
                    v <= cuts[1] -> base.copy(alpha = 0.45f)
                    v <= cuts[2] -> base.copy(alpha = 0.7f)
                    else -> base
                }
                val (x, y) = if (calendar) r * cell to w * cell else w * cell to r * cell
                val gap = if (calendar) 3.dp.toPx() else 1f
                drawRoundRect(color, Offset(x + gap, y + gap), Size(cell - 2 * gap, cell - 2 * gap), CornerRadius(if (calendar) 6.dp.toPx() else 3f))
            }
        }
        val top = daily.maxByOrNull { it.value }
        if (top != null) Text("Biggest day: ${d.date(top.key)} · ${d.money(top.value)}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        val byDow = daily.entries.groupBy { it.key.dayOfWeek }.mapValues { (_, v) -> v.sumOf { it.value } }
        byDow.maxByOrNull { it.value }?.let { (dow, _) ->
            Text("You spend most on ${dow.name.lowercase().replaceFirstChar { it.uppercase() }}s", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ShareBar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}


/** Cash in/out per month for a set of accounts, with the latest month's net. */
@Composable
fun CashFlowTrendCard(buckets: List<FlowBucket>, currency: app.khutru.core.money.Currency, modifier: Modifier = Modifier) {
    if (buckets.all { it.income == 0L && it.expense == 0L }) return
    val d = app.khutru.ui.components.LocalDisplay.current
    androidx.compose.material3.Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Cash in / out", style = MaterialTheme.typography.titleSmall)
            IncomeExpenseBars(buckets, buckets.map { d.month(it.period.start).take(3) })
            val last = buckets.last()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween) {
                Text("In " + d.money(last.income, currency), color = MoneyColors.income(), style = MaterialTheme.typography.bodySmall)
                Text("Out " + d.money(last.expense, currency), color = MoneyColors.expense(), style = MaterialTheme.typography.bodySmall)
                Text("Net " + d.money(last.net, currency), style = MaterialTheme.typography.bodySmall)
            }
            Text("Transfers between these accounts and balance corrections are not counted.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
