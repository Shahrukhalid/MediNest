package com.medinest.professional.core.cloud

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class DriveBackupFile(val id: String, val name: String, val sizeBytes: Long, val modifiedAt: Instant)
data class DriveAccount(val email: String, val displayName: String?)

class DriveException(message: String, val status: Int = 0) : IOException(message)

/**
 * Google Drive REST v3 limited to the app's private `appDataFolder` (scope drive.appdata):
 * MediNest can only see files it created, and the user's other Drive files stay invisible to it.
 * Files uploaded here are encrypted MediNest backups; Google only ever stores ciphertext.
 */
@Singleton
class DriveBackupClient internal constructor(
    private val http: OkHttpClient,
    private val api: HttpUrl,
    private val upload: HttpUrl,
) {
    @Inject constructor() : this(
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).build(),
        "https://www.googleapis.com/drive/v3/".toHttpUrl(),
        "https://www.googleapis.com/upload/drive/v3/".toHttpUrl(),
    )

    private fun req(token: String, url: HttpUrl) = Request.Builder().url(url).header("Authorization", "Bearer $token")

    private fun <T> call(request: Request, parse: (String) -> T): T =
        http.newCall(request).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw DriveException(errorMessage(r.code, body), r.code)
            parse(body)
        }

    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull().orEmpty()
        return when (code) {
            401 -> "Google sign-in expired. Connect Google Drive again."
            403 -> "Google Drive refused the request${if (detail.isNotBlank()) ": $detail" else ""}"
            404 -> "The backup was not found on Google Drive."
            else -> "Google Drive error $code${if (detail.isNotBlank()) ": $detail" else ""}"
        }
    }

    fun account(token: String): DriveAccount {
        val url = api.newBuilder().addPathSegment("about").addQueryParameter("fields", "user(emailAddress,displayName)").build()
        return call(req(token, url).get().build()) { body ->
            val u = JSONObject(body).getJSONObject("user")
            DriveAccount(u.getString("emailAddress"), u.optString("displayName").takeIf { it.isNotBlank() })
        }
    }

    fun list(token: String): List<DriveBackupFile> {
        val url = api.newBuilder().addPathSegment("files")
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("fields", "files(id,name,size,modifiedTime)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "50")
            .build()
        return call(req(token, url).get().build()) { body ->
            val arr = JSONObject(body).optJSONArray("files")
            (0 until (arr?.length() ?: 0)).map { i ->
                val f = arr!!.getJSONObject(i)
                DriveBackupFile(f.getString("id"), f.getString("name"), f.optString("size").toLongOrNull() ?: 0L, runCatching { Instant.parse(f.getString("modifiedTime")) }.getOrDefault(Instant.EPOCH))
            }
        }
    }

    /** Resumable upload so large backups (with documents) don't need to fit in memory. */
    fun upload(token: String, file: File, name: String): DriveBackupFile {
        require(name.isNotBlank() && '/' !in name) { "Invalid file name" }
        val start = upload.newBuilder().addPathSegment("files")
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("fields", "id,name,size,modifiedTime")
            .build()
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder")).toString()
        val session = http.newCall(
            req(token, start)
                .header("X-Upload-Content-Type", OCTET)
                .header("X-Upload-Content-Length", file.length().toString())
                .post(meta.toRequestBody(JSON_TYPE)).build(),
        ).execute().use { r ->
            if (!r.isSuccessful) throw DriveException(errorMessage(r.code, r.body?.string().orEmpty()), r.code)
            r.header("Location") ?: throw DriveException("Google Drive did not return an upload address")
        }
        return call(req(token, session.toHttpUrl()).put(file.asRequestBody(OCTET.toMediaType())).build()) { body ->
            val f = JSONObject(body)
            DriveBackupFile(f.getString("id"), f.getString("name"), f.optString("size").toLongOrNull() ?: file.length(), runCatching { Instant.parse(f.getString("modifiedTime")) }.getOrDefault(Instant.now()))
        }
    }

    fun download(token: String, fileId: String, dest: File) {
        val url = api.newBuilder().addPathSegment("files").addPathSegment(fileId).addQueryParameter("alt", "media").build()
        http.newCall(req(token, url).get().build()).execute().use { r ->
            if (!r.isSuccessful) throw DriveException(errorMessage(r.code, r.body?.string().orEmpty()), r.code)
            val body = r.body ?: throw DriveException("Empty download")
            dest.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
    }

    fun delete(token: String, fileId: String) {
        val url = api.newBuilder().addPathSegment("files").addPathSegment(fileId).build()
        http.newCall(req(token, url).delete().build()).execute().use { r ->
            if (!r.isSuccessful && r.code != 404) throw DriveException(errorMessage(r.code, r.body?.string().orEmpty()), r.code)
        }
    }

    private companion object {
        const val OCTET = "application/octet-stream"
        val JSON_TYPE = "application/json; charset=UTF-8".toMediaType()
    }
}
