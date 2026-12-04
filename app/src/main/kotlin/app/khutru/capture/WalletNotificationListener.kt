package app.khutru.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.khutru.KhutruApp
import kotlinx.coroutines.launch

/**
 * Reads payment notifications from wallet apps (eSewa, Khalti) once the user grants notification access. Only
 * packages allowlisted in the SMS patterns are looked at; everything else is ignored without being read further.
 * Parsed payments go to the review inbox like bank SMS, never straight into the books.
 */
class WalletNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in WALLET_PACKAGES) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return
        val container = (applicationContext as KhutruApp).container
        container.appScope.launch {
            val added = container.capture.ingestNotification(sbn.packageName, title, text, sbn.postTime)
            if (added != null) CaptureNotifier.notify(applicationContext, added.first, added.second, container.capture.waitingCount())
        }
    }

    companion object {
        /** Exact package names (Khalti and IME Pay are one wallet now). The parser re-checks against its patterns. */
        val WALLET_PACKAGES = setOf("com.f1soft.esewa", "com.khalti", "com.f1soft.imepay", "com.imepay")
    }
}
