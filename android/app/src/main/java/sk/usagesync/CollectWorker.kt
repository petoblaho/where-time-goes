package sk.usagesync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Copies Android's short-lived usage events into the local database. No network: the app
 * doesn't even hold the INTERNET permission in this mode.
 *
 * Battery: no service, alarm or wakelock. WorkManager runs this about every 6 h, batched
 * with other system work and skipped while the battery is low. One run reads the local
 * event log for a few days (a few hundred ms of CPU).
 */
class CollectWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        try {
            collectNow(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e // WorkManager stopped us (constraints, quota): not a failure.
        } catch (e: DatabaseKeyException) {
            Log.e(TAG, "Database key unavailable; not retrying", e)
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "Collection failed", e)
            Result.retry()
        }

    companion object {
        private const val TAG = "UsageSync"
        private const val PERIODIC_NAME = "usage-collect"

        /** How far back to look for days that are missing or incomplete. */
        private const val BACKFILL_DAYS = 9L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CollectWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            // KEEP: re-opening the app doesn't reset the schedule.
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /**
         * Collects every day of the last [BACKFILL_DAYS] that isn't stored as complete yet:
         * on first run that backfills what Android still has, later it's usually just today
         * and yesterday. Runs one collection at a time, on the IO dispatcher (binder calls,
         * Keystore, disk). Returns the days written.
         */
        suspend fun collectNow(context: Context): Int = withContext(Dispatchers.IO) { collectLocked(context) }

        private suspend fun collectLocked(context: Context): Int = lock.withLock {
            if (!UsageCollector.hasUsageAccess(context)) return 0
            val store = UsageStore.get(context)
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val done = store.completeDays()
            val days = (0..BACKFILL_DAYS).map { today.minusDays(it) }.filter { it !in done }

            val now = System.currentTimeMillis()
            var written = 0
            UsageCollector.collect(context, days).forEach { (day, collected) ->
                val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val complete = now >= dayEnd && !collected.cut
                if (store.saveDay(day, collected.apps, complete, collectedAt = now)) written++
            }
            store.deleteFalseZeroDays()
            written
        }

        private val lock = Mutex()
    }
}
