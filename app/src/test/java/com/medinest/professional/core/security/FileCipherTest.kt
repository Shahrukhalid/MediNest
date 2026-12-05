package com.medinest.professional.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator

class FileCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val plain = ("%PDF-1.4 Haemoglobin 11.2 g/dL ").repeat(5000).toByteArray()

    private fun encrypt(data: ByteArray, max: Long = Long.MAX_VALUE): Pair<ByteArray, Pair<String, Long>> {
        val out = ByteArrayOutputStream()
        val meta = FileCipher.encrypt(key, ByteArrayInputStream(data), out, max)
        return out.toByteArray() to meta
    }

    @Test fun roundTripPreservesExactBytesAndHash() {
        val (enc, meta) = encrypt(plain)
        assertEquals(plain.size.toLong(), meta.second)
        assertEquals(FileCipher.sha256Hex(plain), meta.first)
        assertFalse("ciphertext must not contain plaintext", String(enc).contains("Haemoglobin"))
        assertArrayEquals(plain, FileCipher.decrypt(key, ByteArrayInputStream(enc)))
    }

    @Test fun tamperingIsDetected() {
        val (enc, _) = encrypt(plain)
        enc[enc.size / 2] = (enc[enc.size / 2].toInt() xor 1).toByte()
        val failed = runCatching { FileCipher.decrypt(key, ByteArrayInputStream(enc)) }.isFailure
        assertTrue(failed)
    }

    @Test fun wrongKeyFails() {
        val (enc, _) = encrypt(plain)
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertTrue(runCatching { FileCipher.decrypt(other, ByteArrayInputStream(enc)) }.isFailure)
    }

    @Test(expected = FileTooLargeException::class)
    fun sizeLimitEnforced() {
        encrypt(plain, max = 1000)
    }
}
