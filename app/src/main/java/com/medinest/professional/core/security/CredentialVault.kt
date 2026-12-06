package com.medinest.professional.core.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Identifies one secret: the clinic, the owning account (null = clinic-wide, e.g. the clinic gateway token) and the
 * provider. The same fields are bound to the ciphertext as associated data, so a secret copied to another clinic's,
 * account's or provider's slot fails to decrypt.
 */
data class CredentialRef(val clinicId: String, val ownerId: String?, val provider: String, val name: String = "api_key") {
    internal val associatedData: ByteArray get() = listOf("medinest-credential-v1", clinicId, ownerId.orEmpty(), provider, name).joinToString("\u001F").toByteArray()
    internal val fileName: String get() = MessageDigest.getInstance("SHA-256").digest(associatedData).joinToString("") { "%02x".format(it) } + ".cred"
}

/** API keys and gateway tokens. Never in Room, plain DataStore, logs, backups or exports. */
interface CredentialStore {
    fun put(ref: CredentialRef, secret: String)
    fun get(ref: CredentialRef): String?
    fun delete(ref: CredentialRef)
    fun has(ref: CredentialRef): Boolean = get(ref) != null
}

object Credentials {
    /** For display only: first 6 and last 4 characters. */
    fun mask(secret: String?): String = when {
        secret.isNullOrEmpty() -> ""
        secret.length <= 12 -> "•".repeat(secret.length)
        else -> secret.take(6) + "…" + secret.takeLast(4)
    }
}

/**
 * Google Tink AES-256-GCM with the keyset wrapped by an Android Keystore master key. Ciphertexts live in no-backup
 * storage (app backup is disabled as well).
 *
 * A key in use is decrypted in app memory, so this protects keys at rest and from other apps. It cannot protect them on a
 * compromised (rooted) device. Clinics that need more should use the clinic gateway, where provider keys never reach phones.
 */
@Singleton
class TinkCredentialVault @Inject constructor(@ApplicationContext private val context: Context) : CredentialStore {
    private val dir: File get() = File(context.noBackupFilesDir, "vault").apply { mkdirs() }

    private val aead: Aead by lazy {
        AeadConfig.register()
        @Suppress("DEPRECATION")
        AndroidKeysetManager.Builder()
            .withSharedPref(context, "medinest_vault_keyset", "medinest_vault")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://medinest_vault_master")
            .build().keysetHandle.getPrimitive(Aead::class.java)
    }

    @Synchronized override fun put(ref: CredentialRef, secret: String) {
        require(secret.isNotBlank()) { "Empty secret" }
        val f = File(dir, ref.fileName)
        val tmp = File(dir, ref.fileName + ".tmp")
        tmp.writeBytes(aead.encrypt(secret.trim().toByteArray(), ref.associatedData))
        if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) { "Could not store the credential" } }
    }

    override fun get(ref: CredentialRef): String? {
        val f = File(dir, ref.fileName)
        if (!f.exists()) return null
        return runCatching { String(aead.decrypt(f.readBytes(), ref.associatedData)) }.getOrNull()
    }

    @Synchronized override fun delete(ref: CredentialRef) { File(dir, ref.fileName).delete() }
}
