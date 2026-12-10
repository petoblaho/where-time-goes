package sk.usagesync.core.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyManagerTest {

    @get:Rule val tmp = TemporaryFolder()

    /** Stand-in for the Keystore: XOR with a fixed byte, plus a marker so tampering is detectable. */
    private class FakeCipher : SecretCipher {
        var decryptCalls = 0
        override fun encrypt(plain: ByteArray) = byteArrayOf(7) + plain.map { (it.toInt() xor 0x5A).toByte() }
        override fun decrypt(blob: ByteArray): ByteArray {
            decryptCalls++
            require(blob[0] == 7.toByte()) { "bad blob" }
            return blob.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    @Test
    fun `creates a 32-byte passphrase once and returns the same one afterwards`() {
        val file = tmp.root.resolve("db.key")
        val cipher = FakeCipher()

        val first = KeyManager(file, cipher).passphrase()
        val second = KeyManager(file, cipher).passphrase()

        assertEquals(32, first.size)
        assertArrayEquals(first, second)
        assertEquals(1, cipher.decryptCalls)
    }

    @Test
    fun `stores only the encrypted form`() {
        val file = tmp.root.resolve("db.key")

        val secret = KeyManager(file, FakeCipher()).passphrase()

        assertFalse(file.readBytes().contentEquals(secret))
        assertFalse(tmp.root.resolve("db.key.tmp").exists())
    }

    @Test
    fun `an unreadable key file fails instead of silently making a new key`() {
        val file = tmp.root.resolve("db.key").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        assertThrows(IllegalArgumentException::class.java) { KeyManager(file, FakeCipher()).passphrase() }
        assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())
    }

    @Test
    fun `raw key is the SQLCipher x-hex form`() {
        val key = KeyManager.sqlcipherRawKey(byteArrayOf(0x00, 0x0f, 0xff.toByte()))

        assertEquals("x'000fff'", String(key, Charsets.US_ASCII))
        assertEquals("x'a5'", String(KeyManager.sqlcipherRawKey(byteArrayOf(0xa5.toByte())), Charsets.US_ASCII))
        assertTrue(KeyManager.sqlcipherRawKey(ByteArray(32)).size == 2 + 64 + 1)
    }
}
