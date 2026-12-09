package com.medinest.professional.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/** Supplies the data key that encrypts document files. Abstracted so the cipher is unit-testable on the JVM. */
interface DataKeyProvider {
    fun dataKey(): SecretKey
}

/**
 * Envelope encryption:
 * - A random 256-bit **data key** encrypts document files.
 * - The data key is stored only in wrapped form, encrypted by a non-exportable AES-GCM key in Android Keystore.
 * The Keystore key never leaves the device. Encrypted backups (Phase 12) will additionally wrap the data key
 * with a key derived from a user passphrase, so restores on a new device remain possible.
 */
@Singleton
class KeystoreDataKeyProvider @Inject constructor(@ApplicationContext private val context: Context) : DataKeyProvider {
    private val wrappedFile = File(context.noBackupFilesDir, "document_key.wrapped")
    @Volatile private var cached: SecretKey? = null

    override fun dataKey(): SecretKey = cached ?: synchronized(this) {
        cached ?: loadOrCreate().also { cached = it }
    }

    /** Re-wraps the existing data key with a fresh GCM IV under the Keystore master key. */
    @Synchronized
    fun rewrapDataKey() {
        val dk = dataKey()
        val kek = keystoreKey()
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, kek)
        val tmp = File(wrappedFile.parentFile, wrappedFile.name + ".tmp")
        tmp.writeBytes(c.iv + c.doFinal(dk.encoded))
        if (!tmp.renameTo(wrappedFile)) error("Could not re-wrap the document key")
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun loadOrCreate(): SecretKey {
        val kek = keystoreKey()
        if (wrappedFile.exists()) {
            val bytes = wrappedFile.readBytes()
            val c = Cipher.getInstance(TRANSFORMATION)
            c.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            return SecretKeySpec(c.doFinal(bytes, 12, bytes.size - 12), "AES")
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, kek)
        val tmp = File(wrappedFile.parentFile, wrappedFile.name + ".tmp")
        tmp.writeBytes(c.iv + c.doFinal(raw))
        if (!tmp.renameTo(wrappedFile)) error("Could not store the document key")
        return SecretKeySpec(raw, "AES")
    }

    private companion object {
        const val ALIAS = "medinest_document_kek"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * AES-256-GCM file format: magic "MNE1" | 12-byte IV | ciphertext+tag.
 * GCM authenticates the content, so any tampering or corruption makes decryption fail instead of returning altered data.
 */
object FileCipher {
    private val MAGIC = "MNE1".toByteArray()

    /** Encrypts [input] into [output]; returns the SHA-256 (hex) of the plaintext and its size. Stops at [maxBytes]. */
    fun encrypt(key: SecretKey, input: InputStream, output: OutputStream, maxBytes: Long): Pair<String, Long> {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key)
        output.write(MAGIC)
        output.write(c.iv)
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        CipherOutputStream(NonClosing(output), c).use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw FileTooLargeException(maxBytes)
                digest.update(buf, 0, n)
                out.write(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } to total
    }

    fun decrypt(key: SecretKey, input: InputStream): ByteArray {
        val header = ByteArray(16)
        var read = 0
        while (read < 16) {
            val n = input.read(header, read, 16 - read)
            if (n < 0) throw java.io.IOException("Truncated document")
            read += n
        }
        if (!header.copyOfRange(0, 4).contentEquals(MAGIC)) throw java.io.IOException("Not a MediNest document")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, header.copyOfRange(4, 16)))
        return c.doFinal(input.readBytes())
    }

    /**
     * Decrypts [input] into [output] in chunks, without first reading the whole file into memory, and returns the
     * plaintext SHA-256 (hex) and size. GCM authenticates only at the end, so a tampered file throws after some bytes
     * were written: callers must treat [output] as invalid on any exception (a backup is then abandoned).
     */
    fun decryptTo(key: SecretKey, input: InputStream, output: OutputStream): Pair<String, Long> {
        val header = ByteArray(16)
        var read = 0
        while (read < 16) {
            val n = input.read(header, read, 16 - read)
            if (n < 0) throw java.io.IOException("Truncated document")
            read += n
        }
        if (!header.copyOfRange(0, 4).contentEquals(MAGIC)) throw java.io.IOException("Not a MediNest document")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, header.copyOfRange(4, 16)))
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        fun emit(b: ByteArray?) { if (b != null && b.isNotEmpty()) { digest.update(b); output.write(b); total += b.size } }
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            emit(c.update(buf, 0, n))
        }
        emit(c.doFinal())
        return digest.digest().joinToString("") { "%02x".format(it) } to total
    }

    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class NonClosing(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()
        override fun close() = out.flush()
    }
}

class FileTooLargeException(val maxBytes: Long) : java.io.IOException("File exceeds ${maxBytes / (1024 * 1024)} MB")
