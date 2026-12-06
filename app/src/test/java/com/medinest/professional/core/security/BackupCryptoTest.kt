package com.medinest.professional.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class BackupCryptoTest {
    private val pw = "correct horse 42".toCharArray()

    private fun seal(data: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        BackupCrypto.encrypt(out, pw.copyOf(), iterations = 10_000).use { it.write(data) }
    }.toByteArray()

    private fun open(blob: ByteArray, password: CharArray = pw.copyOf()) = BackupCrypto.decrypt(ByteArrayInputStream(blob), password).use { it.readBytes() }

    private inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("expected ${T::class.simpleName}") } catch (e: Throwable) { if (e !is T) throw AssertionError("got $e", e) }
    }

    @Test fun roundTripsAcrossChunkBoundaries() {
        for (size in listOf(0, 1, BackupCrypto.CHUNK - 1, BackupCrypto.CHUNK, BackupCrypto.CHUNK * 2 + 5)) {
            val data = Random(size).nextBytes(size)
            assertArrayEquals("size $size", data, open(seal(data)))
        }
    }

    @Test fun wrongPasswordAndForeignFilesAreRejected() {
        val blob = seal("patient data".toByteArray())
        fails<BackupPasswordException> { open(blob, "wrong password 1".toCharArray()) }
        fails<BackupPasswordException> { open("not a backup at all".toByteArray()) }
    }

    @Test fun tamperingTruncationAndAppendedDataAreDetected() {
        val data = Random(1).nextBytes(BackupCrypto.CHUNK * 3)
        val blob = seal(data)
        val flipped = blob.copyOf().also { it[it.size - 40] = (it[it.size - 40].toInt() xor 1).toByte() }
        fails<BackupCorruptedException> { open(flipped) }
        // Dropping the final block leaves complete non-final blocks: must not be accepted as a shorter backup.
        val lastBlockStart = blob.size - 20 // final block of a multiple-of-CHUNK stream is empty: 4-byte length + 16-byte tag
        fails<BackupCorruptedException> { open(blob.copyOf(lastBlockStart)) }
        fails<BackupCorruptedException> { open(blob.copyOf(blob.size - 7)) }
        fails<BackupCorruptedException> { open(blob + byteArrayOf(1, 2, 3)) }
        val header = blob.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() } // iteration count byte
        fails<java.io.IOException> { open(header) }
    }

    @Test fun passwordRules() {
        assertNotNull(BackupCrypto.validatePassword("short1".toCharArray()))
        assertNotNull(BackupCrypto.validatePassword("onlyletterslong".toCharArray()))
        assertNull(BackupCrypto.validatePassword("clinic-2026-backup".toCharArray()))
        assertEquals(10, BackupCrypto.MIN_PASSWORD)
    }
}
