package app.khutru.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.KhutruApp
import app.khutru.settings.DEFAULT_REMINDER
import app.khutru.settings.REMINDER_OFF
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.i18n.t
import app.khutru.work.ReminderWorker
import kotlinx.coroutines.launch

/** "8:00 PM" for a minute of the day. */
internal fun reminderTime(minute: Int): String =
    java.time.LocalTime.of(minute / 60, minute % 60).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))

/** Notifications: the daily reminder to add the day's spending, and when it comes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = (context.applicationContext as KhutruApp).container.settings
    val minute by settings.reminderMinute.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    fun save(m: Int) = scope.launch {
        settings.setReminderMinute(m)
        ReminderWorker.schedule(context, m, replace = true)
    }
    // Android 13+ asks before an app may notify; the switch stays on either way, so granting later just works.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    KPage(title = t("Notifications"), onBack = onBack) {
        val m = minute ?: return@KPage
        val on = m != REMINDER_OFF
        item(key = "reminder") {
            KCard {
                KToggleRow(t("Daily reminder"), on, { want ->
                    if (want) askIfNeeded()
                    save(if (want) DEFAULT_REMINDER else REMINDER_OFF)
                }, subtitle = t("\"Did you add today's spending?\" Only on days with nothing added."))
                if (on) {
                    KDivider()
                    KNavRow(t("Time"), icon = Icons.Filled.Schedule, value = reminderTime(m)) { picking = true }
                }
            }
        }
        item(key = "note") {
            Text(t("Tapping the reminder opens a new entry."), Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val m = minute
    if (picking && m != null && m != REMINDER_OFF) {
        val state = rememberTimePickerState(m / 60, m % 60, is24Hour = false)
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { save(state.hour * 60 + state.minute); picking = false }) { Text(t("OK")) } },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(t("Cancel")) } },
            text = { TimePicker(state) },
        )
    }
}
