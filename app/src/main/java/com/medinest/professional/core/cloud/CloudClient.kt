package com.medinest.professional.core.cloud

import android.os.Build
import android.util.Base64
import com.medinest.professional.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A signed-in MediNest Cloud account. Tokens are short-lived; the refresh token is kept encrypted on the device. */
data class CloudSession(val uid: String, val email: String, val idToken: String, val refreshToken: String, val expiresAt: Long)

/** One encrypted snapshot of a workspace stored in MediNest Cloud. */
data class CloudSnapshot(val id: String, val createdAt: Instant, val sizeBytes: Long, val chunks: Int, val device: String)

class CloudException(message: String, val code: String? = null) : IOException(message)

/**
 * MediNest Cloud over plain HTTPS: Firebase Authentication (email and password) and Cloud Firestore in Doha.
 *
 * Only ciphertext is uploaded: a snapshot is the same AES-256 encrypted backup file as a local or Drive backup, cut
 * into chunks under Firestore's 1 MiB document limit. Firestore security rules let each account read and write only
 * `users/{its uid}/…`, and the encryption password never leaves the phone.
 */
@Singleton
class CloudClient internal constructor(
    private val http: OkHttpClient,
    private val apiKey: String,
    private val projectId: String,
    private val authApi: HttpUrl,
    private val tokenApi: HttpUrl,
    private val firestoreApi: HttpUrl,
) {
    @Inject constructor(@dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context) : this(
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS)
            .addInterceptor(androidAppHeaders(context)).build(),
        BuildConfig.CLOUD_API_KEY,
        BuildConfig.CLOUD_PROJECT_ID,
        "https://identitytoolkit.googleapis.com/v1/".toHttpUrl(),
        "https://securetoken.googleapis.com/v1/token".toHttpUrl(),
        "https://firestore.googleapis.com/v1/".toHttpUrl(),
    )

    val configured: Boolean get() = apiKey.isNotBlank() && projectId.isNotBlank()

    private val json = "application/json; charset=utf-8".toMediaType()

    // ---------------- Authentication ----------------

    fun signUp(email: String, password: String): CloudSession = authCall("accounts:signUp", email, password)

    fun signIn(email: String, password: String): CloudSession = authCall("accounts:signInWithPassword", email, password)

    /** Signs in, or creates the account on first use, with a Google ID token from Credential Manager. */
    fun signInWithGoogle(googleIdToken: String): CloudSession {
        requireConfigured()
        val url = authApi.newBuilder().addPathSegments("accounts:signInWithIdp").addQueryParameter("key", apiKey).build()
        val body = JSONObject()
            .put("postBody", "id_token=" + java.net.URLEncoder.encode(googleIdToken, "UTF-8") + "&providerId=google.com")
            .put("requestUri", "http://localhost")
            .put("returnSecureToken", true)
            .put("returnIdpCredential", true)
        val r = post(url, body)
        if (r.optBoolean("needConfirmation")) throw CloudException("This email already has a MediNest Cloud password account. Sign in with email and password.")
        return CloudSession(
            uid = r.getString("localId"),
            email = r.optString("email"),
            idToken = r.getString("idToken"),
            refreshToken = r.getString("refreshToken"),
            expiresAt = System.currentTimeMillis() + r.optString("expiresIn", "3600").toLong() * 1000 - 60_000,
        )
    }

    fun sendPasswordReset(email: String) {
        val body = JSONObject().put("requestType", "PASSWORD_RESET").put("email", email.trim())
        post(authApi.newBuilder().addPathSegments("accounts:sendOobCode").addQueryParameter("key", apiKey).build(), body)
    }

    /** Exchanges the stored refresh token for a fresh ID token. */
    fun refresh(s: CloudSession): CloudSession {
        val url = tokenApi.newBuilder().addQueryParameter("key", apiKey).build()
        val form = "grant_type=refresh_token&refresh_token=" + java.net.URLEncoder.encode(s.refreshToken, "UTF-8")
        val r = execute(Request.Builder().url(url).post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType())).build())
        return s.copy(
            idToken = r.getString("id_token"),
            refreshToken = r.optString("refresh_token", s.refreshToken),
            expiresAt = System.currentTimeMillis() + r.optString("expires_in", "3600").toLong() * 1000 - 60_000,
        )
    }

    /** Permanently deletes the account (its snapshots must be deleted first). */
    fun deleteAccount(s: CloudSession) {
        post(authApi.newBuilder().addPathSegments("accounts:delete").addQueryParameter("key", apiKey).build(), JSONObject().put("idToken", s.idToken))
    }

    private fun authCall(path: String, email: String, password: String): CloudSession {
        requireConfigured()
        val url = authApi.newBuilder().addPathSegments(path).addQueryParameter("key", apiKey).build()
        val r = post(url, JSONObject().put("email", email.trim()).put("password", password).put("returnSecureToken", true))
        return CloudSession(
            uid = r.getString("localId"),
            email = r.optString("email", email.trim()),
            idToken = r.getString("idToken"),
            refreshToken = r.getString("refreshToken"),
            expiresAt = System.currentTimeMillis() + r.optString("expiresIn", "3600").toLong() * 1000 - 60_000,
        )
    }

    // ---------------- Snapshots (Firestore) ----------------

    private fun docs(): HttpUrl.Builder = firestoreApi.newBuilder()
        .addPathSegments("projects/$projectId/databases/(default)/documents")

    private fun snapshotsUrl(uid: String) = docs().addPathSegments("users/$uid/snapshots")

    fun listSnapshots(s: CloudSession, limit: Int = 10): List<CloudSnapshot> {
        val url = snapshotsUrl(s.uid).addQueryParameter("orderBy", "createdAt desc").addQueryParameter("pageSize", limit.toString()).build()
        val r = execute(authed(s, url).get().build())
        val arr = r.optJSONArray("documents") ?: return emptyList()
        // A record that is incomplete or malformed is skipped rather than breaking the whole list.
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val d = arr.getJSONObject(i)
                val f = d.getJSONObject("fields")
                CloudSnapshot(
                    id = d.getString("name").substringAfterLast('/'),
                    createdAt = Instant.parse(f.getJSONObject("createdAt").getString("timestampValue")),
                    sizeBytes = f.getJSONObject("size").getString("integerValue").toLong(),
                    chunks = f.getJSONObject("chunks").getString("integerValue").toInt(),
                    device = f.optJSONObject("device")?.optString("stringValue").orEmpty(),
                )
            }.getOrNull()
        }
    }

    /**
     * Uploads chunks first and the snapshot record last, so a half-finished upload is never listed (and therefore
     * never restored). Reads [file] one chunk at a time, so large backups never sit in memory whole.
     */
    fun uploadSnapshot(s: CloudSession, id: String, file: java.io.File, device: String): CloudSnapshot {
        val size = file.length()
        var count = 0
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(CHUNK)
            do {
                val n = input.readNBytesCompat(buf)
                if (n <= 0 && count > 0) break
                val url = snapshotsUrl(s.uid).addPathSegment(id).addPathSegment("chunks").addPathSegment(count.toString()).build()
                val body = JSONObject().put("fields", JSONObject().put("data", JSONObject().put("bytesValue", Base64.encodeToString(buf, 0, n.coerceAtLeast(0), Base64.NO_WRAP))))
                execute(authed(s, url).patch(body.toString().toRequestBody(json)).build())
                count++
            } while (n == CHUNK)
        }
        val now = Instant.now()
        val meta = JSONObject().put(
            "fields",
            JSONObject()
                .put("createdAt", JSONObject().put("timestampValue", now.toString()))
                .put("size", JSONObject().put("integerValue", size.toString()))
                .put("chunks", JSONObject().put("integerValue", count.toString()))
                .put("device", JSONObject().put("stringValue", device.take(80)))
                .put("format", JSONObject().put("stringValue", "mnbackup-v1")),
        )
        execute(authed(s, snapshotsUrl(s.uid).addPathSegment(id).build()).patch(meta.toString().toRequestBody(json)).build())
        return CloudSnapshot(id, now, size, count, device)
    }

    /** Downloads a snapshot chunk by chunk straight into [target]; checks the final size. */
    fun downloadSnapshot(s: CloudSession, snap: CloudSnapshot, target: java.io.File) {
        target.outputStream().buffered().use { out ->
            for (i in 0 until snap.chunks) {
                val url = snapshotsUrl(s.uid).addPathSegment(snap.id).addPathSegment("chunks").addPathSegment(i.toString()).build()
                val r = execute(authed(s, url).get().build())
                out.write(Base64.decode(r.getJSONObject("fields").getJSONObject("data").getString("bytesValue"), Base64.DEFAULT))
            }
        }
        if (target.length() != snap.sizeBytes) {
            target.delete()
            throw CloudException("The cloud copy is incomplete. Try again, or restore an older copy.")
        }
    }

    /**
     * Deletes the chunks, then the record. If any chunk can't be deleted the record is kept, so the snapshot stays
     * listed and the next clean-up tries again; nothing is left orphaned and unreachable.
     */
    fun deleteSnapshot(s: CloudSession, snap: CloudSnapshot) {
        for (i in 0 until snap.chunks) {
            val url = snapshotsUrl(s.uid).addPathSegment(snap.id).addPathSegment("chunks").addPathSegment(i.toString()).build()
            try { execute(authed(s, url).delete().build()) } catch (e: CloudException) { if (e.code != "404") throw e }
        }
        execute(authed(s, snapshotsUrl(s.uid).addPathSegment(snap.id).build()).delete().build())
    }

    // ---------------- HTTP ----------------

    private fun requireConfigured() {
        if (!configured) throw CloudException("MediNest Cloud is not set up in this build yet.")
    }

    private fun authed(s: CloudSession, url: HttpUrl) = Request.Builder().url(url).header("Authorization", "Bearer ${s.idToken}")

    private fun post(url: HttpUrl, body: JSONObject): JSONObject =
        execute(Request.Builder().url(url).post(body.toString().toRequestBody(json)).build())

    private fun execute(request: Request): JSONObject {
        requireConfigured()
        val response = try { http.newCall(request).execute() } catch (e: UnknownHostException) {
            throw CloudException("No internet connection. Check Wi-Fi or mobile data, then try again.")
        }
        response.use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw error(r.code, text)
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun error(code: Int, body: String): CloudException {
        val err = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val raw = err?.optString("message").orEmpty().ifBlank { (err?.opt("errors") as? JSONArray)?.optJSONObject(0)?.optString("message").orEmpty() }
        val key = raw.substringBefore(' ').substringBefore(':')
        val message = when (key) {
            "EMAIL_EXISTS" -> "An account with this email already exists. Sign in instead."
            "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS" -> "Wrong email or password."
            "USER_DISABLED" -> "This account has been disabled."
            "TOO_MANY_ATTEMPTS_TRY_LATER" -> "Too many attempts. Wait a few minutes and try again."
            "WEAK_PASSWORD" -> "Choose a stronger password (at least 8 characters)."
            "INVALID_EMAIL" -> "Enter a valid email address."
            "OPERATION_NOT_ALLOWED" -> "Email sign-in is not turned on for MediNest Cloud yet."
            "TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN", "USER_NOT_FOUND", "INVALID_ID_TOKEN" -> "Your cloud sign-in expired. Sign in again."
            else -> when (code) {
                401, 403 -> "MediNest Cloud refused access. Sign in again."
                404 -> "Nothing found in MediNest Cloud."
                429 -> "MediNest Cloud is busy. Try again in a minute."
                else -> "MediNest Cloud error $code${if (raw.isNotBlank()) ": $raw" else ""}"
            }
        }
        return CloudException(message, key.ifBlank { code.toString() })
    }

    companion object {
        /** Fills [buf] as far as the stream allows (InputStream.readNBytes needs API 33). */
        private fun java.io.InputStream.readNBytesCompat(buf: ByteArray): Int {
            var total = 0
            while (total < buf.size) {
                val n = read(buf, total, buf.size - total)
                if (n < 0) break
                total += n
            }
            return total
        }

        /**
         * The Firebase API key is restricted to this Android app; Google checks these two headers on REST calls to
         * confirm the request comes from the signed MediNest app.
         */
        fun androidAppHeaders(context: android.content.Context): okhttp3.Interceptor {
            val pkg = context.packageName
            val cert = runCatching { signingSha1(context) }.getOrNull()
            return okhttp3.Interceptor { chain ->
                val b = chain.request().newBuilder().header("X-Android-Package", pkg)
                if (cert != null) b.header("X-Android-Cert", cert)
                chain.proceed(b.build())
            }
        }

        @Suppress("DEPRECATION")
        private fun signingSha1(context: android.content.Context): String? {
            val pm = context.packageManager
            val sig = if (Build.VERSION.SDK_INT >= 28) {
                pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.firstOrNull()
            } else {
                pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
            } ?: return null
            return java.security.MessageDigest.getInstance("SHA-1").digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
        }

        /** Raw bytes per chunk; base64 in transit, stored as bytes, well under the 1 MiB document limit. */
        const val CHUNK = 700 * 1024
    }
}
