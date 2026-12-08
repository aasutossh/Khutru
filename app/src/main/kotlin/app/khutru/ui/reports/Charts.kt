package app.khutru.ui.reports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.khutru.ui.components.cardRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.khutru.core.calendar.Devanagari
import app.khutru.core.money.Currency
import app.khutru.core.money.Grouping
import app.khutru.core.report.FlowBucket
import app.khutru.core.report.WorthPoint
import app.khutru.ui.components.Display
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.i18n.Lang
import app.khutru.ui.i18n.t
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Fixed categorical palette (indigo first), distinguishable in light and dark themes. The last colour is "Other". */
val ChartPalette = listOf(
    Color(0xFF4B57C8), Color(0xFF2E8F6A), Color(0xFFE07A3F), Color(0xFFC2417A),
    Color(0xFFD4A017), Color(0xFF2E7D9A), Color(0xFF7B5EA7), Color(0xFF9A97A3),
)

/** Colour for the [i]th item of a ranked list: the palette in order, then grey ("Other") for the long tail. */
fun chartColor(i: Int): Color = if (i < ChartPalette.size - 1) ChartPalette[i] else ChartPalette.last()

/**
 * A chart's grow-in: 0 → 1 over 450 ms the first time it shows, then 1 for good. Remembered across scrolling (a card
 * scrolled away and back does not grow again). Read it only while drawing: the chart redraws each frame but nothing
 * recomposes or measures again. Follows the phone's animation setting (off = drawn whole at once).
 */
