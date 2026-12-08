package com.medinest.professional.core.files

import net.lingala.zip4j.io.inputstream.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProtectedExportTest {
    private val content = "patient_id,full_name\nMN-000001,Test Patient\n".toByteArray()

    private fun export(pw: String): ByteArray =
        ByteArrayOutputStream().also { ProtectedExport.write(it, "patients.csv", content, pw.toCharArray()) }.toByteArray()

    @Test
    fun roundTripsWithCorrectPassword() {
        val zip = export("secret-123")
        ZipInputStream(ByteArrayInputStream(zip), "secret-123".toCharArray()).use { zin ->
            val entry = zin.nextEntry
            assertEquals("patients.csv", entry.fileName)
            assertArrayEquals(content, zin.readBytes())
        }
    }

    @Test
    fun plaintextIsNotVisibleInTheFile() {
        val zip = String(export("secret-123"), Charsets.ISO_8859_1)
        assertFalse(zip.contains("Test Patient"))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val zip = export("secret-123")
        try {
            ZipInputStream(ByteArrayInputStream(zip), "wrong-pass-1".toCharArray()).use { zin ->
                zin.nextEntry
                zin.readBytes()
            }
            fail("Expected wrong password to fail")
        } catch (_: Exception) { }
    }
}
