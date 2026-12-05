package app.khutru.ui.reports

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * The section of a chart under the finger. [index] is -1 when nothing is touched. [scrubbing] is true while the finger
 * drags across the chart (the chart then shows a tooltip); a plain press only shades the section. Both are read only
 * while drawing, so a touch redraws the chart without recomposing it.
 */
@Stable
class ChartTouch internal constructor(private val haptic: HapticFeedback) {
    var index by mutableIntStateOf(-1)
        private set
    var scrubbing by mutableStateOf(false)
        private set

    internal fun press(i: Int) { index = i; scrubbing = false }

    internal fun scrub(i: Int) {
        if (i != index && i >= 0) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        index = i; scrubbing = true
    }

    internal fun clear() { index = -1; scrubbing = false }

    /** The touched section while scrubbing, else -1. */
    val hover: Int get() = if (scrubbing) index else -1
}

@Composable
fun rememberChartTouch(): ChartTouch {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) { ChartTouch(haptic) }
}

/**
 * Tap or scrub on a chart. A tap (released before moving past touch slop) calls [onTap] and nothing else. A press
 * that moves sideways past the slop scrubs: [touch] follows the section [hit] finds under the finger (-1 for none),
 * in any direction, until release; releasing a scrub opens nothing. A vertical move is left to the page, so it still
 * scrolls. While pressed, the section is shaded only when [pressable] allows it. [scrubHit] can be looser than [hit].
 */
suspend fun PointerInputScope.detectTapOrScrub(
    touch: ChartTouch,
    hit: (Offset) -> Int,
    scrubHit: (Offset) -> Int = hit,
    pressable: (Int) -> Boolean = { true },
    onTap: (Offset) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    touch.press(hit(down.position).takeIf { it >= 0 && pressable(it) } ?: -1)
    try {
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
        if (start == null) {
            // Either the finger lifted (a tap) or the page took the gesture (a scroll, which consumes it).
            val up = currentEvent.changes.firstOrNull { it.id == down.id }
            touch.clear()
            if (up != null && up.changedToUp() && !up.isConsumed) {
                up.consume()
                onTap(up.position)
            }
            return@awaitEachGesture
        }
        touch.scrub(scrubHit(start.position))
        drag(start.id) { change ->
            change.consume()
            val i = scrubHit(change.position)
            if (i != touch.index) touch.scrub(i)
        }
    } finally {
        touch.clear()
    }
}

/**
 * A small rounded tooltip with [text] (may hold line breaks) centred on [anchorX] and kept inside the canvas. It sits
 * above [anchorTop] when it fits, else below [anchorBottom].
 */
fun DrawScope.drawChartTooltip(
    measurer: TextMeasurer, text: String, style: TextStyle, background: Color,
    anchorX: Float, anchorTop: Float, anchorBottom: Float = anchorTop,
) {
    val padH = 8.dp.toPx(); val padV = 4.dp.toPx()
    val maxText = (size.width - 2 * padH).toInt().coerceAtLeast(1)
    val t = measurer.measure(text, style, constraints = Constraints(maxWidth = maxText))
    val w = t.size.width + 2 * padH
    val h = t.size.height + 2 * padV
    val left = ChartHit.tooltipLeft(anchorX, w, size.width)
    val top = ChartHit.tooltipTop(anchorTop, anchorBottom, h, 6.dp.toPx(), size.height)
    drawRoundRect(background, Offset(left, top), Size(w, h), CornerRadius(6.dp.toPx()))
    drawText(t, topLeft = Offset(left + padH, top + padV))
}
