package app.khutru.capture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.khutru.MainActivity
import app.khutru.R
import app.khutru.core.money.Currencies
import app.khutru.core.money.toMajorUnits
import app.khutru.core.sms.Direction
import app.khutru.core.sms.ParsedTxn

/** "New bank SMS" notification that opens the inbox. Lock screen shows only a generic line, never the amount. */
object CaptureNotifier {
    private const val CHANNEL = "sms"
    const val EXTRA_OPEN = "app.khutru.OPEN_ROUTE"

    fun openIntent(context: Context, route: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context, requestCode,
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notify(context: Context, id: String, p: ParsedTxn, waiting: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Bank SMS to review", NotificationManager.IMPORTANCE_DEFAULT))
        val amount = "Rs " + p.amountMinor.toMajorUnits(Currencies.NPR).stripTrailingZeros().toPlainString()
        val what = (if (p.direction == Direction.DEBIT) "$amount out" else "$amount in") +
            (p.merchant?.let { " · $it" } ?: p.hint?.counterparty?.let { " · $it" } ?: "")
        val publicVersion = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_khutru)
            .setContentTitle("New bank SMS to review").build()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_khutru)
            .setContentTitle("${p.institution}: $what")
            .setContentText(if (waiting > 1) "Tap to review · $waiting waiting" else "Tap to review and save")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(openIntent(context, "inbox", 2001)).setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        // One notification for the inbox, updated as items arrive.
        try { NotificationManagerCompat.from(context).notify(2001, n) } catch (_: SecurityException) { }
    }
}
