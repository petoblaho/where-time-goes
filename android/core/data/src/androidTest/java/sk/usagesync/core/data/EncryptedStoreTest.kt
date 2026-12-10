package sk.usagesync.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.AEADBadTagException

/**
 * Runs on a phone: SQLCipher and the Android Keystore don't exist under Robolectric.
 * Uses its own database, key file and Keystore alias, so the app's data is untouched.
 */
@RunWith(AndroidJUnit4::class)
class EncryptedStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "test-encrypted.db"
    private val keyFileName = "test-encrypted.db.key"
    private val alias = "usage-db-test"

    private fun open() = UsageStore.open(context, dbName, keyFileName, alias)

    @Before
    @After
    fun clean() {
        context.deleteDatabase(dbName)
        File(context.noBackupFilesDir, keyFileName).delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    @Test
    fun dataSurvivesReopeningWithTheStoredKey() = runTest {
        val day = LocalDate.of(2026, 12, 8)
        open().apply {
            saveDay(day, listOf(AppDay(day, "a", "App A", 60_000, 2, isSystem = false)), complete = true, collectedAt = 1)
            close()
        }

        val rows = open().run { appsForDay(day).also { close() } }

        assertEquals(60_000L, rows.single().foregroundMs)
    }

    @Test
    fun databaseFileIsNotPlainSqlite() = runTest {
        open().apply {
            saveDay(LocalDate.of(2026, 12, 8), emptyList(), complete = true, collectedAt = 1)
            close()
        }

        val header = context.getDatabasePath(dbName).inputStream().use { s -> ByteArray(16).also { s.read(it) } }

        assertFalse(String(header, Charsets.US_ASCII).startsWith("SQLite format 3"))
    }

    @Test
    fun missingKeyFileWithExistingDatabaseFailsInsteadOfMakingANewKey() = runTest {
        open().apply {
            saveDay(LocalDate.of(2026, 12, 8), emptyList(), complete = true, collectedAt = 1)
            close()
        }
        File(context.noBackupFilesDir, keyFileName).delete()

        assertThrows(DatabaseKeyException::class.java) { open() }
        assertFalse(File(context.noBackupFilesDir, keyFileName).exists())
    }

    @Test
    fun keystoreCipherRoundTripsAndDetectsTampering() {
        val cipher = KeystoreCipher(alias)
        val secret = ByteArray(32) { it.toByte() }

        val blob = cipher.encrypt(secret)
        assertArrayEquals(secret, cipher.decrypt(blob))

        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(blob) }
    }
}
