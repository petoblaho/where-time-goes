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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sk.usagesync.pause.PauseService
import sk.usagesync.summary.SummaryWorker
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.data.HistoryPreferences
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Copies Android's short-lived usage events into the local database. No network: the app
 * doesn't even hold the INTERNET permission in this mode.
 *
 * Battery: no alarm or wakelock, and no service of its own. WorkManager runs this about every 6 h, batched
 * with other system work and skipped while the battery is low. One run reads the local
 * event log for a few days (a few hundred ms of CPU).
 */
class CollectWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        try {
            collectNow(applicationContext)
            // Android may have stopped the pause service since the app was last open.
            PauseService.sync(applicationContext)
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

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CollectWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            // KEEP: re-opening the app doesn't reset the schedule.
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /**
         * Collects every day of the last [HistorySettings.COLLECT_BACK_DAYS] that isn't stored as complete yet:
         * on first run that backfills what Android still has, later it's usually just today
         * and yesterday. Runs one collection at a time, on the IO dispatcher (binder calls,
         * Keystore, disk). Returns the days written.
         */
        suspend fun collectNow(context: Context): Int = withContext(Dispatchers.IO) { collectLocked(context) }

        private suspend fun collectLocked(context: Context): Int = lock.withLock {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            // Before the access check: the limit also holds when nothing can be collected.
            val preferences = HistoryPreferences(context)
            val history = preferences.load()
            if (history != HistorySettings()) {
                UsageStore.get(context).prune(history, preferences.pruneDay(today))
            }
            if (!UsageCollector.hasUsageAccess(context)) return 0
            val store = UsageStore.get(context)
            val done = store.completeDays()
            val days = (0..HistorySettings.COLLECT_BACK_DAYS).map { today.minusDays(it) }.filter { it !in done }

            val now = System.currentTimeMillis()
            var written = 0
            UsageCollector.collect(context, days).forEach { (day, collected) ->
                val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val complete = now >= dayEnd && !collected.cut
                val apps = if (history.keepHours) collected.apps else collected.apps.map { it.copy(hours = emptyList()) }
                val habits = collected.habits?.let { if (history.keepHours) it else it.withoutTimesOfDay() }
                if (store.saveDay(day, apps, complete, collectedAt = now, habits = habits, sessions = if (habits != null) collected.sessions else emptyList(), lookedBack = collected.lookedBack)) written++
            }
            store.deleteFalseZeroDays()
            SummaryWorker.enqueue(context)
            written
        }

        /**
         * Saves what history to keep and deletes the rest. Waits for a running collection, so
         * that one can't store anything by the old settings afterwards. The settings are saved
         * first: if deleting fails, the next collection does it. The user has confirmed it, so
         * leaving the screen doesn't cancel it.
         */
        suspend fun changeHistory(context: Context, settings: HistorySettings): Unit =
            withContext(NonCancellable + Dispatchers.IO) {
                lock.withLock {
                    val today = LocalDate.now()
                    val preferences = HistoryPreferences(context)
                    preferences.save(settings)
                    preferences.startPruning(today)
                    UsageStore.get(context).prune(settings, today)
                    // What was deleted here must not stay in the summary file either.
                    SummaryWorker.enqueue(context)
                }
            }

        /**
         * Deletes the stored days before [day], once; the history settings stay. Like
         * [changeHistory], it waits for a running collection and isn't cancelled halfway.
         */
        suspend fun deleteBefore(context: Context, day: LocalDate): Unit =
            withContext(NonCancellable + Dispatchers.IO) {
                lock.withLock {
                    require(day <= HistorySettings.latestCutoff(LocalDate.now())) { "$day would be collected again" }
                    UsageStore.get(context).deleteBefore(day)
                }
            }

        private val lock = Mutex()
    }
}
