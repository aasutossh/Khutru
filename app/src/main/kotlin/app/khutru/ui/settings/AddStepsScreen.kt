package app.khutru.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.KhutruApp
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.txn.AddStep
import app.khutru.ui.txn.AddSteps
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Quick add steps: which questions a new entry asks, one at a time, before the full form. Drag ⠿ to reorder, remove
 * with the red button, add from the list below. Saved as it changes.
 */
@Composable
fun AddStepsScreen(onBack: () -> Unit) {
    val c = (LocalContext.current.applicationContext as KhutruApp).container
    val saved by remember { c.settings.addSteps.map { AddSteps.parse(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val features = LocalFeatures.current
    val scope = rememberCoroutineScope()
    // Local copy: dragging updates it on every step without waiting for the saved setting to come back.
    var local by remember { mutableStateOf<AddSteps?>(null) }
    val cfg = local ?: saved ?: return
    fun set(a: AddSteps) { local = a; scope.launch { c.settings.setAddSteps(a.encode()) } }

    val listState = rememberLazyListState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = (from.key as? String)?.removePrefix("on-")?.let { k -> AddStep.entries.firstOrNull { it.name == k } }
        val b = (to.key as? String)?.takeIf { it.startsWith("on-") }?.removePrefix("on-")?.let { k -> AddStep.entries.firstOrNull { it.name == k } }
        val now = local ?: saved
        if (a != null && b != null && now != null) set(now.moveTo(a, b))
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
    }

    KPage(title = "Quick add steps", onBack = onBack, listState = listState,
        subtitle = "Add entries faster: a new entry asks one thing at a time. Close the steps at any time to see the whole form.") {
        item(key = "switches") {
            KCard {
                KToggleRow("Ask step by step", cfg.enabled, { set(cfg.copy(enabled = it)) },
                    subtitle = if (cfg.enabled) "New entries ask: " + cfg.summary().ifEmpty { "nothing (add a step below)" }
                        else "Off: + opens the whole form")
                if (cfg.enabled) {
                    KDivider()
                    KToggleRow("Add immediately", cfg.addImmediately, { set(cfg.copy(addImmediately = it)) },
                        subtitle = if (cfg.addImmediately) "The entry is saved after the last step"
                            else "After the last step, the whole form opens to check and Save")
                }
            }
        }
        if (!cfg.enabled) return@KPage
        item(key = "on-label") { KSectionLabel("Steps, in order") }
        if (cfg.steps.isEmpty()) item(key = "none") {
            Text("No steps: + opens the whole form. Add a step below.", Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(cfg.steps, key = { "on-" + it.name }) { step ->
            ReorderableItem(reorder, key = "on-" + step.name) { dragging ->
                val i = cfg.steps.indexOf(step)
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), shape = MaterialTheme.shapes.medium,
                    shadowElevation = if (dragging) 8.dp else 0.dp,
                    color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Row(with(this@ReorderableItem) { Modifier.longPressDraggableHandle() }.fillMaxWidth().heightIn(min = 60.dp)
                        .padding(start = 4.dp, end = 4.dp)
                        .semantics {
                            // TalkBack cannot drag: offer the same moves as actions.
                            customActions = listOfNotNull(
                                if (i > 0) CustomAccessibilityAction("Move up") { set(cfg.move(step, -1)); true } else null,
                                if (i < cfg.steps.size - 1) CustomAccessibilityAction("Move down") { set(cfg.move(step, 1)); true } else null,
                            )
                        },
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {}, modifier = with(this@ReorderableItem) { Modifier.draggableHandle() }) {
                            Icon(Icons.Filled.DragIndicator, "Drag to reorder ${step.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("${i + 1}. ${step.title}", style = MaterialTheme.typography.bodyLarge)
                            Text(step.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { set(cfg.toggle(step)) }) {
                            Icon(Icons.Filled.RemoveCircleOutline, "Remove ${step.title}", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        // "Spent by" is offered only while that feature is on.
        val more = cfg.available.filter { it != AddStep.SPENT_BY || features[Feature.SPENT_BY] }
        if (more.isNotEmpty()) {
            item(key = "more-label") { KSectionLabel("More steps you can add") }
            item(key = "more") {
                KCard {
                    more.forEachIndexed { i, step ->
                        if (i > 0) KDivider()
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(step.title, style = MaterialTheme.typography.bodyLarge)
                                Text(step.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            FilledTonalButton(onClick = { set(cfg.toggle(step)) }) {
                                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text("Add")
                            }
                        }
                    }
                }
            }
        }
        item(key = "reset") {
            TextButton(onClick = { set(AddSteps.DEFAULT) }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { Text("Reset to Title › Category › Amount") }
        }
    }
}
