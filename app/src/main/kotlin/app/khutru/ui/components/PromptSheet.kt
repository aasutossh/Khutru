package app.khutru.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import app.khutru.ui.i18n.t

/**
 * A short "moving on" cue when [key] (the question) changes: the new content slides in a little from the right and
 * fades up (180 ms). Nothing on first show. Pair with animateContentSize so the sheet eases to the new height.
 */
@Composable
fun Modifier.stepEnter(key: Any): Modifier {
    // The start (0) is set in the same composition that brings the new content, so its first frame is already the
    // dimmed, shifted one. Setting it from the effect drew one full frame first: the step flashed, dimmed, then faded up.
    val p = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val last = androidx.compose.runtime.remember { arrayOf<Any?>(key) }
    if (last[0] != key) { last[0] = key; p.floatValue = 0f }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (p.floatValue == 1f) return@LaunchedEffect // first show: nothing to animate
        androidx.compose.animation.core.animate(p.floatValue, 1f,
            animationSpec = androidx.compose.animation.core.tween(180, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ -> p.floatValue = v }
    }
    return graphicsLayer { alpha = 0.3f + 0.7f * p.floatValue; translationX = (1f - p.floatValue) * 24.dp.toPx() }
}

/**
 * One question of a guided setup, in front of the full page it fills in (Cashew style): the [question] as a headline,
 * its field(s) ([content]) and one wide button named after what comes next ([primaryLabel], e.g. "Choose account";
 * the last one names the final action). [onSkip] adds a quiet "Skip" under it for optional questions.
 *
 * Every answer should go straight into the page's own state, so a tap outside or Back ([onDismiss]) closes the prompt
 * and keeps everything given so far. Call this once per screen and change [question] to move on: the sheet stays up.
 *
 * The buttons clear focus first and run their action a frame later: swapping out a focused text field in the same
 * frame crashed Compose ("visitAncestors called on an unattached node").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KPromptSheet(
    question: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit,
    primaryEnabled: Boolean = true,
    onSkip: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    fun later(action: () -> Unit) {
        focusManager.clearFocus()
        scope.launch { withFrameNanos { }; action() }
    }
    // Each question starts with its first text field focused (keyboard up), as the new-entry title does. The group
    // itself cannot take focus, so asking it for focus hands it to the first field inside; questions without a field
    // (chips only) take nothing, because chips do not take focus on a touch screen.
    val fields = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(question) {
        // Not before the sheet has finished sliding up: focusing at once put the keyboard up first and the sheet
        // came up after it. Later questions find the sheet already open and focus straight away.
        androidx.compose.runtime.snapshotFlow { sheet.currentValue == androidx.compose.material3.SheetValue.Expanded }
            .first { it }
        withFrameNanos { }
        runCatching { fields.requestFocus() }
    }
    // Only the status bar inset on the sheet: the bottom bar runs under the gesture bar and pads itself (keyboard included).
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, dragHandle = null,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets.statusBars }) {
        Column(Modifier.fillMaxWidth().animateContentSize(androidx.compose.animation.core.tween(180))) {
            Column(
                Modifier.weight(1f, fill = false).stepEnter(question).focusRequester(fields).focusGroup()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(question, Modifier.padding(start = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                // A page opened from here would sit behind this sheet's window: no "+ Account" in pickers inside it.
                androidx.compose.runtime.CompositionLocalProvider(app.khutru.ui.txn.LocalAddAccount provides null) { content() }
            }
            onSkip?.let { skip ->
                TextButton(onClick = { later(skip) }, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp).heightIn(min = 48.dp)) { Text(t("Skip")) }
            }
            KBarButton(primaryLabel, { later(onPrimary) }, enabled = primaryEnabled)
        }
    }
}
