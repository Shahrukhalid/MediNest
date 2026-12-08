package com.medinest.professional.core.ai.offline

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.medinest.professional.R
import com.medinest.professional.core.data.AuditLogger
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.network.EndpointGuard
import com.medinest.professional.core.security.CredentialRef
import com.medinest.professional.core.security.CredentialStore
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val done: Long, val total: Long?) : ModelState
    data object Verifying : ModelState
    data class Installed(val model: InstalledModel) : ModelState
    data class Failed(val message: String) : ModelState
}

@Singleton
class ModelRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: CredentialStore,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
    private val runtime: LlmRuntime,
) {
    val store = ModelStore(context.noBackupFilesDir)
    val searchStore = ModelStore(context.noBackupFilesDir, ModelStore.SEARCH)
    fun storeFor(slot: String): ModelStore = if (slot == ModelStore.SEARCH) searchStore else store
    private fun work(slot: String) = if (slot == ModelStore.SEARCH) WORK_SEARCH else WORK

    /** Writable cache for the runtime's compiled kernels; speeds up the second load. */
    fun cacheDir(): java.io.File = java.io.File(context.cacheDir, "litertlm").apply { mkdirs() }

    fun device(): DeviceCapabilities = DeviceCapabilities.read(context)

    fun state(slot: String = ModelStore.CHAT): Flow<ModelState> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(work(slot)).map { infos ->
        val store = storeFor(slot)
        val w = infos.lastOrNull()
        when {
            w != null && w.state == WorkInfo.State.RUNNING -> {
                val stage = w.progress.getString("stage")
                if (stage == "verify") ModelState.Verifying
                else ModelState.Downloading(w.progress.getLong("done", 0), w.progress.getLong("total", -1).takeIf { it > 0 })
            }
            w != null && (w.state == WorkInfo.State.ENQUEUED || w.state == WorkInfo.State.BLOCKED) -> ModelState.Downloading(store.partFile.length(), null)
            store.installed() != null -> ModelState.Installed(checkNotNull(store.installed()))
            w != null && w.state == WorkInfo.State.FAILED -> ModelState.Failed(w.outputData.getString("error") ?: "Download failed")
            else -> ModelState.NotInstalled
        }
    }

    private fun tokenRef(clinicId: String, slot: String = ModelStore.CHAT) = CredentialRef(clinicId, null, "model_download", if (slot == ModelStore.CHAT) "token" else "token_$slot")

    /**
     * Starts or resumes the download. [sha256] may be blank only if the server publishes a checksum (Hugging Face does).
     * The token is stored in the vault for resumes and removed after a successful install.
     */
    suspend fun startDownload(url: String, sha256: String, token: String, wifiOnly: Boolean, modelId: String = OfflineModels.MEDGEMMA.id) {
        val s = sessions.require(Permission.CONFIGURE_AI)
        val safe = try { withContext(Dispatchers.IO) { EndpointGuard.validate(url) } } catch (e: IllegalArgumentException) { throw ValidationException("url", e.message ?: "Invalid link") }
        val expected = if (sha256.isBlank()) null else Checksums.normalize(sha256) ?: throw ValidationException("sha256", "Enter the 64-character SHA-256 checksum")
        val model = OfflineModels.byId(modelId) ?: throw ValidationException("model", "Unknown model")
        val store = storeFor(model.slot)
        val dev = device()
        if (dev.tierFor(model) == DeviceTier.UNSUPPORTED) throw ValidationException("device", "This phone cannot run ${model.name} (needs 64-bit ARM and enough memory)")
        if (!dev.hasRoomFor(model.approxBytes - store.partFile.length())) throw ValidationException("storage", "Not enough free storage for ${model.name}")
        if (token.isNotBlank()) vault.put(tokenRef(s.clinicId, model.slot), token.trim())
        val req = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf("url" to safe.toString(), "sha256" to expected, "clinicId" to s.clinicId, "modelId" to model.id, "slot" to model.slot))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(work(model.slot), ExistingWorkPolicy.KEEP, req)
        audit.log(s.staffId, "OFFLINE_MODEL_DOWNLOAD_STARTED", "device", model.id)
    }

    fun cancel(slot: String = ModelStore.CHAT) { sessions.require(Permission.CONFIGURE_AI); WorkManager.getInstance(context).cancelUniqueWork(work(slot)) }

    suspend fun remove(slot: String = ModelStore.CHAT) {
        val s = sessions.require(Permission.CONFIGURE_AI)
        WorkManager.getInstance(context).cancelUniqueWork(work(slot))
        if (slot == ModelStore.SEARCH) embedderUnload() else runtime.unload()
        withContext(Dispatchers.IO) { storeFor(slot).remove() }
        vault.delete(tokenRef(s.clinicId, slot))
        audit.log(s.staffId, "OFFLINE_MODEL_REMOVED", "device", null)
    }

    /** Imports a model file chosen with the system picker; it must match the SHA-256 the admin enters. */
    suspend fun importFile(uri: Uri, sha256: String, modelId: String = OfflineModels.MEDGEMMA.id) {
        val s = sessions.require(Permission.CONFIGURE_AI)
        val model = OfflineModels.byId(modelId) ?: throw ValidationException("model", "Unknown model")
        if (device().tierFor(model) == DeviceTier.UNSUPPORTED) throw ValidationException("device", "This phone cannot run ${model.name}")
        val store = storeFor(model.slot)
        val expected = Checksums.normalize(sha256) ?: throw ValidationException("sha256", "Enter the 64-character SHA-256 checksum of the file")
        withContext(Dispatchers.IO) {
            val tmp = File(store.dir, "import.tmp")
            (context.contentResolver.openInputStream(uri) ?: throw ValidationException("file", "Cannot open the file")).use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 20) } }
            if (!verifyOrDelete(tmp, expected)) throw ValidationException("sha256", "The file does not match the checksum. It was not installed.")
            val size = tmp.length()
            if (model.slot == ModelStore.SEARCH) embedderUnload() else runtime.unload()
            store.commit(tmp, InstalledModel(model.id, store.modelFile.name, size, expected, "file import", clock.millis()))
        }
        audit.log(s.staffId, "OFFLINE_MODEL_IMPORTED", "device", model.id)
    }

    internal suspend fun unloadRuntime(slot: String = ModelStore.CHAT) = if (slot == ModelStore.SEARCH) embedderUnload() else runtime.unload()

    /** Set by the embedder so removing or replacing its file releases it first (avoids a dependency cycle). */
    @Volatile var embedderUnload: () -> Unit = {}
    internal fun token(clinicId: String, slot: String = ModelStore.CHAT): String? = vault.get(tokenRef(clinicId, slot))
    internal fun clearToken(clinicId: String, slot: String = ModelStore.CHAT) = vault.delete(tokenRef(clinicId, slot))

    companion object {
        const val WORK = "offline-model-download"
        const val WORK_SEARCH = "offline-embedder-download"
    }
}

