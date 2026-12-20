package sk.usagesync.ui

import android.content.Context
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where app icons come from; a preview or test without one shows letters. */
interface AppIconLoader {
    /** The icon if it is already in memory, so a scrolled list doesn't flicker. */
    fun cached(pkg: String): ImageBitmap?

    /** The icon, or null if the app is no longer installed. */
    suspend fun load(pkg: String): ImageBitmap?
}

val LocalAppIconLoader = staticCompositionLocalOf<AppIconLoader?> { null }

/** Launcher icons from the package manager, read off the main thread and kept small. */
class LauncherIcons(private val context: Context) : AppIconLoader {
    private val sizePx = (ICON_SIZE.value * context.resources.displayMetrics.density).toInt()
    private val cache = LruCache<String, ImageBitmap>(100)

    override fun cached(pkg: String): ImageBitmap? = cache.get(pkg)

    override suspend fun load(pkg: String): ImageBitmap? = cached(pkg) ?: withContext(Dispatchers.IO) {
        try {
            context.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap()
                .also { cache.put(pkg, it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null // uninstalled: its history stays, its icon is gone
        } catch (_: RuntimeException) {
            null // another app's broken icon must not crash this one
        }
    }

    private companion object {
        /** The largest size shown (App detail). */
        val ICON_SIZE = 68.dp
    }
}

/** The app's launcher icon, or the first letter of its name until it's loaded or if it has none. */
@Composable
internal fun AppIcon(pkg: String, label: String, size: Dp, modifier: Modifier = Modifier) {
    val loader = LocalAppIconLoader.current
    val icon by produceState(loader?.cached(pkg), loader, pkg) { value = loader?.load(pkg) }
    val shown = icon
    if (shown != null) {
        Image(shown, contentDescription = null, modifier.size(size))
    } else {
        Box(
            modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.34f))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .clearAndSetSemantics { }, // the name is next to it
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.trim().take(1).uppercase(),
                style = if (size > 50.dp) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
