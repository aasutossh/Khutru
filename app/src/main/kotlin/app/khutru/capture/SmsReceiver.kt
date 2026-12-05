package app.khutru.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import app.khutru.KhutruApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Receives incoming SMS (RECEIVE_SMS). Multi-part messages arrive as several PDUs from the same sender
 * and are joined before parsing. Work runs in the app scope while goAsync keeps the receiver alive.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val grouped = messages.filterNotNull().groupBy { it.originatingAddress.orEmpty() }
        if (grouped.isEmpty()) return
        val container = (context.applicationContext as KhutruApp).container
        val pending = goAsync()
        container.appScope.launch {
            // Switched off in More → Features: bank SMS are not read at all.
            if (!container.settings.features.first()[app.khutru.settings.Feature.SMS]) return@launch
            // The app may have started just for this message: the notification follows the app's language.
            app.khutru.ui.i18n.Lang.nepali = container.settings.display.first().nepaliLanguage
            // Read before parsing: the app may have just started for this message.
            app.khutru.core.sms.RemarkHints.disabled = container.settings.builtinHintsOff.first()
            try {
                for ((sender, parts) in grouped) {
                    if (sender.isBlank()) continue
                    val body = parts.joinToString("") { it.messageBody.orEmpty() }
                    val added = container.capture.ingest(sender, body, parts.first().timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis())
                    if (added == null) continue
                    // An EMI for a loan set to "Add EMI automatically" is recorded at once; anything else waits for review.
                    val emi = runCatching { app.khutru.data.EmiAutoRecorder.tryRecord(container, added.first, added.second, sender, body) }.getOrNull()
                    if (emi != null) CaptureNotifier.emiRecorded(context, emi.first.loan.id, emi.first.loan.counterparty, emi.second)
                    else CaptureNotifier.notify(context, added.first, added.second, container.capture.waitingCount())
                }
            } finally {
                pending.finish()
            }
        }
    }
}
