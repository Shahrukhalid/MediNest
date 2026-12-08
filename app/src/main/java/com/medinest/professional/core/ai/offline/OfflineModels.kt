package com.medinest.professional.core.ai.offline

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Offline medical AI model management (AI Hub brief, Phase G).
 *
 * The model is never bundled in the APK (MedGemma 2 E4B is about 4.7 GB, above Play's 1.5 GB AI-pack limit). The
 * administrator provides the file:
 *  - a direct HTTPS link (own server, or a Hugging Face "resolve" link with a personal access token after accepting the
 *    model's licence), downloaded inside the app with resume support, or
 *  - a file already on the phone, imported through the system file picker.
 * Every install is checked against a SHA-256 checksum before it is used: the one the admin enters, or the one Hugging
 * Face publishes for the file (X-Linked-Etag of LFS files). Unverifiable files are refused.
 */
object OfflineModelSpec {
    const val ID = "medgemma-2-e4b-it"
    const val NAME = "MedGemma 2 E4B (instruction-tuned, LiteRT-LM)"
    const val FILE_EXT = ".litertlm"
    /** Published bundle size, used only for the storage check before the server reports the real size. */
    const val APPROX_BYTES = 4_690_000_000L
}

/**
 * Models the app knows how to describe and gate. Only one is installed at a time (one storage slot). The catalogue
 * never bundles or hosts a file; [presetUrl] is only filled in where the public file location has been checked.
 */
data class OfflineModel(
    val id: String,
    val name: String,
    /** True only for models tuned on medical data. */
    val medical: Boolean,
    val minRamGb: Double,
    val recommendedRamGb: Double,
    val approxBytes: Long,
    val licence: String,
    val presetUrl: String? = null,
    /** Storage slot: the chat model and the search (embedding) model are installed side by side. */
    val slot: String = ModelStore.CHAT,
)

object OfflineModels {
    val MEDGEMMA = OfflineModel(OfflineModelSpec.ID, "MedGemma 2 E4B", medical = true, minRamGb = 7.2, recommendedRamGb = 11.0,
        approxBytes = OfflineModelSpec.APPROX_BYTES, licence = "Health AI Developer Foundations terms")
    /** Lighter fallback for 6–8 GB phones: Gemma 4 E2B, a general model (not medically tuned), Apache 2.0. */
    val GEMMA_E2B = OfflineModel("gemma-4-e2b-it", "Gemma 4 E2B (general, lighter)", medical = false, minRamGb = 5.5, recommendedRamGb = 7.2,
        approxBytes = 2_600_000_000L, licence = "Apache 2.0",
        presetUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm")
    /**
     * Lite option for phones with about 4 GB of memory: Gemma 3 1B (int4, 584 MB), general and not medically tuned.
     * Good for summaries and drafting; weaker at clinical reasoning. Gated on Hugging Face: the downloading account
     * must accept the Gemma licence once and use its access token.
     */
    val GEMMA3_1B = OfflineModel("gemma-3-1b-it", "Gemma 3 1B Lite (general, fastest)", medical = false, minRamGb = 3.0, recommendedRamGb = 4.0,
        approxBytes = 584_000_000L, licence = "Gemma terms of use (accept on Hugging Face)",
        presetUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.litertlm")
    /** Turns record text into vectors for on-device search (Phase H). Not a chat model. */
    val EMBEDDER = OfflineModel("embeddinggemma-2", "EmbeddingGemma 2 (record search)", medical = false, minRamGb = 3.5, recommendedRamGb = 5.5,
        approxBytes = 1_000_000_000L, licence = "Gemma terms of use",
        presetUrl = "https://huggingface.co/litert-community/embeddinggemma-2-740m-litert-lm/resolve/main/embeddinggemma-2-740m.litertlm",
        slot = ModelStore.SEARCH)
    /** Chat models, in order of preference. */
    val all = listOf(MEDGEMMA, GEMMA_E2B, GEMMA3_1B)
    fun byId(id: String?): OfflineModel? = (all + EMBEDDER).firstOrNull { it.id == id }
}

// ----------------------------------------------------------------------------------------------- device capability

enum class DeviceTier { RECOMMENDED, MINIMUM, UNSUPPORTED }

data class DeviceCapabilities(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val abis: List<String>,
    val freeStorageBytes: Long,
    val thermalStatus: Int?,
    val lowRamDevice: Boolean,
) {
    val arm64: Boolean get() = abis.any { it == "arm64-v8a" }
    val totalRamGb: Double get() = totalRamBytes / 1_073_741_824.0

    /**
     * The policy from the brief: 8 GB is the app minimum, 12 GB or more is recommended for MedGemma. Phones report a
     * little less than their marketed RAM, hence the 7.2 / 11 GB thresholds. This is a gate, not a performance promise:
     * real speed must be benchmarked on real devices.
     */
    val tier: DeviceTier get() = tierFor(OfflineModels.MEDGEMMA)

    fun tierFor(model: OfflineModel): DeviceTier = when {
        !arm64 || lowRamDevice || totalRamGb < model.minRamGb -> DeviceTier.UNSUPPORTED
        totalRamGb < model.recommendedRamGb -> DeviceTier.MINIMUM
        else -> DeviceTier.RECOMMENDED
    }

    /** MedGemma where recommended; otherwise Gemma E2B; then MedGemma's minimum; then the 1B Lite model. */
    fun recommendedModel(): OfflineModel? = when {
        tierFor(OfflineModels.MEDGEMMA) == DeviceTier.RECOMMENDED -> OfflineModels.MEDGEMMA
        tierFor(OfflineModels.GEMMA_E2B) == DeviceTier.RECOMMENDED -> OfflineModels.GEMMA_E2B
        tierFor(OfflineModels.MEDGEMMA) != DeviceTier.UNSUPPORTED -> OfflineModels.MEDGEMMA
        tierFor(OfflineModels.GEMMA_E2B) != DeviceTier.UNSUPPORTED -> OfflineModels.GEMMA_E2B
        // Phones with about 4–6 GB: the Lite model still gives them private, offline AI.
        tierFor(OfflineModels.GEMMA3_1B) != DeviceTier.UNSUPPORTED -> OfflineModels.GEMMA3_1B
        else -> null
    }

    val anySupported: Boolean get() = OfflineModels.all.any { tierFor(it) != DeviceTier.UNSUPPORTED }

    /** Android thermal status SEVERE (3) or worse means heavy work should not start. */
    val tooHot: Boolean get() = (thermalStatus ?: 0) >= 3

    fun hasRoomFor(bytes: Long): Boolean = freeStorageBytes > bytes + 500_000_000L // keep 500 MB free for the system

    companion object {
        fun read(context: Context): DeviceCapabilities {
            val am = context.getSystemService(ActivityManager::class.java)
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val thermal = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(PowerManager::class.java)?.currentThermalStatus else null
            return DeviceCapabilities(mi.totalMem, mi.availMem, Build.SUPPORTED_ABIS.toList(), StatFs(context.filesDir.path).availableBytes, thermal, am.isLowRamDevice)
        }
    }
}

// ----------------------------------------------------------------------------------------------- install record

data class InstalledModel(val id: String, val fileName: String, val sizeBytes: Long, val sha256: String, val source: String, val installedAt: Long) {
    fun toJson(): String = JSONObject().put("id", id).put("file", fileName).put("size", sizeBytes).put("sha256", sha256)
        .put("source", source).put("installedAt", installedAt).toString()

    companion object {
        fun fromJson(raw: String): InstalledModel? = runCatching {
            val j = JSONObject(raw)
            InstalledModel(j.getString("id"), j.getString("file"), j.getLong("size"), j.getString("sha256"), j.getString("source"), j.getLong("installedAt"))
        }.getOrNull()
    }
}

/** Files live in app-private, no-backup storage: `noBackupFilesDir/models`. One slot; the manifest records which model it holds. */
class ModelStore(root: File, val slot: String = CHAT) {
    val dir: File = File(root, "models").apply { mkdirs() }
    /** The chat slot keeps its original file names so earlier installs stay valid. */
    private val base = if (slot == CHAT) OfflineModelSpec.ID else slot
    val partFile: File get() = File(dir, base + OfflineModelSpec.FILE_EXT + ".part")
    val modelFile: File get() = File(dir, base + OfflineModelSpec.FILE_EXT)
    private val manifest: File get() = File(dir, "$base.json")

    fun installed(): InstalledModel? = manifest.takeIf { it.exists() && modelFile.exists() }?.let { InstalledModel.fromJson(it.readText()) }

    fun commit(verified: File, record: InstalledModel) {
        modelFile.delete()
        if (!verified.renameTo(modelFile)) { verified.copyTo(modelFile, overwrite = true); verified.delete() }
        manifest.writeText(record.toJson())
    }

    fun remove() { modelFile.delete(); partFile.delete(); manifest.delete() }

    companion object {
        const val CHAT = "chat"
        const val SEARCH = "embedder"
    }
}

// ----------------------------------------------------------------------------------------------- download + verify

object Checksums {
    private val SHA = Regex("^[0-9a-fA-F]{64}$")

    /** Accepts a bare hex digest or "sha256:<hex>", quotes stripped. Returns lowercase hex or null. */
    fun normalize(raw: String?): String? = raw?.trim()?.trim('"')?.removePrefix("sha256:")?.lowercase()?.takeIf { SHA.matches(it) }

    fun sha256(file: File, onProgress: (Long) -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var done = 0L
        file.inputStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n); done += n; onProgress(done) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

data class RemoteFileInfo(val sizeBytes: Long?, val publishedSha256: String?, val acceptsRanges: Boolean)

class ModelDownloadException(message: String) : IOException(message)

/**
 * Resumable HTTPS download. The token, if any, is sent only as an Authorization header on the first host; OkHttp drops it
 * on redirects to another host (Hugging Face redirects to its CDN with a signed URL).
 */
class ModelDownloader(private val client: OkHttpClient = DEFAULT) {
    private fun req(url: HttpUrl, token: String?) = Request.Builder().url(url).header("User-Agent", "MediNest-Professional")
        .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }

    private fun failFor(code: Int): Nothing = throw when (code) {
        401, 403 -> ModelDownloadException("The server refused access ($code). For Hugging Face, accept the model licence and use a valid access token.")
        404 -> ModelDownloadException("File not found (404). Check the link.")
        else -> ModelDownloadException("The server returned an error ($code).")
    }

    /** HEAD request: size, Hugging Face's published SHA-256 (X-Linked-Etag) and range support. */
    suspend fun probe(url: HttpUrl, token: String?): RemoteFileInfo = withContext(Dispatchers.IO) {
        try {
            client.newCall(req(url, token).head().build()).execute().use { r ->
                if (!r.isSuccessful) failFor(r.code)
                val size = (r.header("X-Linked-Size") ?: r.header("Content-Length"))?.toLongOrNull()
                val sha = Checksums.normalize(r.header("X-Linked-Etag"))
                RemoteFileInfo(size, sha, r.header("Accept-Ranges")?.contains("bytes") == true)
            }
        } catch (e: ModelDownloadException) { throw e } catch (e: IOException) { throw ModelDownloadException("Network error: ${e.message}") }
    }

    /**
     * Downloads into [part], resuming from its current length when the server supports ranges. Returns the final size.
     * Cancelling the coroutine stops the transfer and keeps the partial file for a later resume.
     */
    suspend fun download(url: HttpUrl, token: String?, part: File, onProgress: (done: Long, total: Long?) -> Unit): Long = withContext(Dispatchers.IO) {
        val start = if (part.exists()) part.length() else 0L
        val request = req(url, token).apply { if (start > 0) header("Range", "bytes=$start-") }.get().build()
        try {
            client.newCall(request).execute().use { r ->
                if (r.code == 416 && start > 0) return@withContext start // already complete
                if (!r.isSuccessful) failFor(r.code)
                val resumed = r.code == 206
                val offset = if (resumed) start else 0L
                val total = if (resumed) r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() else r.body?.contentLength()?.takeIf { it > 0 }
                val body = r.body ?: throw ModelDownloadException("Empty response")
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(offset); out.seek(offset) // a 200 response restarts from zero
                    val buf = ByteArray(1 shl 16)
                    var done = offset
                    var last = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (done - last > 4_000_000) { onProgress(done, total); last = done }
                        }
                    }
                    onProgress(done, total)
                    if (total != null && done != total) throw ModelDownloadException("Download incomplete ($done of $total bytes); it will resume.")
                    done
                }
            }
        } catch (e: ModelDownloadException) { throw e } catch (e: IOException) { throw ModelDownloadException("Network error: ${e.message}") }
    }

    companion object {
        val DEFAULT: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    }
}

/** Verifies [file] against [expected] SHA-256; a mismatch deletes it so a corrupted or substituted file is never used. */
fun verifyOrDelete(file: File, expected: String, onProgress: (Long) -> Unit = {}): Boolean {
    val ok = Checksums.sha256(file, onProgress) == expected
    if (!ok) file.delete()
    return ok
}
