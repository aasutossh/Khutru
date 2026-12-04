package app.khutru.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.khutru.core.money.CalcInput

/**
 * Amount keypad: phone-style digits, operators down the right, then clear / equals / done. A second operator replaces
 * the first; long-press ⌫ clears. Keys go to [onKey] as [CalcInput] keys.
 */
@Composable
fun CalculatorPad(onKey: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, doneLabel: String = "Done") {
    val haptic = LocalHapticFeedback.current
    fun press(k: String) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(k) }
    val rows = listOf(listOf("1", "2", "3", "÷"), listOf("4", "5", "6", "×"), listOf("7", "8", "9", "−"), listOf(".", "0", CalcInput.BACK, "+"))
    // Tighter on small phones, so the account and category stay in view above the pad.
    val small = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 720
    Column(modifier.padding(horizontal = 10.dp, vertical = if (small) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(if (small) 6.dp else 8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    when {
                        k == CalcInput.BACK -> Key(onClick = { press(k) }, onLong = { press(CalcInput.CLEAR) }, kind = KeyKind.DIGIT) {
                            Icon(Icons.AutoMirrored.Filled.Backspace, "Delete (hold to clear)")
                        }
                        k in CalcInput.OPERATORS -> Key(onClick = { press(k) }, kind = KeyKind.OP) { KeyText(k) }
                        else -> Key(onClick = { press(k) }, kind = KeyKind.DIGIT) { KeyText(k) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Key(onClick = { press(CalcInput.CLEAR) }, kind = KeyKind.OP) { KeyText("C") }
            Key(onClick = { press(CalcInput.EQUALS) }, kind = KeyKind.OP) { KeyText("=") }
            Key(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onDone() }, kind = KeyKind.DONE, weight = 2f) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Check, null); Text(doneLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private enum class KeyKind { DIGIT, OP, DONE }

@Composable
private fun KeyText(k: String) = Text(k, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Key(onClick: () -> Unit, kind: KeyKind, weight: Float = 1f, onLong: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (kind) {
        KeyKind.DIGIT -> cs.surfaceContainerHighest to cs.onSurface
        KeyKind.OP -> cs.secondaryContainer to cs.onSecondaryContainer
        KeyKind.DONE -> cs.primary to cs.onPrimary
    }
    val keyHeight = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 720) 44.dp else 58.dp
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.large,
        modifier = Modifier.weight(weight).height(keyHeight).clip(MaterialTheme.shapes.large)
            .combinedClickable(onClick = onClick, onLongClick = onLong)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

