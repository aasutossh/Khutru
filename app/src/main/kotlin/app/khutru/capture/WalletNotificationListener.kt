package app.khutru.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.khutru.KhutruApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Reads payment notifications from wallet apps (eSewa, Khalti) once the user grants notification access. Only
 * packages allowlisted in the SMS patterns are looked at; everything else is ignored without being read further.
 * Parsed payments go to the review inbox like bank SMS, never straight into the books.
 */
class WalletNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in WALLET_PACKAGES || !trustedInstall(sbn.packageName)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return
        val container = (applicationContext as KhutruApp).container
        container.appScope.launch {
            if (!container.settings.features.first()[app.khutru.settings.Feature.SMS]) return@launch
            app.khutru.ui.i18n.Lang.nepali = container.settings.display.first().nepaliLanguage
            val added = container.capture.ingestNotification(sbn.packageName, title, text, sbn.postTime)
            if (added != null) CaptureNotifier.notify(applicationContext, added.first, added.second, container.capture.waitingCount())
        }
    }

    /**
     * A look-alike app could only reuse a wallet's package name if sideloaded while the real app is absent, so the
     * posting app must come from the Play Store (or be preinstalled). Captured items are still only suggestions.
     */
    private fun trustedInstall(pkg: String): Boolean = runCatching {
        val pm = packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        if (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) return true
        val installer = if (android.os.Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        installer == "com.android.vending"
    }.getOrDefault(false)

    companion object {
        /** Verified package names only (eSewa, Khalti; IME Pay merged into Khalti). The parser re-checks against its patterns. */
        val WALLET_PACKAGES = setOf("com.f1soft.esewa", "com.khalti")
    }
}
