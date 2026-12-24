package app.khutru.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.khutru.core.money.CalcInput
import app.khutru.ui.i18n.t

/**
 * Amount keypad, laid out as in Cashew: one rounded block of keys with no gaps, digits on the left and ÷ × − + down
 * the right, then one wide button under it. No "=" or "C": the amount shows the worked-out sum as you type, the button
 * works it out, and holding ⌫ clears. A second operator replaces the first. Keys go to [onKey] as [CalcInput] keys.
 */
@Composable
fun CalculatorPad(onKey: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, doneLabel: String = t("Done")) {
    val haptic = LocalHapticFeedback.current
    fun press(k: String) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(k) }
    val rows = listOf(listOf("1", "2", "3", "÷"), listOf("4", "5", "6", "×"), listOf("7", "8", "9", "−"), listOf(".", "0", CalcInput.BACK, "+"))
    // Shorter keys on small phones, so the account and category stay in view above the pad.
    val small = LocalConfiguration.current.screenHeightDp < 720
    val keyHeight = if (small) 48.dp else 60.dp
    // Full width of the screen, as in Cashew (a width cap left a gap on the right of wider phones).
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (small) 6.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (small) 10.dp else 15.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)) {
            rows.forEach { row ->
                Row {
                    row.forEach { k ->
                        if (k == CalcInput.BACK) Key(keyHeight, onClick = { press(k) }, onLong = { press(CalcInput.CLEAR) }) {
                            Icon(Icons.AutoMirrored.Filled.Backspace, t("Delete (hold to clear)"))
                        } else Key(keyHeight, onClick = { press(k) }) {
                            Text(k, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        Button(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onDone() },
            modifier = Modifier.fillMaxWidth().height(if (small) 48.dp else 56.dp)) {
            Text(doneLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Key(height: androidx.compose.ui.unit.Dp, onClick: () -> Unit, onLong: (() -> Unit)? = null, content: @Composable () -> Unit) {
    // Plain foundation key (no Material Surface): the pad sits under lazy content that can be deactivated.
    Box(Modifier.weight(1f).height(height).clip(MaterialTheme.shapes.medium).combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLong),
        contentAlignment = Alignment.Center) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSecondaryContainer) { content() }
    }
}
