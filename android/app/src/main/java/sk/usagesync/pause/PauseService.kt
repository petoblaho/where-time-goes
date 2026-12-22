package sk.usagesync.pause

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sk.usagesync.MainActivity
import sk.usagesync.R
import sk.usagesync.core.data.PAUSE_CARD_CLASS
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseMoment
import sk.usagesync.core.data.PausePreferences
import sk.usagesync.core.data.PauseReason
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.PauseUsual
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import sk.usagesync.core.data.certainAt
import sk.usagesync.core.data.grownWait
import sk.usagesync.core.data.pauseUsual
import sk.usagesync.core.data.reasonAt
import sk.usagesync.ui.formatDuration
import sk.usagesync.ui.pauseForecastMs
import sk.usagesync.ui.pauseHeadline
import sk.usagesync.ui.pauseWaitWhy
import sk.usagesync.ui.plural
import sk.usagesync.ui.tr
import sk.usagesync.ui.spokenDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Shows the pause card when an app the person chose comes to the front. Runs only while at
 * least one app has a pause, "Appear on top" is granted and usage access is there; see [sync].
 *
 * Speed: the app must not be seen before the card. The usage log is the only way to learn of
 * an open without an accessibility service, and it tells only after the fact, so the new
 * events are read about four times a second, and where the card is certain without the app's
 * numbers ([certainAt], or a daily limit already reached today) the screen is shown first
 * and its sentence filled in after ([PauseCardText]). A wait that grows with the day's opens
 * ([grownWait]) needs those numbers too, so such a card counts the wait of the app's last
 * card today, and a wait that grew holds from the next card: a countdown never changes.
 *
 * Battery: that read is a small one, only while the screen is on; it sleeps while it is off.
 * The heavier work (today's numbers for one app) happens only when a chosen app is opened.
 * No wakelock: with the screen off the phone may sleep.
 */
class PauseService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Only the watching coroutine touches these.
    private val labels = HashMap<String, String>()

    /**
     * Per app, the grown wait of its last card, with the day and the chosen wait it holds for.
     * The opens of a day only go up, so a card that goes up before its numbers starts from it
     * and not from the chosen wait: the numbers may come after a short wait has ended.
     */
    private val grownToday = HashMap<String, Triple<LocalDate, Int, Int>>()

    /** The card last put up, to put it up again if the app it covers comes over it; see [watch]. */
    private var lastCard: Intent? = null
    private var lastCardPkg: String? = null
    private var lastCardId = 0L
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always, and first: a service started as a foreground one must become one.
        val foreground = try {
            showNotification(PausePreferences(this).rules().size)
            true
        } catch (e: IllegalStateException) {
            // Android restarted the service at a moment it may not come to the foreground.
            Log.w(TAG, "Pause service not in the foreground; waiting for the next start", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Pause service not allowed in the foreground", e)
            false
        }
        if (!foreground || !wanted(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (watching == null) watching = scope.launch { watch() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun showNotification(apps: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, tr("Pause before opening", "Pauza pred otvorením"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pause)
            .setContentTitle(tr("Pause is on for $apps ", "Pauza je zapnutá pre $apps ") + plural(apps, "app", "apps", "aplikáciu", "aplikácie", "aplikácií"))
            .setContentText(tr("Switch it off in Settings, under Pause before opening.", "Vypneš ju v Nastaveniach, v časti Pauza pred otvorením."))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun watch() {
        val usage = getSystemService(UsageStatsManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        val pauses = PausePreferences(this)
        val home = packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val front = FrontApp(home)
        val event = UsageEvents.Event()
        var from = System.currentTimeMillis()
        // The app in front that has a daily limit, and when to look at its time again.
        var limit: Pair<String, Long>? = null
        // The app in front whose card was already shown since it was opened.
        var answered: String? = null
        // Apps whose daily limit was reached, with the rule and day that holds for: until the
        // day or the rule changes, every open of them gets the card, with no numbers needed.
        val overLimit = HashMap<String, Pair<PauseRule, LocalDate>>()
        while (true) {
            if (!power.isInteractive) {
                delay(SCREEN_OFF_POLL_MS)
                continue
            }
            try {
                val rules = pauses.rules()
                if (!wanted(this)) {
                    stopSelf()
                    return
                }
                val now = System.currentTimeMillis()
                val frontBefore = front.pkg
                var opened: String? = null
                var covered = false
                val events = usage.queryEvents(from, now)
                while (events.hasNextEvent()) {
                    events.getNextEvent(event)
                    // The next read starts after the last event seen, so none is read twice.
                    from = maxOf(from, event.timeStamp + 1)
                    if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                    val pkg = event.packageName ?: continue
                    // Our own card over an app: that app is still the one in front.
                    if (event.className == PAUSE_CARD_CLASS) continue
                    // An app that starts through a splash screen brings its next screen up over
                    // a card that came quickly. While that card has no answer it goes on top again.
                    if (pkg == lastCardPkg && event.timeStamp > lastCardId && event.timeStamp - lastCardId <= COVER_AGAIN_MS) covered = true
                    if (front.resumed(pkg, event.timeStamp)) opened = pkg
                    // A return to another app than the one opened in this same second.
                    else if (front.pkg != opened) opened = null
                }
                if (front.pkg != frontBefore) limit = null
                if (covered && front.pkg == lastCardPkg && PauseActivity.answeredId != lastCardId) lastCard?.let { startActivity(it) }
                if (opened != null) answered = null
                val rule = front.pkg?.let(rules::get)
                if (rule != null && opened == rule.pkg) {
                    val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
                    // Known without the numbers: the screen first, so the app isn't seen, then the sentence.
                    val sure = rule.certainAt(time.toLocalTime())
                        ?: PauseReason.OVER_LIMIT.takeIf { overLimit[rule.pkg] == rule to time.toLocalDate() }
                    // The wait that card began to count; it keeps it whatever the numbers say.
                    val counting = if (sure != null) {
                        answered = rule.pkg
                        show(rule, sure, null, id = now).waitSeconds
                    } else {
                        null
                    }
                    val moment = moment(rule.pkg, now)
                    val reason = rule.reasonAt(moment)
                    if (reason == PauseReason.OVER_LIMIT) overLimit[rule.pkg] = rule to time.toLocalDate()
                    when {
                        // The card is up; with a reason its sentence gets its number.
                        sure != null -> if (reason != null) {
                            PauseCardText.latest.value = text(rule, reason, moment, id = now, counting = counting)
                        } else {
                            // Remembered as over its limit, but today's numbers no longer say so.
                            overLimit.remove(rule.pkg)
                            PauseCardText.latest.value = text(rule, sure, null, id = now)
                            limit = limitDueAt(rule, moment.usedTodayMs, now)?.let { rule.pkg to it }
                        }
                        reason != null -> {
                            answered = rule.pkg
                            show(rule, reason, moment, id = now)
                        }
                        else -> limit = limitDueAt(rule, moment.usedTodayMs, now)?.let { rule.pkg to it }
                    }
                } else if (rule != null && front.pkg != frontBefore && answered != rule.pkg && rule.mode == PauseMode.AFTER_LIMIT) {
                    // Back from a short trip elsewhere: no card for the return, but the limit still counts.
                    limit = rule.pkg to now
                }
                val due = limit
                if (rule != null && due != null && due.first == rule.pkg && now >= due.second) {
                    // The time is read again: the screen may have been off since the app came to the front.
                    val moment = moment(rule.pkg, now)
                    val reason = rule.reasonAt(moment)
                    if (reason != null) {
                        limit = null
                        answered = rule.pkg
                        if (reason == PauseReason.OVER_LIMIT) {
                            overLimit[rule.pkg] = rule to Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
                        }
                        show(rule, reason, moment, id = now)
                    } else {
                        limit = limitDueAt(rule, moment.usedTodayMs, now)?.let { rule.pkg to it }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One failed look (database busy, usage access taken away) must not end the watching.
                Log.w(TAG, "Pause check failed", e)
            }
            delay(POLL_MS)
        }
    }

    /** The app's numbers right now: today's from the usage log itself, the usual ones from the stored days. */
    private suspend fun moment(pkg: String, now: Long): PauseMoment {
        val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val today = time.toLocalDate()
        val row = UsageCollector.collect(this, listOf(today))[today]?.apps?.find { it.pkg == pkg }
        val usual = try {
            UsageStore.get(applicationContext).pauseUsual(pkg, time.hour, today)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No usual values for the pause", e)
            PauseUsual(null, null, null)
        }
        // The open that brought us here counts, also when the log doesn't show it yet.
        return PauseMoment(time.toLocalTime(), (row?.launches ?: 0).coerceAtLeast(1), row?.foregroundMs ?: 0L, usual)
    }

    private fun label(pkg: String): String = labels.getOrPut(pkg) {
        try {
            packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    /**
     * The card's words for [reason]. Without a [moment] (the numbers aren't read yet) a plain
     * question, which [PauseCardText] replaces once they are. [counting] is the wait a card
     * that is already up began with: a countdown that started never changes, so a wait that
     * grew meanwhile holds from the app's next card.
     */
    private fun text(rule: PauseRule, reason: PauseReason, moment: PauseMoment?, id: Long, counting: Int? = null): PauseCardText {
        val label = label(rule.pkg)
        val pauses = PausePreferences(this)
        val wait = pauses.waitSeconds()
        val grows = pauses.waitGrows()
        val today = Instant.ofEpochMilli(id).atZone(ZoneId.systemDefault()).toLocalDate()
        if (moment == null) {
            val plain = tr("Open $label now?", "Otvoriť $label teraz?")
            val before = grownToday[rule.pkg]?.takeIf { grows && it.first == today && it.second == wait }?.third
            return PauseCardText(id, plain, plain, null, before ?: wait)
        }
        val grown = if (grows) grownWait(wait, moment.opensToday, moment.usual.opensPerDay) else wait
        grownToday[rule.pkg] = Triple(today, wait, grown)
        val shown = counting ?: grown
        return PauseCardText(
            id,
            headline = pauseHeadline(label, reason, rule, moment, ::formatDuration),
            spoken = pauseHeadline(label, reason, rule, moment, ::spokenDuration),
            forecastMs = pauseForecastMs(reason, moment.usual),
            waitSeconds = shown,
            waitWhy = if (shown > wait) pauseWaitWhy(reason, moment) else null,
        )
    }

    /** Puts the card up and returns what it shows. [id] names this card, so words that come later reach it and no other. */
    private fun show(rule: PauseRule, reason: PauseReason, moment: PauseMoment?, id: Long): PauseCardText {
        val text = text(rule, reason, moment, id)
        val card =
            PauseActivity.intent(
                this,
                pkg = rule.pkg,
                label = label(rule.pkg),
                headline = text.headline,
                spoken = text.spoken,
                forecastMs = text.forecastMs,
                waitSeconds = text.waitSeconds,
                id = id,
                early = moment == null,
                waitWhy = text.waitWhy,
            )
        lastCard = card
        lastCardPkg = rule.pkg
        lastCardId = id
        startActivity(card)
        return text
    }

    companion object {
        private const val TAG = "UsageSync"
        private const val CHANNEL = "pause"
        private const val NOTIFICATION_ID = 1
        private const val POLL_MS = 250L

        /** For this long after a card went up, the app it covers coming to the front means it went over the card. */
        private const val COVER_AGAIN_MS = 5_000L
        private const val SCREEN_OFF_POLL_MS = 3_000L

        /** Whether there is anything to watch for, and the card could be shown. */
        fun wanted(context: Context): Boolean =
            PausePreferences(context).rules().isNotEmpty() &&
                Settings.canDrawOverlays(context) &&
                UsageCollector.hasUsageAccess(context)

        /**
         * Starts or stops the service to match the person's choices and the permissions. Safe
         * to call from anywhere: where Android doesn't let a service start from the
         * background, the next time the app is opened starts it.
         */
        fun sync(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, PauseService::class.java)
            try {
                if (wanted(app)) app.startForegroundService(intent) else app.stopService(intent)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Pause service not started from the background", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "Pause service not allowed to start", e)
            }
        }
    }
}
