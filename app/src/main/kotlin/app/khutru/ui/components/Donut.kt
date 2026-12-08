package app.khutru.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.khutru.ui.reports.ChartHit
import app.khutru.ui.reports.detectTapOrScrub
import app.khutru.ui.reports.rememberChartTouch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import app.khutru.ui.i18n.t

data class DonutSlice(val name: String, val value: Long, val color: Color)

/**
 * A donut with each slice named and its share written beside it, joined by a short line, so the chart reads without a
 * legend. Slices under [minShare] are folded into "Other" so labels never pile up. [center] is two lines in the hole.
 */
@Composable
fun LabeledDonut(
    slices: List<DonutSlice>,
    center: Pair<String, String>? = null,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    minShare: Double = 0.05,
    maxSlices: Int = 6,
    otherColor: Color = Color(0xFF9A97A3),
    /** Tapping a slice passes its index in [slices]; "Other" (several slices folded together) is not tappable. */
    onSlice: ((Int) -> Unit)? = null,
) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1).toDouble()
    // Each shown slice with its index in [slices] (-1 for "Other").
    val shownWithIndex = remember(slices) {
        val sorted = slices.withIndex().filter { it.value.value > 0 }.sortedByDescending { it.value.value }
        val (big0, small0) = sorted.partition { it.value.value / total >= minShare }
        val big = big0.take(maxSlices - 1); val small = big0.drop(maxSlices - 1) + small0
        big.map { it.value to it.index } +
            (if (small.isNotEmpty()) listOf(DonutSlice(t("Other"), small.sumOf { it.value.value }, otherColor) to -1) else emptyList())
    }
    val shown = remember(shownWithIndex) { shownWithIndex.map { it.first } }
    // The touched slice is read only while drawing, so a press or scrub redraws the donut without recomposing it.
    val touch = rememberChartTouch()
    val grow = app.khutru.ui.reports.rememberChartGrow()
    val tap by rememberUpdatedState(onSlice)
    val tapModifier = if (onSlice == null) Modifier else Modifier
        .semantics {
            customActions = shownWithIndex.filter { it.second >= 0 }.map { (s, i) -> CustomAccessibilityAction(t("Open {0}", s.name)) { tap?.invoke(i); true } }
        }
        .pointerInput(shownWithIndex) {
            val values = shownWithIndex.map { it.first.value }
            fun angleHit(o: Offset): Int =
                ChartHit.slice(ChartHit.clockAngle(o.x - size.width / 2f, o.y - size.height / 2f), values) ?: -1
            fun hit(o: Offset): Int {
                val r = minOf(size.height * 0.30f, size.width * 0.20f)
                val dx = o.x - size.width / 2f; val dy = o.y - size.height / 2f
                // The hole (with the total in it) is not part of any slice.
                if (dx * dx + dy * dy < (r * 0.75f) * (r * 0.75f)) return -1
                return angleHit(o)
            }
            // A scrub follows the finger's angle round the ring (even across the hole) and also names "Other"; only a
            // press on an openable slice shades it.
            detectTapOrScrub(touch, hit = ::hit, scrubHit = ::angleHit, pressable = { shownWithIndex[it].second >= 0 }) { o ->
                hit(o).takeIf { it >= 0 }?.let { shownWithIndex[it].second }?.takeIf { it >= 0 }?.let { tap?.invoke(it) }
            }
        }
    val d = LocalDisplay.current
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outline
    val font = MaterialTheme.typography.bodySmall.fontFamily
    val described = shown.joinToString(", ") { it.name + " " + d.percent(it.value / total) }
    // Geometry and text are worked out once per size and data (drawWithCache), not on every frame: scrolling past the
    // chart only replays the drawing.
    Spacer(modifier.fillMaxWidth().height(height).semantics { contentDescription = t("Chart: {0}", described) }.then(tapModifier).drawWithCache {
        val r = minOf(size.height * 0.30f, size.width * 0.20f)
        val stroke = Stroke(r * 0.42f)
        val pressedStroke = Stroke(r * 0.54f)
        val c = Offset(size.width / 2, size.height / 2)
        class Arc(val color: Color, val start: Float, val sweep: Float)
        class Label(val right: Boolean, var y: Float, val anchor: Offset, val elbow: Offset, val name: String, val pct: String)
        val arcs = ArrayList<Arc>(shown.size)
        val labels = ArrayList<Label>(shown.size)
        var start = -90f
        shown.forEach { s ->
            val sweep = (s.value / total * 360).toFloat()
            arcs += Arc(s.color, start, (sweep - 1.2f).coerceAtLeast(0.5f))
            val mid = Math.toRadians((start + sweep / 2).toDouble())
            val p1 = Offset(c.x + (r + stroke.width / 2 + 4.dp.toPx()) * cos(mid).toFloat(), c.y + (r + stroke.width / 2 + 4.dp.toPx()) * sin(mid).toFloat())
            val p2 = Offset(c.x + (r + stroke.width / 2 + 16.dp.toPx()) * cos(mid).toFloat(), c.y + (r + stroke.width / 2 + 16.dp.toPx()) * sin(mid).toFloat())
            labels += Label(cos(mid) >= 0, p2.y, p1, p2, s.name, d.percent(s.value / total))
            start += sweep
        }
        // Keep labels on each side at least two lines apart.
        val gap = 30.dp.toPx()
        listOf(true, false).forEach { side ->
            val l = labels.filter { it.right == side }.sortedBy { it.y }
            for (i in 1 until l.size) if (l[i].y - l[i - 1].y < gap) l[i].y = l[i - 1].y + gap
        }
        val nameStyle = TextStyle(fontSize = 12.sp, color = sub, fontFamily = font)
        val pctStyle = TextStyle(fontSize = 13.sp, color = ink, fontWeight = FontWeight.Bold, fontFamily = font)
        val lineW = 1.dp.toPx()
        class Placed(val from: Offset, val elbow: Offset, val end: Offset, val name: androidx.compose.ui.text.TextLayoutResult,
                     val nameAt: Offset, val pct: androidx.compose.ui.text.TextLayoutResult, val pctAt: Offset)
        val placed = labels.map { l ->
            val x = l.elbow.x + (if (l.right) 10.dp.toPx() else -10.dp.toPx())
            val maxW = (if (l.right) size.width - x - 4.dp.toPx() else x - 4.dp.toPx()).roundToInt().coerceAtLeast(1)
            val name = measurer.measure(l.name, nameStyle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxW))
            val pct = measurer.measure(l.pct, pctStyle)
            val tx = { w: Int -> if (l.right) x + 4.dp.toPx() else x - 4.dp.toPx() - w }
            Placed(l.anchor, Offset(l.elbow.x, l.y), Offset(x, l.y), name, Offset(tx(name.size.width), l.y - name.size.height),
                pct, Offset(tx(pct.size.width), l.y))
        }
        val centerText = center?.let { (top, bottom) ->
            val t = measurer.measure(top, TextStyle(fontSize = 11.sp, color = sub, fontFamily = font))
            val b = measurer.measure(bottom, TextStyle(fontSize = 15.sp, color = ink, fontWeight = FontWeight.Bold, fontFamily = font))
            Pair(t, b)
        }
        val arcTopLeft = Offset(c.x - r, c.y - r); val arcSize = Size(2 * r, 2 * r)
        onDrawBehind {
            val p = touch.index
            // First show: the ring sweeps round from the top, then the labels fade in.
            val g = grow.value
            arcs.forEachIndexed { i, it ->
                drawArc(it.color, -90f + (it.start + 90f) * g, it.sweep * g, false, arcTopLeft, arcSize, style = if (i == p) pressedStroke else stroke)
            }
            val a = ((g - 0.6f) / 0.4f).coerceIn(0f, 1f)
            if (a > 0f) placed.forEach { p ->
                drawLine(line, p.from, p.elbow, lineW, alpha = a); drawLine(line, p.elbow, p.end, lineW, alpha = a)
                drawText(p.name, topLeft = p.nameAt, alpha = a); drawText(p.pct, topLeft = p.pctAt, alpha = a)
            }
            // While scrubbing, the hole names the slice under the finger and its amount instead of the total.
            val hover = touch.hover
            val hoverText = shown.getOrNull(hover)?.let { s ->
                val holeW = (r * 1.4f).roundToInt().coerceAtLeast(1)
                val t = measurer.measure(s.name, TextStyle(fontSize = 11.sp, color = sub, fontFamily = font), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, constraints = androidx.compose.ui.unit.Constraints(maxWidth = holeW))
                val b = measurer.measure(d.money(s.value, compact = true), TextStyle(fontSize = 15.sp, color = ink, fontWeight = FontWeight.Bold, fontFamily = font),
                    maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = holeW))
                Pair(t, b)
            }
            (hoverText ?: centerText)?.let { (t, b) ->
                drawText(t, topLeft = Offset(c.x - t.size.width / 2, c.y - t.size.height))
                drawText(b, topLeft = Offset(c.x - b.size.width / 2, c.y))
            }
        }
    })
}
