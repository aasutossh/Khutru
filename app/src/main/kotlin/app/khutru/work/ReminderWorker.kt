package app.khutru.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.khutru.KhutruApp
import app.khutru.R
import app.khutru.capture.CaptureNotifier
import app.khutru.settings.REMINDER_OFF
import app.khutru.ui.Routes
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * The daily reminder (like Cashew's): at the chosen time, "Did you add today's spending?" when nothing was added
 * today. Tapping it opens a new entry. Each run books the next day's, so the time stays put.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as KhutruApp).container
        val minute = c.settings.reminderMinute.first()
        if (minute == REMINDER_OFF) return Result.success()
        val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // A late run (Doze) right after midnight would ask about a day that has barely begun: only ask within 3 hours.
        val late = System.currentTimeMillis() - todayAt(minute) > 3 * 3_600_000L
        if (!late && !c.db.txns().addedSince(midnight)) {
            app.khutru.ui.i18n.Lang.nepali = c.settings.display.first().nepaliLanguage
            notify(applicationContext)
        }
        schedule(applicationContext, minute, replace = true)
        return Result.success()
    }

    companion object {
        private const val WORK = "khutru-reminder"
        private const val CHANNEL = "reminder"
        private const val ID = 1002

        private fun todayAt(minute: Int): Long =
            LocalDate.now().atStartOfDay(ZoneId.systemDefault()).plusMinutes(minute.toLong()).toInstant().toEpochMilli()

        /** Milliseconds until the next [minute] of the day (tomorrow's if today's has passed). */
        internal fun delayUntil(minute: Int, now: LocalDateTime = LocalDateTime.now()): Long {
            var at = now.toLocalDate().atStartOfDay().plusMinutes(minute.toLong())
            if (!at.isAfter(now.plusSeconds(30))) at = at.plusDays(1)
            return java.time.Duration.between(now, at).toMillis()
        }

        /** Books the next reminder; [replace] moves one already booked (after the time changes). Off cancels it. */
        fun schedule(context: Context, minute: Int, replace: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (minute == REMINDER_OFF) { wm.cancelUniqueWork(WORK); return }
            wm.enqueueUniqueWork(
                WORK, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delayUntil(minute), TimeUnit.MILLISECONDS).build(),
            )
        }

        fun notify(context: Context) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, t("Daily reminder"), NotificationManager.IMPORTANCE_DEFAULT))
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_khutru)
                .setContentTitle(t("Did you add today's spending?"))
                .setContentText(t("Tap to add an entry. It takes a few seconds."))
                .setContentIntent(CaptureNotifier.openIntent(context, Routes.editTxn(), ID))
                .setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(context).notify(ID, n) } catch (e: SecurityException) { /* permission revoked */ }
        }
    }
}