@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val models: ModelRepository,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    private fun foreground(done: Long, total: Long?): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, applicationContext.getString(R.string.channel_model_download), NotificationManager.IMPORTANCE_LOW))
        val pct = if (total != null && total > 0) (done * 100 / total).toInt() else 0
        val n = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(applicationContext.getString(R.string.model_download_title))
            .setProgress(100, pct, total == null).setOngoing(true).setOnlyAlertOnce(true).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIFICATION_ID, n)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, null)

    override suspend fun doWork(): Result {
        val url = inputData.getString("url")?.toHttpUrl() ?: return Result.failure(workDataOf("error" to "No link"))
        val clinicId = inputData.getString("clinicId").orEmpty()
        val token = models.token(clinicId, inputData.getString("slot") ?: ModelStore.CHAT)
        val slot = inputData.getString("slot") ?: ModelStore.CHAT
        val store = models.storeFor(slot)
        val notify = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (notify) runCatching { setForeground(foreground(store.partFile.length(), null)) }
        return try {
            val dl = ModelDownloader()
            val info = dl.probe(url, token)
            val expected = Checksums.normalize(inputData.getString("sha256")) ?: info.publishedSha256
                ?: return Result.failure(workDataOf("error" to "No checksum: enter the file's SHA-256 (Hugging Face links provide it automatically)."))
            info.sizeBytes?.let { if (!models.device().hasRoomFor(it - store.partFile.length())) return Result.failure(workDataOf("error" to "Not enough free storage.")) }
            val size = dl.download(url, token, store.partFile) { done, total ->
                setProgressAsync(workDataOf("stage" to "download", "done" to done, "total" to (total ?: -1L)))
                if (notify) setForegroundAsync(foreground(done, total))
            }
            setProgress(workDataOf("stage" to "verify"))
            if (!verifyOrDelete(store.partFile, expected)) return Result.failure(workDataOf("error" to "Checksum mismatch: the downloaded file was deleted and not installed."))
            val modelId = inputData.getString("modelId") ?: OfflineModels.MEDGEMMA.id
            models.unloadRuntime(slot)
            store.commit(store.partFile, InstalledModel(modelId, store.modelFile.name, size, expected, url.host, clock.millis()))
            models.clearToken(clinicId, slot)
            Result.success()
        } catch (e: ModelDownloadException) {
            if (runAttemptCount < 5 && (e.message?.startsWith("Network") == true || e.message?.contains("resume") == true)) Result.retry()
            else Result.failure(workDataOf("error" to (e.message ?: "Download failed")))
        }
    }

    companion object {
        const val CHANNEL = "model_download"
        const val NOTIFICATION_ID = 7101
    }
}
