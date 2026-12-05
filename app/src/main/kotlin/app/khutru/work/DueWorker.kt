package app.khutru.work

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
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.khutru.KhutruApp
import app.khutru.MainActivity
import app.khutru.R
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Twice a day: create DUE entries for recurring rules and remind the user. Never posts anything. */
class DueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as KhutruApp).container
        val created = c.recurring.generateDue()
        val due = c.txns.due.first()
        val today = System.currentTimeMillis()
        val overdueOrToday = due.count { it.txn.date <= today + 12 * 3_600_000L }
        app.khutru.ui.i18n.Lang.nepali = c.settings.display.first().nepaliLanguage
        if (created > 0 || overdueOrToday > 0) notifyDue(applicationContext, overdueOrToday, due.size)
        return Result.success()
    }

    companion object {
        private const val WORK = "khutru-due"
        const val CHANNEL = "due"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DueWorker>(12, TimeUnit.HOURS).build(),
            )
        }

        fun notifyDue(context: Context, dueNow: Int, total: Int) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, app.khutru.ui.i18n.t("Due payments"), NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val title = if (dueNow > 0) app.khutru.ui.i18n.tCount(dueNow, "{0} payment due", "{0} payments due") else app.khutru.ui.i18n.t("Upcoming payments")
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_khutru)
                .setContentTitle(title)
                .setContentText(app.khutru.ui.i18n.t("Open Khutru to post or skip ({0} waiting).", total))
                .setContentIntent(open).setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(context).notify(1001, n) } catch (e: SecurityException) { /* permission revoked */ }
        }
    }
}
