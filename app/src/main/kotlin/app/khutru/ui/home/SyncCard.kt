package app.khutru.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.KhutruApp
import app.khutru.ui.components.KCard
import app.khutru.ui.components.LocalRefresh
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount
import kotlinx.coroutines.launch

/** On Home when a sync has something to do: changes from the family to fetch, or this phone's to send. */
@Composable
fun SyncCard() {
    val refresh = LocalRefresh.current ?: return
    val context = LocalContext.current
    val sync = remember { (context.applicationContext as KhutruApp).container.sync }
    val p by sync.pending.collectAsStateWithLifecycle()
    if (!p.any) return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    KCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Sync, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(if (p.toReceive) t("New changes from your family") else tCount(p.toSend, "{0} change to send", "{0} changes to send"),
                    fontWeight = FontWeight.SemiBold)
                Text(if (p.toReceive && p.toSend > 0) tCount(p.toSend, "And {0} change to send. Or pull down.", "And {0} changes to send. Or pull down.")
                    else t("Sync now, or pull down on any tab."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(onClick = { if (!busy) scope.launch { busy = true; try { refresh() } finally { busy = false } } },
            enabled = !busy, modifier = Modifier.padding(top = 4.dp)) { Text(if (busy) t("Syncing…") else t("Sync now")) }
    }
}
