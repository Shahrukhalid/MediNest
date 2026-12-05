package com.medinest.professional.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medinest.professional.core.model.AiSettings
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.DataKeyProvider
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Encrypted small-secret storage (AES-GCM with the Keystore-wrapped data key); never backed up. */
@Singleton
class SecretStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keys: DataKeyProvider,
) {
    private fun file(name: String) = File(context.noBackupFilesDir, "secret_$name.bin")

    fun put(name: String, value: String?) {
        val f = file(name)
        if (value.isNullOrEmpty()) { f.delete(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        c.init(Cipher.ENCRYPT_MODE, keys.dataKey(), GCMParameterSpec(128, iv))
        f.writeBytes(iv + c.doFinal(value.toByteArray()))
    }

    fun get(name: String): String? {
        val f = file(name)
        if (!f.exists()) return null
        val b = f.readBytes()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keys.dataKey(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        return String(c.doFinal(b, 12, b.size - 12))
    }
}

/** Interface so repositories can be tested without Android storage. */
interface AiSettingsSource {
    val settings: Flow<AiSettings>
    suspend fun current(): AiSettings
    fun token(): String?
}

/** AI configuration. AI is OFF by default and only administrators (CONFIGURE_AI) can change it. */
@Singleton
class AiSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val secrets: SecretStore,
    private val sessions: SessionManager,
) : AiSettingsSource {
    override val settings: Flow<AiSettings> = dataStore.data.map { p ->
        AiSettings(
            enabled = p[ENABLED] == true,
            baseUrl = p[URL].orEmpty(),
            model = p[MODEL].orEmpty(),
            fallbackModels = p[FALLBACKS].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
            hasToken = runCatching { secrets.get(TOKEN) != null }.getOrDefault(false),
        )
    }

    override suspend fun current(): AiSettings = settings.first()
    override fun token(): String? = runCatching { secrets.get(TOKEN) }.getOrNull()

    suspend fun save(enabled: Boolean, baseUrl: String, model: String, fallbacks: List<String>, newToken: String?) {
        sessions.require(Permission.CONFIGURE_AI)
        val url = baseUrl.trim().trimEnd('/')
        if (url.isNotEmpty() && !Regex("^https://[^\\s/]+(/[^\\s]*)?$").matches(url)) throw ValidationException("baseUrl", "Use an https:// address")
        if (enabled && url.isEmpty()) throw ValidationException("baseUrl", "Enter the proxy address to enable AI")
        newToken?.trim()?.takeIf { it.isNotEmpty() }?.let { secrets.put(TOKEN, it) }
        if (enabled && token() == null) throw ValidationException("token", "Enter the proxy access token")
        dataStore.edit {
            it[ENABLED] = enabled
            it[URL] = url
            it[MODEL] = model.trim()
            it[FALLBACKS] = fallbacks.joinToString(",") { f -> f.trim() }
        }
    }

    suspend fun clearToken() {
        sessions.require(Permission.CONFIGURE_AI)
        secrets.put(TOKEN, null)
        dataStore.edit { it[ENABLED] = false }
    }

    private companion object {
        val ENABLED = booleanPreferencesKey("ai_enabled")
        val URL = stringPreferencesKey("ai_base_url")
        val MODEL = stringPreferencesKey("ai_model")
        val FALLBACKS = stringPreferencesKey("ai_fallbacks")
        const val TOKEN = "ai_proxy_token"
    }
}
