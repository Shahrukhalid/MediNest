package com.medinest.professional.core.security

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupPasswordException : IOException("Wrong backup password, or the file is not a MediNest backup.")
class BackupCorruptedException(msg: String) : IOException("The backup file is damaged or incomplete: $msg")

/**
 * Backup file encryption, independent of any device key so a backup can be restored on a new phone.
 *
 * Key: PBKDF2-HMAC-SHA256 over the backup password with a random 16-byte salt.
 * Data: AES-256-GCM in 64 KiB chunks (streaming, constant memory). Each chunk's nonce is a random 8-byte prefix plus a
 * 4-byte counter. Its associated data is the file header plus the counter and a "last chunk" flag, so reordering,
 * truncation, header edits and appended data are all detected.
 */
object BackupCrypto {
    private val MAGIC = "MNBACKUP".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    const val DEFAULT_ITERATIONS = 600_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 5_000_000
    internal const val CHUNK = 64 * 1024
    const val MIN_PASSWORD = 10

    fun validatePassword(p: CharArray): String? = when {
        p.size < MIN_PASSWORD -> "Use at least $MIN_PASSWORD characters"
        p.all { it.isLetter() } || p.all { it.isDigit() } -> "Mix letters with numbers or symbols"
        else -> null
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun aad(header: ByteArray, counter: Int, last: Boolean) =
        ByteBuffer.allocate(header.size + 5).put(header).putInt(counter).put(if (last) 1 else 0).array()

    private fun nonce(prefix: ByteArray, counter: Int) = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()

    fun encrypt(out: OutputStream, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): OutputStream {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val prefix = ByteArray(8).also(rnd::nextBytes)
        val header = ByteArrayOutputStream().also { b ->
            DataOutputStream(b).apply { write(MAGIC); writeByte(VERSION.toInt()); writeInt(iterations); write(salt); write(prefix) }
        }.toByteArray()
        val key = derive(password, salt, iterations)
        out.write(header)
        return object : OutputStream() {
            private val buf = ByteArray(CHUNK)
            private var n = 0
            private var counter = 0
            private var closed = false
            private val dout = DataOutputStream(out)

            private fun seal(last: Boolean) {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter)))
                c.updateAAD(aad(header, counter, last))
                val ct = c.doFinal(buf, 0, n)
                dout.writeInt(ct.size); dout.write(ct)
                counter++; n = 0
                if (counter == Int.MAX_VALUE) throw IOException("Backup too large")
            }

            override fun write(b: Int) { if (n == CHUNK) seal(false); buf[n++] = b.toByte() }
            override fun write(b: ByteArray, off: Int, len: Int) {
                var o = off; var l = len
                while (l > 0) {
                    if (n == CHUNK) seal(false)
                    val k = minOf(l, CHUNK - n)
                    System.arraycopy(b, o, buf, n, k); n += k; o += k; l -= k
                }
            }
            override fun close() {
                if (closed) return
                closed = true
                seal(true)
                dout.flush(); out.close()
            }
        }
    }

    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val din = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try { din.readFully(magic) } catch (e: EOFException) { throw BackupPasswordException() }
        if (!magic.contentEquals(MAGIC)) throw BackupPasswordException()
        val version = din.readByte()
        if (version != VERSION) throw BackupCorruptedException("unsupported format version $version")
        val iterations = din.readInt()
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupCorruptedException("invalid header")
        val salt = ByteArray(16).also(din::readFully)
        val prefix = ByteArray(8).also(din::readFully)
        val header = ByteArrayOutputStream().also { b ->
            DataOutputStream(b).apply { write(MAGIC); writeByte(version.toInt()); writeInt(iterations); write(salt); write(prefix) }
        }.toByteArray()
        val key = derive(password, salt, iterations)

        return object : InputStream() {
            private var buf = ByteArray(0)
            private var pos = 0
            private var counter = 0
            private var done = false

            /** Reads and authenticates the next chunk; the last chunk is identified by its authenticated flag. */
            private fun next(): Boolean {
                if (done) return false
                val len = try { din.readInt() } catch (e: EOFException) { throw BackupCorruptedException("file ends before the last block") }
                if (len < 16 || len > CHUNK + 16) throw BackupCorruptedException("invalid block length")
                val ct = ByteArray(len)
                try { din.readFully(ct) } catch (e: EOFException) { throw BackupCorruptedException("file ends inside a block") }
                fun open(last: Boolean): ByteArray? = try {
                    Cipher.getInstance("AES/GCM/NoPadding").run {
                        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter)))
                        updateAAD(aad(header, counter, last))
                        doFinal(ct)
                    }
                } catch (e: AEADBadTagException) { null }
                val plain = open(false) ?: open(true)?.also { done = true }
                    ?: if (counter == 0) throw BackupPasswordException() else throw BackupCorruptedException("block ${counter + 1} failed verification")
                if (done && din.read() != -1) throw BackupCorruptedException("unexpected data after the last block")
                counter++
                buf = plain; pos = 0
                return true
            }

            override fun read(): Int {
                while (pos >= buf.size) if (!next()) return -1
                return buf[pos++].toInt() and 0xff
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (pos >= buf.size) if (!next()) return -1
                val k = minOf(len, buf.size - pos)
                System.arraycopy(buf, pos, b, off, k); pos += k
                return k
            }

            override fun close() = input.close()
        }
    }
}
