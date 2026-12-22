package sk.usagesync.summary

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sk.usagesync.core.data.UsageStore
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId

/** The summary file as Settings shows it. */
data class SummaryState(
    val on: Boolean = false,
    /** The file's name, and the app that keeps it ("Drive"), where they are known. */
    val fileName: String? = null,
    val place: String? = null,
    /** When it was last written (epoch ms). */
    val writtenAt: Long? = null,
    /** The last try to write it failed. */
    val failing: Boolean = false,
)

/**
 * One file the person picked in Android's file picker, kept up to date with [summaryText]. It can
 * be in any app that offers files there (Google Drive, another cloud, the phone itself): this app
 * only hands over the text and still has no internet access; uploading is that app's business.
 * Off until a file is picked. The choice is in plain preferences, which hold no usage.
 */
class SummaryFile(context: Context) {

    private val context = context.applicationContext
    private val prefs = this.context.getSharedPreferences("summary_file", Context.MODE_PRIVATE)

    private val uri: Uri? get() = prefs.getString(URI, null)?.let(Uri::parse)

    fun state() = SummaryState(
        on = uri != null,
        fileName = prefs.getString(NAME, null),
        place = prefs.getString(PLACE, null),
        writtenAt = prefs.getLong(WRITTEN_AT, 0).takeIf { it > 0 },
        failing = prefs.getBoolean(FAILING, false),
    )

    /** What would be written now. */
    suspend fun text(): String = withContext(Dispatchers.IO) {
        summaryText(loadSummary(UsageStore.get(context), Instant.now(), ZoneId.systemDefault()))
    }

    /**
     * Starts keeping [picked] up to date, and writes it right away: a place that doesn't work
     * shows now, not tomorrow morning. Throws, and changes nothing, when it can't be written or
     * when its app doesn't let the file be written again later.
     */
    suspend fun start(picked: Uri): Unit = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            val before = uri
            val resolver = context.contentResolver
            keepAccess(picked)
            try {
                val text = text().toByteArray()
                overwrite(text, 0) { mode -> resolver.openOutputStream(picked, mode) }
                val saved = prefs.edit().clear()
                    .putString(URI, picked.toString())
                    .putString(NAME, nameOf(picked))
                    .putString(PLACE, placeOf(picked))
                    .putLong(WRITTEN_AT, System.currentTimeMillis())
                    .putInt(SIZE, text.size)
                    .commit()
                check(saved) { "Couldn't save the choice" }
            } catch (e: Exception) {
                if (picked != before) dropAccess(picked)
                throw e
            }
            if (before != null && before != picked) dropAccess(before)
        }
    }

    /** Stops writing and gives up the access. The file stays where it is. */
    suspend fun stop(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            val before = uri
            check(prefs.edit().clear().commit()) { "Couldn't save the choice" }
            before?.let(::dropAccess)
        }
    }

    /** Writes the current summary, if a file is picked. Throws when that fails; [state] says so too. */
    suspend fun update(): Unit = withContext(Dispatchers.IO) {
        lock.withLock {
            val target = uri ?: return@withLock
            try {
                val text = text().toByteArray()
                overwrite(text, prefs.getInt(SIZE, 0)) { mode -> context.contentResolver.openOutputStream(target, mode) }
                prefs.edit()
                    .putLong(WRITTEN_AT, System.currentTimeMillis())
                    .putInt(SIZE, maxOf(text.size, prefs.getInt(SIZE, 0)))
                    .putBoolean(FAILING, false)
                    .apply()
            } catch (e: CancellationException) {
                throw e // stopped by Android, not by the file
            } catch (e: Exception) {
                prefs.edit().putBoolean(FAILING, true).apply()
                throw e
            }
        }
    }

    /** Without this the access ends with the app's process. */
    private fun keepAccess(file: Uri) {
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(file, write or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            context.contentResolver.takePersistableUriPermission(file, write) // offered for writing only
        }
    }

    private fun dropAccess(file: Uri) {
        for (flag in listOf(Intent.FLAG_GRANT_READ_URI_PERMISSION, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) {
            try {
                context.contentResolver.releasePersistableUriPermission(file, flag)
            } catch (_: SecurityException) {
                // Not held (any more); nothing to give up.
            }
        }
    }

    // Both only for show, and answered by another app, so any failure just leaves them out.
    private fun nameOf(file: Uri): String? = runCatching {
        context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun placeOf(file: Uri): String? = runCatching {
        val packages = context.packageManager
        packages.resolveContentProvider(file.authority!!, 0)?.applicationInfo?.loadLabel(packages)?.toString()
    }.getOrNull()

    companion object {
        const val SUGGESTED_NAME = "where-time-goes.txt"
        const val MIME_TYPE = "text/plain"

        private const val URI = "uri"
        private const val NAME = "name"
        private const val PLACE = "place"
        private const val WRITTEN_AT = "written_at"
        private const val SIZE = "size"
        private const val FAILING = "failing"

        /** One write at a time, and none while the choice changes. */
        private val lock = Mutex()
    }
}

/**
 * Replaces a file's whole content through [open], which gets the mode. Storage apps differ in the
 * modes they take, so the ones that empty the file first are tried first. Plain "w" may leave the
 * end of a longer old text ([oldSize] bytes) in place, so there the rest is written over with spaces.
 */
internal fun overwrite(bytes: ByteArray, oldSize: Int, open: (mode: String) -> OutputStream?) {
    var refused: Exception? = null
    for (mode in listOf("wt", "rwt", "w")) {
        val stream = try {
            open(mode)
        } catch (e: FileNotFoundException) {
            refused = e
            null
        } catch (e: IllegalArgumentException) {
            refused = e
            null
        } catch (e: UnsupportedOperationException) {
            refused = e
            null
        } ?: continue
        stream.use {
            it.write(bytes)
            if (mode == "w" && oldSize > bytes.size) it.write(ByteArray(oldSize - bytes.size) { ' '.code.toByte() })
        }
        return
    }
    throw IOException("The file can't be opened for writing", refused)
}
