package sk.usagesync

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import sk.usagesync.core.data.AppDay
import kotlinx.coroutines.runBlocking
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.concurrent.Executors

/** Local-only screens: one day's apps, plus daily totals for the last 7 days. */
class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private var day: LocalDate = LocalDate.now()

    private lateinit var status: TextView
    private lateinit var grant: Button
    private lateinit var dayTitle: TextView
    private lateinit var next: Button
    private lateinit var appList: LinearLayout
    private lateinit var weekList: LinearLayout

    private val homePackages: Set<String> by lazy {
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0,
        ).map { it.activityInfo.packageName }.toSet()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)

        status = TextView(this).apply { textSize = 14f }
        grant = Button(this).apply {
            text = "Grant usage access"
            setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }
        val refresh = Button(this).apply {
            text = "Collect now"
            setOnClickListener { collectAndShow() }
        }

        val prev = Button(this).apply { text = "◀"; setOnClickListener { day = day.minusDays(1); show() } }
        next = Button(this).apply { text = "▶"; setOnClickListener { day = day.plusDays(1); show() } }
        dayTitle = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(prev)
            addView(dayTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(next)
        }

        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        weekList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad)
            addView(status)
            addView(grant)
            addView(refresh)
            addView(nav)
            addView(appList)
            addView(heading("Last 7 days (without launcher)"))
            addView(weekList)
            addView(TextView(this@MainActivity).apply {
                textSize = 12f
                setPadding(0, pad, 0, 0)
                text = "Data stays on this phone; the app has no internet permission. " +
                    "On Samsung, add Usage Sync to Settings → Battery → Background usage limits → " +
                    "Never sleeping apps, so it keeps collecting before Android discards old events (~7-10 days)."
            })
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }

    override fun onResume() {
        super.onResume()
        if (UsageCollector.hasUsageAccess(this)) CollectWorker.schedule(this)
        collectAndShow()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun collectAndShow() {
        runIo {
            runBlocking { CollectWorker.collectNow(this@MainActivity) }
            runOnUiThread { show() }
        }
    }

    private fun show() {
        val today = LocalDate.now()
        if (day > today) day = today
        val selected = day
        runIo {
            val store = UsageStore.get(this)
            val (apps, week, last) = runBlocking {
                Triple(
                    store.appsForDay(selected),
                    store.dailyTotals(today.minusDays(6), today, homePackages),
                    store.lastCollectedAt(),
                )
            }
            runOnUiThread { render(selected, today, apps, week, last) }
        }
    }

    /**
     * Runs [block] on the IO thread unless the activity is gone. A failure (for example a
     * database key that can't be loaded) is shown instead of crashing the app.
     */
    private fun runIo(block: () -> Unit) {
        if (isDestroyed || io.isShutdown) return
        io.execute {
            try {
                block()
            } catch (t: Throwable) {
                runOnUiThread { showError(t) }
            }
        }
    }

    private fun showError(t: Throwable) {
        if (isFinishing || isDestroyed) return
        status.text = "Can't read the usage database: ${t.message ?: t.javaClass.simpleName}"
    }

    private fun render(
        selected: LocalDate,
        today: LocalDate,
        apps: List<AppDay>,
        week: List<UsageStore.DayTotal>,
        lastCollected: Long,
    ) {
        if (isFinishing || isDestroyed) return
        val granted = UsageCollector.hasUsageAccess(this)
        grant.visibility = if (granted) View.GONE else View.VISIBLE
        status.text = buildString {
            append("Usage access: ").append(if (granted) "granted ✓" else "NOT granted")
            append("\nLast collected: ")
            append(if (lastCollected == 0L) "never" else DateFormat.getDateTimeInstance().format(Date(lastCollected)))
            if (granted) append("\nBackground collection every ~6 h is scheduled.")
        }

        next.isEnabled = selected < today
        val counted = apps.filter { it.pkg !in homePackages }
        dayTitle.text = buildString {
            append(if (selected == today) "Today" else selected.format(DAY_FORMAT))
            append("\n").append(duration(counted.sumOf { it.foregroundMs }))
            append(" · ").append(counted.sumOf { it.launches }).append(" opens")
        }

        appList.removeAllViews()
        if (apps.isEmpty()) appList.addView(row("No data for this day.", ""))
        apps.forEach {
            val name = if (it.pkg in homePackages) "${it.label} (launcher, not counted)" else it.label
            appList.addView(row(name, "${duration(it.foregroundMs)} · ${it.launches}×"))
        }

        weekList.removeAllViews()
        week.forEach {
            weekList.addView(row(it.day.format(DAY_FORMAT), "${duration(it.foregroundMs)} · ${it.launches} opens"))
        }
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun row(left: String, right: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(4), 0, dp(4))
        addView(TextView(context).apply { text = left; textSize = 15f },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply { text = right; textSize = 15f })
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private val DAY_FORMAT = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withZone(ZoneId.systemDefault())

        /** Rounded to whole minutes, like Digital Wellbeing. */
        fun duration(ms: Long): String {
            val min = (ms + 30_000) / 60_000
            return if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
        }
    }
}
