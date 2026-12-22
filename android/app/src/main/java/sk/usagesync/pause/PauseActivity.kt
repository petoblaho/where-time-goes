package sk.usagesync.pause

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import sk.usagesync.core.data.TimeBack
import sk.usagesync.core.data.TimeBackPreferences
import sk.usagesync.ui.LauncherIcons
import sk.usagesync.ui.LocalAppIconLoader
import sk.usagesync.ui.PauseCard
import sk.usagesync.ui.keptLine
import sk.usagesync.ui.theme.UsageSyncTheme

/**
 * The words of the card named [id], for a card that was put up before its numbers were read:
 * the service sets [latest] (also when there turned out to be no number), the screen showing
 * that card takes them over. In memory only.
 */
internal data class PauseCardText(
    val id: Long,
    val headline: String,
    val spoken: String,
    val forecastMs: Long?,
    /** Seconds this card waits before its buttons, and for a wait that grew, why; see `grownWait`. */
    val waitSeconds: Int = 0,
    val waitWhy: String? = null,
) {
    companion object {
        val latest = MutableStateFlow<PauseCardText?>(null)

        /** Outlives the card's screen, for what still has to happen after it closed. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/**
 * The pause card, over the app that was just opened. A full, opaque screen of our own rather
 * than a drawn-over window: nothing of the app shows until the choice is made, and it gets a
 * normal back button and screen reader support. "Open" closes it and the app is there; "Not
 * now" goes to the home screen. Back does what "Open" does, except while the card still
 * waits before its buttons: then it does nothing, so the wait isn't skipped with back, and a
 * back press meant for the app (a card can come up mid-use, at a daily limit) doesn't choose
 * anything. Leaving by the home gesture always works. The manifest has this screen handle
 * rotation and the like itself, so the countdown doesn't start again. The collector knows
 * this class by name (`PAUSE_CARD_CLASS`) and leaves it out of the usage.
 */
class PauseActivity : ComponentActivity() {

    private var shown by mutableStateOf<Intent?>(null)
    private val icons by lazy { LauncherIcons(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getStringExtra(PKG) == null) {
            finish()
            return
        }
        shown = intent
        setContent {
            val card = shown ?: return@setContent
            val pkg = card.getStringExtra(PKG) ?: return@setContent
            val label = card.getStringExtra(LABEL) ?: pkg
            val wait = card.getIntExtra(WAIT_SECONDS, 0)
            val id = card.getLongExtra(ID, 0L)
            // A card shown before its numbers were read gets its words when they are.
            val later = PauseCardText.latest.collectAsState().value?.takeIf { it.id == id }
            val headline = later?.headline ?: card.getStringExtra(HEADLINE).orEmpty()
            val spoken = later?.spoken ?: card.getStringExtra(SPOKEN) ?: headline
            val forecast = if (later != null) later.forecastMs else card.getLongExtra(FORECAST_MS, -1L).takeIf { it >= 0 }
            // A new card (another app opened meanwhile) waits again; the same card put on top
            // again, after the app it covers came over it, goes on counting.
            var waiting by remember(id) { mutableStateOf(wait > 0) }
            // A longer wait that comes with the numbers counts only while the buttons aren't
            // there yet: buttons that came don't go away again.
            var grown by remember(id) { mutableStateOf<PauseCardText?>(null) }
            LaunchedEffect(later) { if (later != null && waiting && grown == null && later.waitSeconds > wait) grown = later }
            BackHandler(enabled = waiting) {}
            UsageSyncTheme {
                CompositionLocalProvider(LocalAppIconLoader provides icons) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .safeDrawingPadding()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PauseCard(
                            pkg, label, headline, spoken,
                            // Tapped before the numbers of an early card were read: the time kept is added when they are.
                            onNotNow = { notNow(id, forecast, known = later != null || !card.getBooleanExtra(EARLY, false)) },
                            onOpen = ::finish,
                            waitSeconds = grown?.waitSeconds ?: wait,
                            onWaited = { waiting = false },
                            waitKey = id,
                            // Also for a card that came up with the longer wait of the open before.
                            waitWhy = grown?.waitWhy ?: later?.waitWhy?.takeIf { later.waitSeconds <= wait } ?: card.getStringExtra(WAIT_WHY),
                            modifier = Modifier.widthIn(max = 420.dp),
                        )
                    }
                }
            }
        }
    }

    /** Another chosen app was opened while a card was still up: the card is about that one now. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        shown = intent
    }

    /** Any way the card closes is an answer: the service then leaves the app alone. */
    override fun finish() {
        shown?.getLongExtra(ID, 0L)?.let { answeredId = it }
        super.finish()
    }

    private fun notNow(id: Long, forecastMs: Long?, known: Boolean) {
        val app = applicationContext
        if (known) {
            keep(app, forecastMs)
        } else {
            PauseCardText.scope.launch {
                val text = withTimeoutOrNull(FORECAST_WAIT_MS) { PauseCardText.latest.first { it?.id == id } }
                withContext(Dispatchers.Main) { keep(app, text?.forecastMs) }
            }
        }
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // No home screen to go to; closing the card is all that's left.
        }
        finish()
    }

    companion object {
        /** The id of the card answered last, by a button or by closing it. */
        @Volatile
        var answeredId = 0L
            private set

        /** How long "Not now" on an early card waits for the app's usual time before counting none. */
        private const val FORECAST_WAIT_MS = 5_000L

        /** Adds [forecastMs] to the time kept and says so. */
        private fun keep(context: Context, forecastMs: Long?) {
            val total = try {
                TimeBackPreferences(context).add(forecastMs ?: 0L)
            } catch (e: IllegalStateException) {
                Log.w("UsageSync", "Time kept not saved", e)
                TimeBack()
            }
            Toast.makeText(context, keptLine(forecastMs, total), Toast.LENGTH_SHORT).show()
        }

        private const val PKG = "pkg"
        private const val LABEL = "label"
        private const val HEADLINE = "headline"
        private const val SPOKEN = "spoken"
        private const val FORECAST_MS = "forecast_ms"
        private const val WAIT_SECONDS = "wait_seconds"
        private const val WAIT_WHY = "wait_why"
        private const val ID = "id"
        private const val EARLY = "early"

        fun intent(
            context: Context,
            pkg: String,
            label: String,
            headline: String,
            spoken: String,
            forecastMs: Long?,
            waitSeconds: Int = 0,
            id: Long = 0L,
            early: Boolean = false,
            waitWhy: String? = null,
        ): Intent =
            Intent(context, PauseActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(PKG, pkg)
                .putExtra(LABEL, label)
                .putExtra(HEADLINE, headline)
                .putExtra(SPOKEN, spoken)
                .putExtra(FORECAST_MS, forecastMs ?: -1L)
                .putExtra(WAIT_SECONDS, waitSeconds)
                .putExtra(WAIT_WHY, waitWhy)
                .putExtra(ID, id)
                .putExtra(EARLY, early)
    }
}
