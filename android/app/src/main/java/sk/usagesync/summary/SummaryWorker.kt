package sk.usagesync.summary

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Writes the summary file after a collection. It waits until the phone is online, because some
 * storage apps can't open their files otherwise; this app itself never connects. Its own work, so
 * that a storage app with a problem can't fail or repeat the collection.
 */
class SummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        try {
            SummaryFile(applicationContext).update()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.w(TAG, "No access to the summary file any more", e)
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't write the summary file", e)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure() // the next collection tries again
        }

    companion object {
        private const val TAG = "UsageSync"
        private const val NAME = "summary-file"
        private const val MAX_RETRIES = 3

        /** Does nothing unless a file is picked. */
        fun enqueue(context: Context) {
            if (!SummaryFile(context).state().on) return
            val request = OneTimeWorkRequestBuilder<SummaryWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                .build()
            // KEEP: one that still waits reads the numbers when it runs, and one that is writing
            // looks for newer ones before it ends (SummaryFile.update).
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
