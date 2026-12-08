package com.medinest.professional.core.files

import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.OutputStream

/**
 * Writes an export (CSV, FHIR JSON) as a single entry inside a password-protected ZIP using
 * WinZip AES-256, so the file is unreadable without the password yet opens in 7-Zip, WinZip,
 * Keka or the Files app on most phones. The password is never stored; the caller clears it.
 */
object ProtectedExport {
    const val MIME = "application/zip"

    fun write(out: OutputStream, entryName: String, content: ByteArray, password: CharArray) {
        require(entryName.isNotBlank() && '/' !in entryName && '\\' !in entryName) { "Invalid entry name" }
        val params = ZipParameters().apply {
            compressionMethod = CompressionMethod.DEFLATE
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            fileNameInZip = entryName
        }
        // Do not close the caller's stream twice: ZipOutputStream.close() finishes the archive and closes [out].
        ZipOutputStream(out, password).use { zip ->
            zip.putNextEntry(params)
            zip.write(content)
            zip.closeEntry()
        }
    }

    /** File name for the picker: the plain name with `.zip` appended (e.g. `patients.csv.zip`). */
    fun fileName(plainName: String) = "$plainName.zip"
}
