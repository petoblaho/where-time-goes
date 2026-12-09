package sk.usagesync.core.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts and decrypts small secrets. Separate from [KeyManager] so it can be faked in tests. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
}

/**
 * Holds the database passphrase: 32 random bytes, stored only encrypted by [cipher] in
 * [file] (which belongs in `noBackupFilesDir`). Created on first use, the same afterwards.
 *
 * If the stored passphrase can't be decrypted (for example the Keystore key is gone),
 * this throws instead of making a new one: a new passphrase would silently orphan the
 * existing database.
 */
class KeyManager(
    private val file: File,
    private val cipher: SecretCipher,
    private val random: SecureRandom = SecureRandom(),
) {

    @Synchronized
    fun passphrase(): ByteArray {
        if (file.exists()) return cipher.decrypt(file.readBytes())

        val secret = ByteArray(PASSPHRASE_BYTES).also(random::nextBytes)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(cipher.encrypt(secret))
        check(tmp.renameTo(file)) { "Could not store the database key" }
        return secret
    }

    companion object {
        const val PASSPHRASE_BYTES = 32

        /**
         * SQLCipher raw-key form `x'<64 hex digits>'`: the random bytes are used as the
         * AES key directly, skipping the password key derivation (slow, and pointless for
         * a key that is already random).
         */
        fun sqlcipherRawKey(secret: ByteArray): ByteArray =
            ("x'" + secret.joinToString("") { "%02x".format(it) } + "'").toByteArray(Charsets.US_ASCII)
    }
}

/**
 * AES-256-GCM with a non-exportable key in the Android Keystore, StrongBox-backed when the
 * phone has it. The key needs no user authentication, because the background collector
 * writes while the phone is locked; the app lock (Stage 1b) protects the screens instead.
 *
 * Blob format: 1 version byte, 12-byte IV, ciphertext with the 16-byte GCM tag.
 */
class KeystoreCipher(private val alias: String) : SecretCipher {

    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        check(iv.size == IV_BYTES)
        return byteArrayOf(VERSION) + iv + c.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > 1 + IV_BYTES && blob[0] == VERSION) { "Unknown key file format" }
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, blob, 1, IV_BYTES))
        return c.doFinal(blob, 1 + IV_BYTES, blob.size - 1 - IV_BYTES)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return try {
            generate(strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generate(strongBox = false)
        }
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
