package app.khutru.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.BuildConfig
import app.khutru.KhutruApp
import app.khutru.data.AppRelease
import app.khutru.data.UpdateState
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KPage
import app.khutru.ui.i18n.t
import kotlinx.coroutines.launch

/** Android lets Khutru install its update only once "Install unknown apps" is allowed for it. */
private fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

private fun openInstallSetting(context: Context) {
    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
}

/** Starts the update, in the app's scope so leaving the page doesn't stop it. */
private fun startUpdate(context: Context, rel: AppRelease) {
    val c = (context.applicationContext as KhutruApp).container
    c.appScope.launch { c.updater.install(rel) }
}

private fun mb(bytes: Long) = "%.1f MB".format(java.util.Locale.ENGLISH, bytes / 1_048_576.0)

/** On Home: a newer Khutru is ready, with one button to install it. Nothing when there is none. */
@Composable
fun UpdateCard(onOpen: () -> Unit) {
    val context = LocalContext.current
    val updater = remember { (context.applicationContext as KhutruApp).container.updater }
    if (!updater.enabled) return
    val s by updater.state.collectAsStateWithLifecycle()
    val rel = when (val st = s) {
        is UpdateState.Available -> st.release
        is UpdateState.Downloading -> st.release
        is UpdateState.Installing -> st.release
        is UpdateState.Failed -> st.release
        else -> null
    } ?: return
    // A tinted banner: the title with a small icon on one line, what's new as full-width bullet lines under it, and
    // the Update button at the bottom right (opposite "And N more"), so the text uses the whole card.
    val fg = MaterialTheme.colorScheme.onPrimaryContainer
    val st = s
    val notes = rel.notes.lines().map { it.trim().removePrefix("-").removePrefix("*").trim() }.filter { it.isNotEmpty() }
    androidx.compose.material3.Surface(
        onClick = onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, contentColor = fg,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.SystemUpdate, null, Modifier.size(20.dp))
                Text(t("Update available"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (st is UpdateState.Available && notes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    notes.take(3).forEach { n ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = MaterialTheme.typography.bodyMedium)
                            Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            } else Text(statusLine(st), style = MaterialTheme.typography.bodyMedium)
            if (st is UpdateState.Downloading) LinearProgressIndicator(
                progress = { if (rel.size > 0) (st.done.toFloat() / rel.size).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth())
            else if (st is UpdateState.Available || st is UpdateState.Failed) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (st is UpdateState.Available && notes.size > 3) t("And {0} more", notes.size - 3) else "",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.75f))
                Button(onClick = { if (canInstall(context)) startUpdate(context, rel) else onOpen() }) { Text(t("Update")) }
            }
        }
    }
}

@Composable
private fun statusLine(s: UpdateState): String = when (s) {
    is UpdateState.Downloading -> if (s.release.size > 0) t("Downloading: {0} of {1}", mb(s.done), mb(s.release.size)) else t("Downloading…")
    is UpdateState.Installing -> t("Installing…")
    is UpdateState.Failed -> t(s.message)
    else -> t("Your entries stay as they are.")
}

/** More → App updates: this version, a check, and the update with its notes when there is one. */
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = remember { (context.applicationContext as KhutruApp).container }
    val updater = c.updater
    val s by updater.state.collectAsStateWithLifecycle()
    // Re-read on return from Android's settings, where "Install unknown apps" is switched on.
    var allowed by remember { mutableStateOf(canInstall(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = canInstall(context) }
    val st = s
    val rel = when (st) {
        is UpdateState.Available -> st.release
        is UpdateState.Downloading -> st.release
        is UpdateState.Installing -> st.release
        is UpdateState.Failed -> st.release
        else -> null
    }
    val busy = st is UpdateState.Downloading || st is UpdateState.Installing || st is UpdateState.Checking
    KPage(
        title = t("App updates"), onBack = onBack,
        bottomBar = {
            if (!updater.enabled) Unit
            else if (rel != null && !allowed) KBottomAction(t("Allow installs from Khutru"), onClick = { openInstallSetting(context) })
            else if (rel != null) KBottomAction(t("Update to {0}", rel.version), enabled = !busy, onClick = { startUpdate(context, rel) })
            else KBottomAction(t("Check for updates"), enabled = !busy, onClick = { c.appScope.launch { updater.check(force = true) } })
        },
    ) {
        item(key = "version") {
            KCard {
                KCardTitle(t("This phone has Khutru {0}", BuildConfig.VERSION_NAME))
                Text(
                    if (updater.enabled) t("Khutru looks for a newer version a few times a day and shows it on Home. Updating keeps all your entries.")
                    else t("This build doesn't update itself."),
                    style = MaterialTheme.typography.bodyMedium)
                when (st) {
                    is UpdateState.Checking -> Text(t("Checking…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is UpdateState.UpToDate -> Text(t("You have the latest version."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    is UpdateState.Failed -> if (st.release == null) Text(t(st.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> Unit
                }
            }
        }
        if (rel != null) item(key = "release") {
            KCard {
                KCardTitle(t("Khutru {0} is ready", rel.version), if (rel.size > 0) mb(rel.size) else null)
                if (rel.notes.isNotBlank()) Text(rel.notes, style = MaterialTheme.typography.bodyMedium)
                if (st is UpdateState.Downloading) LinearProgressIndicator(
                    progress = { if (rel.size > 0) (st.done.toFloat() / rel.size).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (busy || st is UpdateState.Failed) Text(statusLine(st), style = MaterialTheme.typography.bodySmall,
                    color = if (st is UpdateState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (!allowed) Text(t("Android asks once: allow Khutru to install apps, so it can install its own updates. Then come back here."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