@Composable
fun rememberChartGrow(): androidx.compose.runtime.State<Float> {
    var shown by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val a = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (shown) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!shown) {
            shown = true
            a.animateTo(1f, androidx.compose.animation.core.tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    return a.asState()
}

private val nepaliLocale: java.util.Locale = java.util.Locale.forLanguageTag("ne-NP")

/** Locale for weekday names, in the app's language. */
internal fun dayLocale(): java.util.Locale = if (Lang.nepali) nepaliLocale else java.util.Locale.ENGLISH

/**
 * A short amount for a bar label: "850", "70K", "1.2L", "3Cr" (no symbol). Respects privacy mode and Nepali digits.
 */
fun barLabel(d: Display, minor: Long, currency: Currency = d.home): String {
    if (d.settings.privacyMode) return d.money(minor, currency, compact = true, showSymbol = false)
    val major = minor / Math.pow(10.0, currency.decimals.toDouble())
    val abs = kotlin.math.abs(major)
    // Lakh-grouped currencies only shorten from 1 lakh up; "70K" reads better on a bar than "70,000".
    if (currency.grouping == Grouping.LAKH && abs >= 1000 && abs < 100_000) {
        val k = abs / 1000
        val s = (if (major < 0) "-" else "") + (if (k >= 10) Math.round(k).toString() else "%.1f".format(java.util.Locale.US, k).removeSuffix(".0")) +
            (if (d.settings.nepaliLanguage) " हजार" else "K")
        return if (d.settings.devanagariDigits) Devanagari.toDevanagariDigits(s) else s
    }
    // Whole units on a bar: averages ("716.25") read as noise.
    val unit = Math.pow(10.0, currency.decimals.toDouble()).toLong().coerceAtLeast(1)
    val whole = if (abs >= 1) Math.round(minor.toDouble() / unit) * unit else minor
    return d.money(whole, currency, compact = true, showSymbol = false)
}

/**
 * Money in (green) and spending (red) per period, with each bar's amount written above it and the period under it.
 * When no period has income, only spending bars are drawn. With many periods only spending is labelled, and the
 * key line says so.
 */
@Composable
fun IncomeExpenseBars(buckets: List<FlowBucket>, labels: List<String>, currency: Currency? = null,
                      onBar: ((index: Int, income: Boolean) -> Unit)? = null) {
    val d = LocalDisplay.current
    val ccy = currency ?: d.home
    val inc = MoneyColors.income(); val exp = MoneyColors.expense()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val press = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val font = MaterialTheme.typography.labelSmall.fontFamily
    val measurer = rememberTextMeasurer()
    val single = buckets.all { it.income == 0L }
    val labelBoth = !single && buckets.size <= 6
    val max = buckets.maxOfOrNull { maxOf(it.income, it.expense) }?.takeIf { it > 0 } ?: 1L
    val described = buckets.zip(labels).joinToString("; ") { (b, l) ->
        if (single) "$l ${barLabel(d, b.expense, ccy)}" else t("{0} in {1}, out {2}", l, barLabel(d, b.income, ccy), barLabel(d, b.expense, ccy))
    }
    val chartDescription = t("Bar chart: {0}", described)
    // Tooltip wording, looked up once here rather than on every frame while scrubbing.
    val inFmt = t("In {0}"); val outFmt = t("Out {0}")
    // The touched column is read only while drawing, so a press or scrub redraws the chart without recomposing it.
    val touch = rememberChartTouch()
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val tap by rememberUpdatedState(onBar)
    val current by rememberUpdatedState(buckets)
    val tapModifier = if (onBar == null) Modifier else Modifier
        .semantics {
            customActions = buckets.indices.flatMap { i ->
                val l = labels.getOrElse(i) { "" }
                if (single) listOf(CustomAccessibilityAction(t("Open {0} entries", l)) { tap?.invoke(i, false); true })
                else listOf(CustomAccessibilityAction(t("Open {0} money in", l)) { tap?.invoke(i, true); true },
                    CustomAccessibilityAction(t("Open {0} spending", l)) { tap?.invoke(i, false); true })
            }
        }
        .pointerInput(buckets.size) {
            detectTapOrScrub(touch, hit = { o -> ChartHit.column(o.x, size.width.toFloat(), current.size) ?: -1 }) { o ->
                val b = current
                ChartHit.column(o.x, size.width.toFloat(), b.size)?.let { i ->
                    val slot = size.width.toFloat() / b.size
                    tap?.invoke(i, ChartHit.incomeBar(o.x < slot * i + slot / 2, b.all { it.income == 0L }, b[i].income, b[i].expense))
                }
            }
        }
    val grow = rememberChartGrow()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = chartDescription }.then(tapModifier)) {
            val top = 16.dp.toPx()
            val h = (size.height - top) * grow.value
            val n = buckets.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = (slot * (if (single) 0.5f else 0.34f)).coerceAtMost(28.dp.toPx())
            val style = TextStyle(fontSize = 10.sp, color = ink, fontFamily = font, fontWeight = FontWeight.Medium)
            fun label(v: Long, cx: Float, barTop: Float, room: Float) {
                if (v <= 0) return
                val t = measurer.measure(barLabel(d, v, ccy), style, maxLines = 1)
                if (t.size.width > room) return
                drawText(t, topLeft = Offset(cx - t.size.width / 2, barTop - t.size.height - 2.dp.toPx()))
            }
            val pressed = touch.index
            if (pressed in buckets.indices) drawRoundRect(press, Offset(slot * pressed, 0f), Size(slot, size.height), CornerRadius(6.dp.toPx()))
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            buckets.forEachIndexed { i, b ->
                val cx = slot * i + slot / 2
                val he = h * b.expense / max
                if (single) {
                    drawRoundRect(exp, Offset(cx - barW / 2, size.height - he), Size(barW, he), CornerRadius(4.dp.toPx()))
                    label(b.expense, cx, size.height - he, slot - 2.dp.toPx())
                } else {
                    val hi = h * b.income / max
                    drawRoundRect(inc, Offset(cx - barW - 1.dp.toPx(), size.height - hi), Size(barW, hi), CornerRadius(4.dp.toPx()))
                    drawRoundRect(exp, Offset(cx + 1.dp.toPx(), size.height - he), Size(barW, he), CornerRadius(4.dp.toPx()))
                    if (labelBoth) {
                        label(b.income, cx - barW / 2 - 1.dp.toPx(), size.height - hi, slot / 2 - 1.dp.toPx())
                        label(b.expense, cx + barW / 2 + 1.dp.toPx(), size.height - he, slot / 2 - 1.dp.toPx())
                    } else label(b.expense, cx, size.height - maxOf(he, hi), slot - 2.dp.toPx())
                }
            }
            val hover = touch.hover
            if (hover in buckets.indices) {
                val b = buckets[hover]
                val name = labels.getOrElse(hover) { "" }
                val text = if (single) "$name\n${d.money(b.expense, ccy)}"
                    else name + "\n" + inFmt.replace("{0}", d.money(b.income, ccy)) + "\n" + outFmt.replace("{0}", d.money(b.expense, ccy))
                drawChartTooltip(measurer, text, style.copy(color = tipInk, fontSize = 11.sp), tipBg, slot * hover + slot / 2, 0f, 0f)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { l ->
                Text(l, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!single) Row(verticalAlignment = Alignment.CenterVertically) {
            LegendDot(inc); Spacer(Modifier.width(4.dp)); ChartCaption(t("Money in"))
            Spacer(Modifier.width(12.dp))
            LegendDot(exp); Spacer(Modifier.width(4.dp)); ChartCaption(if (labelBoth) t("Spending") else t("Spending (numbers show spending)"))
        }
    }
}

/**
 * Plain bars with each value written above and a label under each bar. [highlight] is drawn in full colour, the others
 * lighter. [scaleMax] puts several charts on one shared scale.
 */
@Composable
fun ValueBars(values: List<Long>, labels: List<String>?, color: Color, description: String, highlight: Int? = null, height: Dp = 130.dp,
              scaleMax: Long? = null, onBar: ((Int) -> Unit)? = null, barNames: List<String>? = labels) {
    val d = LocalDisplay.current
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val press = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val font = MaterialTheme.typography.labelSmall.fontFamily
    val measurer = rememberTextMeasurer()
    val max = (scaleMax ?: values.maxOrNull())?.takeIf { it > 0 } ?: 1L
    val touch = rememberChartTouch()
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val tap by rememberUpdatedState(onBar)
    val tapModifier = if (onBar == null) Modifier else Modifier
        .semantics {
            customActions = values.indices.map { i ->
                CustomAccessibilityAction(t("Open {0}", barNames?.getOrNull(i) ?: t("bar {0}", i + 1))) { tap?.invoke(i); true }
            }
        }
        .pointerInput(values.size) {
            val n = values.size
            detectTapOrScrub(touch, hit = { o -> ChartHit.column(o.x, size.width.toFloat(), n) ?: -1 }) { o ->
                ChartHit.column(o.x, size.width.toFloat(), n)?.let { tap?.invoke(it) }
            }
        }
    val grow = rememberChartGrow()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = description }.then(tapModifier)) {
            val top = 16.dp.toPx()
            val h = (size.height - top) * grow.value
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = (slot * 0.6f).coerceAtMost(36.dp.toPx())
            val style = TextStyle(fontSize = 10.sp, color = ink, fontFamily = font, fontWeight = FontWeight.Medium)
            val pressed = touch.index
            if (pressed in values.indices) drawRoundRect(press, Offset(slot * pressed, 0f), Size(slot, size.height), CornerRadius(6.dp.toPx()))
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            values.forEachIndexed { i, v ->
                val cx = slot * i + slot / 2
                val bh = (h * v / max).coerceAtLeast(if (v > 0) 2.dp.toPx() else 0f)
                drawRoundRect(if (highlight == null || highlight == i) color else color.copy(alpha = 0.5f),
                    Offset(cx - barW / 2, size.height - bh), Size(barW, bh), CornerRadius(4.dp.toPx()))
                if (v > 0) {
                    val t = measurer.measure(barLabel(d, v), style, maxLines = 1)
                    if (t.size.width <= slot - 2.dp.toPx()) drawText(t, topLeft = Offset(cx - t.size.width / 2, size.height - bh - t.size.height - 2.dp.toPx()))
                }
            }
            val hover = touch.hover
            if (hover in values.indices) {
                val name = barNames?.getOrNull(hover) ?: labels?.getOrNull(hover)
                val text = (name?.let { "$it\n" } ?: "") + d.money(values[hover])
                drawChartTooltip(measurer, text, style.copy(color = tipInk, fontSize = 11.sp), tipBg, slot * hover + slot / 2, 0f, 0f)
            }
        }
        labels?.let {
            Row(Modifier.fillMaxWidth()) {
                it.forEach { l ->
                    Text(l, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One row of a labelled share list. [share] is 0..1 of the whole the list is a part of. */
data class ShareRow(
    val name: String,
    val amount: Long,
    val share: Double,
    val color: Color,
    val note: String? = null,
    val onClick: (() -> Unit)? = null,
    /** Colour of [note] when it should stand out (e.g. spending went up); default is the quiet help colour. */
    val noteColor: Color? = null,
)

/**
 * A labelled bar list: each row shows its name, % of the whole and amount, with a bar for the share. Shows the first
 * [maxRows] rows and a "Show all" button for the rest.
 */
@Composable
fun ShareList(rows: List<ShareRow>, maxRows: Int = 6, currency: Currency? = null) {
    val d = LocalDisplay.current
    var all by rememberSaveable { mutableStateOf(false) }
    val shown = if (all) rows else rows.take(maxRows)
    Column {
        shown.forEach { r ->
            val click = r.onClick
            Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 48.dp).then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
                .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(d.percent(r.share), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        Text(d.money(r.amount, currency ?: d.home), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ShareBar(r.share.toFloat(), r.color)
                    r.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = r.noteColor ?: MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (click != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(start = 4.dp), tint = MaterialTheme.colorScheme.outline)
            }
        }
        if (rows.size > maxRows) TextButton(onClick = { all = !all }) { Text(if (all) t("Show fewer") else t("Show all {0}", rows.size)) }
    }
}

/** A one-line explanation under a chart. */
@Composable
fun ChartCaption(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun LegendDot(color: Color) = Box(Modifier.size(10.dp).clip(CircleShape).background(color))

/**
 * Net-worth line with a shaded area, and a dashed line that also leaves out locked savings; first and last month marked.
 * With [loans], both lines leave loans out (a large loan on the same scale would flatten them).
 */
@Composable
fun WorthLine(points: List<WorthPoint>, loans: Boolean = false, onPoint: ((Int) -> Unit)? = null) {
    val d = LocalDisplay.current
    val line = MaterialTheme.colorScheme.primary
    val liquid = MaterialTheme.colorScheme.tertiary
    val zero = MaterialTheme.colorScheme.outlineVariant
    val press = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val touch = rememberChartTouch()
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val measurer = rememberTextMeasurer()
    val font = MaterialTheme.typography.labelSmall.fontFamily
    val tap by rememberUpdatedState(onPoint)
    if (points.isEmpty()) return
    val tapModifier = if (onPoint == null) Modifier else Modifier
        .semantics {
            customActions = points.mapIndexed { i, p -> CustomAccessibilityAction(t("Open {0}", d.month(p.date))) { tap?.invoke(i); true } }
        }
        .pointerInput(points.size) {
            val n = points.size
            detectTapOrScrub(touch, hit = { o -> ChartHit.nearestPoint(o.x, size.width.toFloat(), n) ?: -1 }) { o ->
                ChartHit.nearestPoint(o.x, size.width.toFloat(), n)?.let { tap?.invoke(it) }
            }
        }
    fun WorthPoint.main() = if (loans) withoutLoans else net
    fun WorthPoint.second(): Long = main() - locked
    val values = points.flatMap { listOf(it.main(), it.second()) } + 0L
    val min = values.min(); val max = values.max().takeIf { it != min } ?: (min + 1)
    val described = t(if (loans) "Net worth without loans from {0} in {1} to {2} in {3}" else "Net worth from {0} in {1} to {2} in {3}",
        d.money(points.first().main(), compact = true), d.month(points.first().date), d.money(points.last().main(), compact = true), d.month(points.last().date))
    // Looked up once here rather than on every frame while scrubbing.
    val withoutLockedFmt = t("Without locked {0}")
    val grow = rememberChartGrow()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = described }.then(tapModifier)) {
            fun x(i: Int) = if (points.size == 1) size.width / 2 else size.width * i / (points.size - 1)
            fun y(v: Long) = size.height - size.height * (v - min).toFloat() / (max - min)
            val pressed = touch.index
            if (pressed in points.indices) drawLine(press, Offset(x(pressed), 0f), Offset(x(pressed), size.height), 24.dp.toPx())
            drawLine(zero, Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx())
            val path = Path(); val area = Path()
            points.forEachIndexed { i, p ->
                if (i == 0) { path.moveTo(x(i), y(p.main())); area.moveTo(x(i), size.height); area.lineTo(x(i), y(p.main())) }
                else { path.lineTo(x(i), y(p.main())); area.lineTo(x(i), y(p.main())) }
            }
            area.lineTo(x(points.lastIndex), size.height); area.close()
            // Drawn left to right the first time it shows.
            clipRect(right = size.width * grow.value + 8.dp.toPx()) {
                drawPath(area, line.copy(alpha = 0.12f))
                drawPath(path, line, style = Stroke(3.dp.toPx()))
                val lp = Path()
                points.forEachIndexed { i, p -> if (i == 0) lp.moveTo(x(i), y(p.second())) else lp.lineTo(x(i), y(p.second())) }
                drawPath(lp, liquid, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
                points.forEachIndexed { i, p -> drawCircle(line, if (i == pressed) 6.dp.toPx() else 3.dp.toPx(), Offset(x(i), y(p.main()))) }
            }
            val hover = touch.hover
            if (hover in points.indices) {
                val p = points[hover]
                val text = d.month(p.date) + "\n" + d.money(p.main()) + (if (p.locked != 0L) "\n" + withoutLockedFmt.replace("{0}", d.money(p.second())) else "")
                val py = y(p.main())
                drawChartTooltip(measurer, text, TextStyle(fontSize = 11.sp, color = tipInk, fontFamily = font, fontWeight = FontWeight.Medium),
                    tipBg, x(hover), py - 6.dp.toPx(), py + 6.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(d.month(points.first().date) + "\n" + barLabel(d, points.first().main()), Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (points.size > 1) Text(d.month(points.last().date) + "\n" + barLabel(d, points.last().main()), Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        }
    }
}

/** GitHub-style calendar: columns are weeks (Sunday first), cells shaded by spend quartile. */
@Composable
fun SpendHeatmap(start: LocalDate, end: LocalDate, daily: Map<LocalDate, Long>, onDay: ((LocalDate) -> Unit)? = null) {
    val d = LocalDisplay.current
    val base = MoneyColors.expense()
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val press = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    // Touched cell as days after the first Sunday of the grid; read only while drawing.
    val touch = rememberChartTouch()
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val measurer = rememberTextMeasurer()
    val font = MaterialTheme.typography.labelSmall.fontFamily
    val tap by rememberUpdatedState(onDay)
    val days = ChronoUnit.DAYS.between(start, end).toInt() + 1
    if (days > 400) return
    val sorted = daily.values.filter { it > 0 }.sorted()
    fun q(p: Double) = sorted.getOrNull(((sorted.size - 1) * p).toInt()) ?: 0L
    val cuts = listOf(q(0.25), q(0.5), q(0.75))
    val firstSunday = start.minusDays((start.dayOfWeek.value % 7).toLong())
    val weeks = (ChronoUnit.DAYS.between(firstSunday, end).toInt() / 7) + 1
    val top = daily.maxByOrNull { it.value }
    val byDow = daily.entries.groupBy { it.key.dayOfWeek }.mapValues { (_, v) -> v.sumOf { it.value } }
    val topDow = byDow.maxByOrNull { it.value }?.key?.getDisplayName(java.time.format.TextStyle.FULL, dayLocale())
    val described = t("Calendar of daily spending, {0} days with spending", daily.count { it.value > 0 }) +
        (top?.let { t(". Biggest day {0}, {1}", d.date(it.key), d.money(it.value)) } ?: "")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Up to ~2 months: a calendar (weeks as rows, Sunday to Saturday across), big enough to read.
        // Longer ranges: weeks as columns, like a contribution graph.
        val calendar = weeks <= 10
        if (calendar) Row(Modifier.fillMaxWidth()) {
            t("S M T W T F S").split(" ").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center)
            }
        }
        val tapModifier = if (onDay == null) Modifier else Modifier
            .semantics {
                // A long range has hundreds of days; TalkBack lists the days with spending in a calendar-sized one.
                if (calendar) customActions = daily.keys.filter { (daily[it] ?: 0L) > 0 && !it.isBefore(start) && !it.isAfter(end) }.sorted()
                    .map { day -> CustomAccessibilityAction(t("Open {0}", d.date(day))) { tap?.invoke(day); true } }
            }
            .pointerInput(start, end, calendar) {
                fun hit(o: Offset): Int {
                    val cell = if (calendar) size.width / 7f else minOf(size.width.toFloat() / weeks, size.height / 7f)
                    return ChartHit.heatmapCell(o.x, o.y, cell, calendar, weeks, firstSunday, start, end)
                }
                detectTapOrScrub(touch, hit = ::hit) { o -> hit(o).takeIf { it >= 0 }?.let { tap?.invoke(firstSunday.plusDays(it.toLong())) } }
            }
        Canvas((if (calendar) Modifier.fillMaxWidth().aspectRatio(7f / weeks) else Modifier.fillMaxWidth().height((7 * 16).dp))
            .semantics { contentDescription = described }.then(tapModifier)) {
            val cell = if (calendar) size.width / 7 else minOf(size.width / weeks, size.height / 7)
            val hit = touch.index.takeIf { it >= 0 }?.let { firstSunday.plusDays(it.toLong()) }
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
                if (date == hit) drawRoundRect(press, Offset(x + gap, y + gap), Size(cell - 2 * gap, cell - 2 * gap), CornerRadius(if (calendar) 6.dp.toPx() else 3f))
            }
            val hover = touch.hover
            if (hover >= 0) {
                val day = firstSunday.plusDays(hover.toLong())
                val (w, r) = hover / 7 to hover % 7
                val (x, y) = if (calendar) r * cell to w * cell else w * cell to r * cell
                drawChartTooltip(measurer, d.date(day) + "\n" + d.money(daily[day] ?: 0L),
                    TextStyle(fontSize = 11.sp, color = tipInk, fontFamily = font, fontWeight = FontWeight.Medium), tipBg, x + cell / 2, y, y + cell)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ChartCaption(t("Less"))
            listOf(empty, base.copy(alpha = 0.25f), base.copy(alpha = 0.45f), base.copy(alpha = 0.7f), base).forEach {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(it))
            }
            ChartCaption(t("More"))
        }
        if (top != null) ChartCaption(t("Biggest day: {0} · {1}", d.date(top.key), d.money(top.value)))
        topDow?.let { ChartCaption(t("You spend most on {0}s", it)) }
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
fun CashFlowTrendCard(buckets: List<FlowBucket>, currency: Currency, modifier: Modifier = Modifier,
                      onBar: ((bucket: FlowBucket, income: Boolean) -> Unit)? = null) {
    if (buckets.all { it.income == 0L && it.expense == 0L }) return
    val d = LocalDisplay.current
    // Callers place this card with their own margins, so it is drawn like a KCard without KCard's outer padding.
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KCardTitle(t("Cash in and out"))
            IncomeExpenseBars(buckets, buckets.map { d.month(it.period.start).take(3) }, currency = currency,
                onBar = onBar?.let { open -> { i, income -> open(buckets[i], income) } })
            val last = buckets.last()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(t("In {0}", d.money(last.income, currency)), color = MoneyColors.income(), style = MaterialTheme.typography.bodySmall)
                Text(t("Out {0}", d.money(last.expense, currency)), color = MoneyColors.expense(), style = MaterialTheme.typography.bodySmall)
                Text(t("Net {0}", d.money(last.net, currency)), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
            ChartCaption(t("Totals for {0}, without transfers between these accounts or corrections.", d.month(last.period.start)))
        }
    }
}

/**
 * A running balance as a smooth line over a shaded area (Home's "Balance over time"): short amounts up the left and a
 * few dates along the bottom, in the user's calendar. Dragging across shows the day and its balance; a tap calls
 * [onTap] with the day's index. The lines are built once per size and data; the touched day is read only while
 * drawing, so scrubbing redraws the chart without recomposing anything.
 */
@Composable
fun BalanceLine(
    dates: List<LocalDate>, balances: List<Long>, currency: Currency, modifier: Modifier = Modifier,
    height: Dp = 170.dp, onTap: ((Int) -> Unit)? = null,
) {
    val d = LocalDisplay.current
    val n = balances.size
    if (n == 0 || dates.size != n) return
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val font = MaterialTheme.typography.labelSmall.fontFamily
    val measurer = rememberTextMeasurer()
    val touch = rememberChartTouch()
    val tap by rememberUpdatedState(onTap)
    // A little room above and below the line, so it never runs along the edge; a flat line sits in the middle.
    val lo0 = balances.min(); val hi0 = balances.max()
    val pad = ((hi0 - lo0) / 8).takeIf { it > 0 } ?: maxOf(kotlin.math.abs(hi0) / 10, 100L)
    val lo = lo0 - pad; val hi = hi0 + pad
    val yLabels = listOf(hi0, (lo0 + hi0) / 2, lo0).distinct().map { it to barLabel(d, it, currency) }
    val xLabels = (0..4).map { k -> if (n == 1) 0 else Math.round(k * (n - 1) / 4f) }.distinct().map { it to d.shortDate(dates[it]) }
    val labelStyle = TextStyle(fontSize = 10.sp, color = ink, fontFamily = font)
    val tipStyle = TextStyle(fontSize = 11.sp, color = tipInk, fontFamily = font, fontWeight = FontWeight.Medium)
    // Where the plot sits (left edge, width), written while drawing and read by the touch handler.
    val plot = androidx.compose.runtime.remember { FloatArray(2) }
    val grow = rememberChartGrow()
    val described = t("Balance from {0} on {1} to {2} on {3}", d.money(balances.first(), currency, compact = true), d.date(dates.first()),
        d.money(balances.last(), currency, compact = true), d.date(dates.last()))
    val touchModifier = Modifier.pointerInput(n) {
        fun hit(o: Offset): Int = ChartHit.nearestPoint(o.x - plot[0], plot[1], n) ?: -1
        detectTapOrScrub(touch, hit = ::hit, pressable = { false }) { o -> hit(o).takeIf { it >= 0 }?.let { tap?.invoke(it) } }
    }
    Spacer(modifier.fillMaxWidth().height(height).semantics { contentDescription = described }.then(touchModifier)
        .drawWithCache {
            val yTexts = yLabels.map { (v, s) -> v to measurer.measure(s, labelStyle, maxLines = 1) }
            val xTexts = xLabels.map { (i, s) -> i to measurer.measure(s, labelStyle, maxLines = 1) }
            val gap = 6.dp.toPx()
            val left = (yTexts.maxOfOrNull { it.second.size.width } ?: 0) + gap
            val bottomBand = (xTexts.maxOfOrNull { it.second.size.height } ?: 0) + gap
            val top = 8.dp.toPx()
            val w = (size.width - left - 4.dp.toPx()).coerceAtLeast(1f)
            val plotBottom = size.height - bottomBand
            val h = (plotBottom - top).coerceAtLeast(1f)
            plot[0] = left; plot[1] = w
            fun x(i: Int) = if (n == 1) left + w / 2 else left + w * i / (n - 1)
            fun y(v: Long) = top + h - h * ((v - lo).toDouble() / (hi - lo)).toFloat()
            val path = Path(); val area = Path()
            for (i in 0 until n) {
                val px = x(i); val py = y(balances[i])
                if (i == 0) { path.moveTo(px, py); area.moveTo(px, plotBottom); area.lineTo(px, py) }
                else {
                    // Halfway control points: smooth, and never overshooting a day's balance.
                    val mx = (x(i - 1) + px) / 2; val prevY = y(balances[i - 1])
                    path.cubicTo(mx, prevY, mx, py, px, py); area.cubicTo(mx, prevY, mx, py, px, py)
                }
            }
            if (n == 1) {
                // One day: a flat line across.
                val py = y(balances[0])
                path.reset(); path.moveTo(left, py); path.lineTo(left + w, py)
                area.reset(); area.moveTo(left, plotBottom); area.lineTo(left, py); area.lineTo(left + w, py); area.lineTo(left + w, plotBottom)
            } else area.lineTo(x(n - 1), plotBottom)
            area.close()
            val fill = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(line.copy(alpha = 0.28f), line.copy(alpha = 0.02f)), top, plotBottom)
            val stroke = Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            onDrawBehind {
                yTexts.forEach { (v, tl) ->
                    val yy = y(v)
                    drawLine(grid, Offset(left, yy), Offset(left + w, yy), 1.dp.toPx())
                    drawText(tl, topLeft = Offset(left - gap - tl.size.width, (yy - tl.size.height / 2).coerceIn(0f, size.height - tl.size.height)))
                }
                if (lo < 0 && hi > 0) drawLine(ink.copy(alpha = 0.5f), Offset(left, y(0)), Offset(left + w, y(0)), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                // Drawn left to right the first time it shows.
                clipRect(right = left + w * grow.value + 4.dp.toPx()) {
                    drawPath(area, fill)
                    drawPath(path, line, style = stroke)
                }
                // Dates along the bottom, skipping one that would run into the one before.
                var lastRight = -1f
                xTexts.forEach { (i, tl) ->
                    val lx = (x(i) - tl.size.width / 2).coerceIn(0f, size.width - tl.size.width)
                    if (lx > lastRight + gap) { drawText(tl, topLeft = Offset(lx, plotBottom + gap / 2)); lastRight = lx + tl.size.width }
                }
                val hover = touch.hover
                if (hover in 0 until n) {
                    val hx = x(hover); val hy = y(balances[hover])
                    drawLine(ink.copy(alpha = 0.6f), Offset(hx, top), Offset(hx, plotBottom), 1.dp.toPx())
                    drawCircle(line, 5.dp.toPx(), Offset(hx, hy))
                    drawCircle(tipInk, 2.5.dp.toPx(), Offset(hx, hy))
                    drawChartTooltip(measurer, d.date(dates[hover]) + "\n" + d.money(balances[hover], currency), tipStyle, tipBg, hx, hy - 8.dp.toPx(), hy + 8.dp.toPx())
                } else drawCircle(line, 3.5.dp.toPx(), Offset(x(n - 1), y(balances[n - 1])))
            }
        })
}
