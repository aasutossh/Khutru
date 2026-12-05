package app.khutru.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.KhutruApp
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KSheetOption
import app.khutru.ui.components.KSheetOptions
import app.khutru.ui.i18n.t
import app.khutru.ui.txn.AddStep
import app.khutru.ui.txn.AddSteps
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Adding an entry: what tapping + does, in plain choices. One question at a time (which questions, in what order,
 * and what happens after the last), or the full form. Saved as it changes.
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

    KPage(title = t("Adding an entry"), onBack = onBack, listState = listState) {
        item(key = "mode-label") { KSectionLabel(t("When you tap +")) }
        item(key = "mode") {
            KCard {
                KSheetOptions {
                    KSheetOption(t("One question at a time"), cfg.enabled, { set(cfg.copy(enabled = true)) }, Icons.Filled.QuestionAnswer,
                        detail = null)
                    KSheetOption(t("The full form"), !cfg.enabled, { set(cfg.copy(enabled = false)) }, Icons.AutoMirrored.Filled.Article)
                }
                Text(if (cfg.enabled) t("It asks {0}.", cfg.steps.joinToString(t(", then ")) { t(it.title).lowercase() }.ifEmpty { t("nothing yet: tick a question below") })
                    else t("Everything on one page, to fill in and Save."),
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!cfg.enabled) return@KPage

        // One list of every question: ticked ones on top in the order they are asked (drag ⠿ to change it), the rest
        // below to tick. "Spent by" is offered only while that feature is on.
        item(key = "q-label") { KSectionLabel(t("Questions, in order")) }
        items(cfg.steps, key = { "on-" + it.name }) { step ->
            ReorderableItem(reorder, key = "on-" + step.name) { dragging ->
                val i = cfg.steps.indexOf(step)
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), shape = MaterialTheme.shapes.medium,
                    shadowElevation = if (dragging) 8.dp else 0.dp,
                    color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Row(with(this@ReorderableItem) { Modifier.longPressDraggableHandle() }.fillMaxWidth().heightIn(min = 60.dp)
                        .clickable(role = Role.Checkbox) { set(cfg.toggle(step)) }
                        .semantics {
                            // TalkBack cannot drag: offer the same moves as actions.
                            customActions = listOfNotNull(
                                if (i > 0) CustomAccessibilityAction(t("Move up")) { set(cfg.move(step, -1)); true } else null,
                                if (i < cfg.steps.size - 1) CustomAccessibilityAction(t("Move down")) { set(cfg.move(step, 1)); true } else null,
                            )
                        },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(true, { set(cfg.toggle(step)) })
                        StepText("${i + 1}. ${t(step.title)}", t(step.description), Modifier.weight(1f))
                        IconButton(onClick = {}, modifier = with(this@ReorderableItem) { Modifier.draggableHandle() }) {
                            Icon(Icons.Filled.DragIndicator, t("Drag to reorder {0}", t(step.title)), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        val more = cfg.available.filter { it != AddStep.SPENT_BY || features[Feature.SPENT_BY] }
        items(more, key = { "off-" + it.name }) { step ->
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Checkbox) { set(cfg.toggle(step)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(false, { set(cfg.toggle(step)) })
                    StepText(t(step.title), t(step.description), Modifier.weight(1f).padding(end = 16.dp))
                }
            }
        }

        item(key = "after-label") { KSectionLabel(t("After the last question")) }
        item(key = "after") {
            KCard {
                KSheetOptions {
                    KSheetOption(t("Save it"), cfg.addImmediately, { set(cfg.copy(addImmediately = true)) }, Icons.Filled.Save)
                    KSheetOption(t("Show the form to check first"), !cfg.addImmediately, { set(cfg.copy(addImmediately = false)) }, Icons.Filled.FactCheck)
                }
            }
        }
        if (cfg != AddSteps.DEFAULT) item(key = "reset") {
            TextButton(onClick = { set(AddSteps.DEFAULT) }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) {
                Icon(Icons.Filled.EditNote, null); Text("  " + t("Back to title, category, amount"))
            }
        }
    }
}

@Composable
private fun StepText(title: String, detail: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
