package app.khutru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * The app's modals, one look everywhere (Cashew style): a bottom sheet with no drag handle, a headline title, the
 * content, and wide buttons at the bottom. Tapping outside or Back closes it.
 *  - KSheet: forms, choices, inputs. One wide primary button (or none, when picking a row is the action).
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, dragHandle = null) {
        // The content scrolls; the button stays in view under it.
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle(title)
                content()
            }
            if (primaryLabel != null) Button(onClick = onPrimary, enabled = primaryEnabled,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 52.dp)) {
                Text(primaryLabel, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KConfirmSheet(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    body: String? = null,
    destructive: Boolean = true,
    dismissLabel: String = "Cancel",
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
fun KSheetOption(label: String, selected: Boolean, onClick: () -> Unit, icon: ImageVector? = null, detail: String? = null) {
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
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (selected) fg else cs.onSurfaceVariant) }
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = fg)
        }
    }
}

@Composable
private fun SheetTitle(title: String) = Text(title, Modifier.padding(start = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
