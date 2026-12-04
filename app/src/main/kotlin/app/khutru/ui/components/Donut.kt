package app.khutru.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1).toDouble()
    val shown = remember(slices) {
        val sorted = slices.filter { it.value > 0 }.sortedByDescending { it.value }
        val (big0, small0) = sorted.partition { it.value / total >= minShare }
        val big = big0.take(maxSlices - 1); val small = big0.drop(maxSlices - 1) + small0
        big + (if (small.isNotEmpty()) listOf(DonutSlice("Other", small.sumOf { it.value }, otherColor)) else emptyList())
    }
    val d = LocalDisplay.current
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outline
    val font = MaterialTheme.typography.bodySmall.fontFamily
    val described = shown.joinToString(", ") { it.name + " " + d.percent(it.value / total) }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = "Chart: $described" }) {
        val r = minOf(size.height * 0.30f, size.width * 0.20f)
        val stroke = r * 0.42f
        val c = Offset(size.width / 2, size.height / 2)
        var start = -90f
        data class Label(val right: Boolean, var y: Float, val anchor: Offset, val elbow: Offset, val name: String, val pct: String)
        val labels = mutableListOf<Label>()
        shown.forEach { s ->
            val sweep = (s.value / total * 360).toFloat()
            drawArc(s.color, start, (sweep - 1.2f).coerceAtLeast(0.5f), false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(stroke))
            val mid = Math.toRadians((start + sweep / 2).toDouble())
            val p1 = Offset(c.x + (r + stroke / 2 + 4.dp.toPx()) * cos(mid).toFloat(), c.y + (r + stroke / 2 + 4.dp.toPx()) * sin(mid).toFloat())
            val p2 = Offset(c.x + (r + stroke / 2 + 16.dp.toPx()) * cos(mid).toFloat(), c.y + (r + stroke / 2 + 16.dp.toPx()) * sin(mid).toFloat())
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
        labels.forEach { l ->
            val x = l.elbow.x + (if (l.right) 10.dp.toPx() else -10.dp.toPx())
            val end = Offset(x, l.y)
            drawLine(line, l.anchor, Offset(l.elbow.x, l.y), 1.dp.toPx()); drawLine(line, Offset(l.elbow.x, l.y), end, 1.dp.toPx())
            val name = measurer.measure(l.name, nameStyle, maxLines = 1)
            val pct = measurer.measure(l.pct, pctStyle)
            val tx = { w: Int -> if (l.right) x + 4.dp.toPx() else x - 4.dp.toPx() - w }
            val maxW = if (l.right) size.width - x - 4.dp.toPx() else x - 4.dp.toPx()
            val nm = if (name.size.width > maxW) measurer.measure(l.name, nameStyle, maxLines = 1,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxW.roundToInt().coerceAtLeast(1)), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) else name
            drawText(nm, topLeft = Offset(tx(nm.size.width), l.y - nm.size.height))
            drawText(pct, topLeft = Offset(tx(pct.size.width), l.y))
        }
        center?.let { (top, bottom) ->
            val t = measurer.measure(top, TextStyle(fontSize = 11.sp, color = sub, fontFamily = font))
            val b = measurer.measure(bottom, TextStyle(fontSize = 15.sp, color = ink, fontWeight = FontWeight.Bold, fontFamily = font))
            drawText(t, topLeft = Offset(c.x - t.size.width / 2, c.y - t.size.height))
            drawText(b, topLeft = Offset(c.x - b.size.width / 2, c.y))
        }
    }
}
