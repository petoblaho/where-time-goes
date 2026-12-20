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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import sk.usagesync.core.data.TimeBack
import sk.usagesync.core.data.TimeBackPreferences
import sk.usagesync.ui.LauncherIcons
import sk.usagesync.ui.LocalAppIconLoader
import sk.usagesync.ui.PauseCard
import sk.usagesync.ui.keptLine
import sk.usagesync.ui.theme.UsageSyncTheme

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
            val headline = card.getStringExtra(HEADLINE).orEmpty()
            val wait = card.getIntExtra(WAIT_SECONDS, 0)
            val forecast = card.getLongExtra(FORECAST_MS, -1L).takeIf { it >= 0 }
            // A new card (another app opened meanwhile) waits again.
            var waiting by remember(card) { mutableStateOf(wait > 0) }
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
                            pkg, label, headline, card.getStringExtra(SPOKEN) ?: headline,
                            onNotNow = { notNow(forecast) },
                            onOpen = ::finish,
                            waitSeconds = wait,
                            onWaited = { waiting = false },
                            waitKey = card,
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

    private fun notNow(forecastMs: Long?) {
        val total = try {
            TimeBackPreferences(this).add(forecastMs ?: 0L)
        } catch (e: IllegalStateException) {
            Log.w("UsageSync", "Time kept not saved", e)
            TimeBack()
        }
        Toast.makeText(this, keptLine(forecastMs, total), Toast.LENGTH_SHORT).show()
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // No home screen to go to; closing the card is all that's left.
        }
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val LABEL = "label"
        private const val HEADLINE = "headline"
        private const val SPOKEN = "spoken"
        private const val FORECAST_MS = "forecast_ms"
        private const val WAIT_SECONDS = "wait_seconds"

        fun intent(
            context: Context,
            pkg: String,
            label: String,
            headline: String,
            spoken: String,
            forecastMs: Long?,
            waitSeconds: Int = 0,
        ): Intent =
            Intent(context, PauseActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(PKG, pkg)
                .putExtra(LABEL, label)
                .putExtra(HEADLINE, headline)
                .putExtra(SPOKEN, spoken)
                .putExtra(FORECAST_MS, forecastMs ?: -1L)
                .putExtra(WAIT_SECONDS, waitSeconds)
    }
}
