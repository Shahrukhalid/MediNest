package com.medinest.professional.core.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FileCipherStreamTest {
    @Test fun streamingDecryptMatchesWholeFileDecrypt() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val plain = ByteArray(300_000) { (it % 251).toByte() }
        val enc = ByteArrayOutputStream()
        val (hash, size) = FileCipher.encrypt(key, ByteArrayInputStream(plain), enc, Long.MAX_VALUE)
        val out = ByteArrayOutputStream()
        val (hash2, size2) = FileCipher.decryptTo(key, ByteArrayInputStream(enc.toByteArray()), out)
        assertArrayEquals(plain, out.toByteArray())
        assertEquals(hash, hash2)
        assertEquals(size, size2)
    }

    @Test(expected = Exception::class) fun tamperedFileFails() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val enc = ByteArrayOutputStream()
        FileCipher.encrypt(key, ByteArrayInputStream(ByteArray(1000) { 7 }), enc, Long.MAX_VALUE)
        val bytes = enc.toByteArray().also { it[100] = (it[100] + 1).toByte() }
        FileCipher.decryptTo(key, ByteArrayInputStream(bytes), ByteArrayOutputStream())
    }
}
