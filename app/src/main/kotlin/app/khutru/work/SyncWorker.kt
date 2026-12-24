package app.khutru.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.khutru.KhutruApp
import app.khutru.sync.SyncException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Syncs with the user's Supabase project every hour on a network, and soon after local changes. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as KhutruApp).container.sync
        if (!sync.state.first().signedIn) return Result.success()
        return try {
            sync.syncNow()
            // What arrived may hold a second person for this user (e.g. after joining a family): keep one "Me".
            runCatching { (applicationContext as KhutruApp).container.people.ensureMe() }
            Result.success()
        } catch (e: SyncException) {
            // Auth and permission errors need the user; network/server errors are retried.
            if (e.status in 400..499) Result.failure() else Result.retry()
        } catch (e: java.io.IOException) {
            Result.retry()
        }
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "khutru-sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(online).build(),
            )
        }

        /** A sync shortly after a change; repeated calls within the delay collapse into one. */
        fun soon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "khutru-sync-soon", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setInitialDelay(30, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
            )
        }
    }
}
