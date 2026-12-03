package app.khutru.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import app.khutru.KhutruApp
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
            try {
                for ((sender, parts) in grouped) {
                    if (sender.isBlank()) continue
                    val body = parts.joinToString("") { it.messageBody.orEmpty() }
                    container.capture.ingestSms(sender, body, parts.first().timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis())
                }
            } finally {
                pending.finish()
            }
        }
    }
}
