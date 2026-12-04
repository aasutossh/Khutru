package app.khutru.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A guided setup, one step per page: a slim progress bar with "Step 2 of 4 · Title", one sentence on why the step
 * matters ([why]), the step's [content] (1–3 inputs), and a pinned bar with a quiet Back and a big Next (Finish on the
 * last step). [onSkip] adds a quiet "Skip" for optional steps. System back goes to the previous step after the first.
 *
 * Built on [KPage], so the keyboard is handled there: do not add imePadding to the content.
 */
@Composable
fun KStepper(
    title: String,
    steps: List<String>,
    current: Int,
    why: String,
    onNext: () -> Unit,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    nextEnabled: Boolean = true,
    nextLabel: String = if (current == steps.lastIndex) "Finish" else "Next",
    onSkip: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    // System back steps back once there is a step to go back to; on the first step it leaves like the arrow.
    androidx.activity.compose.BackHandler(enabled = current > 0 && onBack != null) { onBack?.invoke() }
    KPage(
        title = title, onBack = onClose, actions = actions,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    onBack?.let { TextButton(onClick = it, Modifier.heightIn(min = 52.dp)) { Text("Back") } }
                    onSkip?.let { TextButton(onClick = it, Modifier.heightIn(min = 52.dp)) { Text("Skip") } }
                    Button(onClick = onNext, enabled = nextEnabled, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text(nextLabel, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
    ) {
        item(key = "k-step") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                LinearProgressIndicator(progress = { (current + 1f) / steps.size.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(4.dp))
                Text("Step ${current + 1} of ${steps.size} · ${steps.getOrElse(current) { "" }}",
                    Modifier.padding(top = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(why, Modifier.padding(top = 2.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        content()
    }
}
