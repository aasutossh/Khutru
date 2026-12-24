package app.khutru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.khutru.ui.i18n.t

/*
 * The app's modals, one look everywhere (Cashew style): a bottom sheet with no drag handle, a headline title, the
 * content, and wide buttons at the bottom. Tapping outside or Back closes it.
 *  - KSheet: forms, choices, inputs. One wide primary button (or none, when picking a row is the action), and
 *    optionally a quiet text button under it for a second action.
 *  - KConfirmSheet: "Delete this?" and other confirmations. Cancel and the action side by side; red when destructive.
 *  - KSheetOption: a row to pick in a KSheet (icon, label, optional detail, a tick when chosen).
 * Date and time pickers stay Material dialogs.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KSheet(
    title: String,
    onDismiss: () -> Unit,
    primaryLabel: String? = null,
    onPrimary: () -> Unit = {},
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
    /** Unsaved changes: closing (swipe, tap outside, back) asks first instead of throwing them away. */
    unsaved: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var askDiscard by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val unsavedNow by androidx.compose.runtime.rememberUpdatedState(unsaved)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        if (v == androidx.compose.material3.SheetValue.Hidden && unsavedNow) { askDiscard = true; false } else true
    })
    if (askDiscard) DiscardChangesSheet(onDiscard = { askDiscard = false; onDismiss() }, onCancel = { askDiscard = false })
    // As in KPromptSheet: let go of a focused field, then act a frame later, so a text field is never swapped out
    // while focused (Compose crashes on that).
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    fun later(action: () -> Unit) {
        focusManager.clearFocus()
        scope.launch { withFrameNanos { }; action() }
    }
    // Only the status bar inset on the sheet: its bottom bar runs under the gesture bar and pads itself (keyboard included).
    ModalBottomSheet(onDismissRequest = { if (unsaved) askDiscard = true else onDismiss() }, sheetState = sheet, dragHandle = null,
        contentWindowInsets = { WindowInsets.statusBars }) {
        // The content scrolls; the bar stays in view under it.
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle(title)
                // A page opened from here would sit behind this sheet's window: no "+ Account" in pickers inside it.
                androidx.compose.runtime.CompositionLocalProvider(app.khutru.ui.txn.LocalAddAccount provides null) { content() }
            }
            if (secondaryLabel != null) TextButton(onClick = { later(onSecondary) },
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp).heightIn(min = 48.dp)) { Text(secondaryLabel) }
            if (primaryLabel != null) KBarButton(primaryLabel, { later(onPrimary) }, enabled = primaryEnabled)
            else androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding().imePadding())
        }
    }
}

/** "Discard changes?": Discard leaves and loses the changes; Cancel (or closing this) stays where it was. */
@Composable
fun DiscardChangesSheet(onDiscard: () -> Unit, onCancel: () -> Unit) =
    KConfirmSheet(t("Discard changes?"), t("Discard"), onConfirm = onDiscard, onDismiss = onCancel,
        body = t("What you changed here has not been saved and will be lost."))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KConfirmSheet(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    body: String? = null,
    destructive: Boolean = true,
    dismissLabel: String = t("Cancel"),
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, dragHandle = null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle(title)
            body?.let { Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text(dismissLabel, style = MaterialTheme.typography.titleMedium)
                }
                Button(onClick = onConfirm, modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    colors = if (destructive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()) {
                    Text(confirmLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Rows of [KSheetOption]s, close together. */
@Composable
fun KSheetOptions(content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = content)

/** A one-line row to pick in a [KSheet]: a soft tile and a tick when chosen; [detail] sits at the end, muted. */
@Composable
fun KSheetOption(
    label: String, selected: Boolean, onClick: () -> Unit, icon: ImageVector? = null, detail: String? = null,
    detailColor: Color? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .then(if (selected) Modifier.background(cs.secondaryContainer) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected }
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val fg = if (selected) cs.onSecondaryContainer else cs.onSurface
        icon?.let { Icon(it, null, tint = if (selected) fg else cs.onSurfaceVariant) }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg)
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = detailColor ?: if (selected) fg else cs.onSurfaceVariant) }
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = fg)
        }
    }
}

@Composable
private fun SheetTitle(title: String) = Text(title, Modifier.padding(start = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

/**
 * A bottom sheet drawn in the page itself, not in a window of its own: a text field in it gets focus (and the
 * keyboard) in the same frame it appears, and the sheet rides up with the keyboard instead of jumping after it. Use
 * it where the sheet opens with typing (the new-entry questions). Put it last in a screen whose parent is a Box (a
 * NavHost destination), so it covers the page. A tap on the dimmed page or Back calls [onDismiss].
 * [followKeyboard] false: the sheet stays on the bottom edge while a closing keyboard slides away behind it (a step
 * with its own keypad), instead of dropping with the keyboard and then growing back up.
 */
@Composable
fun KOverlaySheet(onDismiss: () -> Unit, animateIn: Boolean = false, followKeyboard: Boolean = true,
                  content: @Composable ColumnScope.() -> Unit) {
    // Not animated by default: it shows with the page (which fades in), so + gives page, questions and keyboard at once.
    val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.MutableTransitionState(!animateIn) }.apply { targetState = true }
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedVisibility(shown, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClickLabel = t("Close"), onClick = onDismiss))
        }
        // imePadding outside the sheet: it moves up with the keyboard frame by frame; inside, the navigation bar
        // padding is what is left once the keyboard has taken its share.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(if (followKeyboard) Modifier.imePadding() else Modifier)) {
            androidx.compose.animation.AnimatedVisibility(shown,
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 4 } +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120))) {
                androidx.compose.material3.Surface(Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 8.dp) {
                    // No navigation-bar padding here: the content ends with a KBarButton (which runs under the
                    // gesture bar) or pads itself.
                    Column(content = content)
                }
            }
        }
    }
}
