package com.medinest.professional.core.data

import android.content.Context
import com.medinest.professional.core.cloud.DriveAccount
import com.medinest.professional.core.cloud.DriveBackupClient
import com.medinest.professional.core.cloud.DriveBackupFile
import com.medinest.professional.core.data.preferences.UserPreferencesRepository
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google Drive backup and restore. The file sent to Drive is the same AES-encrypted, password-protected
 * backup as a local backup ([BackupRepository]); Google never receives the password or readable data.
 * Plain copies only exist briefly in the app's private cache and are deleted after each transfer.
 */
@Singleton
class DriveBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backups: BackupRepository,
    private val drive: DriveBackupClient,
    private val prefs: UserPreferencesRepository,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    val connectedEmail: Flow<String?> = prefs.driveAccountEmail

    private fun temp(name: String) = File(context.cacheDir, "drive-transfer").apply { mkdirs() }.resolve(name)

    suspend fun connect(token: String): DriveAccount = withContext(Dispatchers.IO) {
        val account = drive.account(token)
        prefs.setDriveAccountEmail(account.email)
        account
    }

    suspend fun disconnect() = prefs.setDriveAccountEmail(null)

    suspend fun list(token: String): List<DriveBackupFile> = withContext(Dispatchers.IO) {
        drive.list(token).filter { it.name.endsWith(EXTENSION) }
    }

    /** Creates an encrypted backup, uploads it, then keeps only the newest [KEEP] backups on Drive. */
    suspend fun backupNow(token: String, password: CharArray): DriveBackupFile = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.MANAGE_BACKUP)
        val file = temp("upload$EXTENSION")
        try {
            file.outputStream().use { backups.createBackup(it, password) }
            val name = "medinest-backup-" + NAME_TIME.format(clock.instant()) + EXTENSION
            val uploaded = drive.upload(token, file, name)
            audit.log(s.staffId, "DRIVE_BACKUP_UPLOADED", "clinic", s.clinicId)
            runCatching { drive.list(token).filter { it.name.endsWith(EXTENSION) }.drop(KEEP).forEach { drive.delete(token, it.id) } }
            uploaded
        } finally {
            file.delete()
        }
    }

    /** Downloads and installs a Drive backup; the caller must restart the app afterwards, as for a local restore. */
    suspend fun restore(token: String, fileId: String, password: CharArray): BackupSummary = withContext(Dispatchers.IO) {
        if (!backups.canRestore()) throw AccessDeniedException(Permission.MANAGE_BACKUP)
        val file = temp("download$EXTENSION")
        try {
            drive.download(token, fileId, file)
            file.inputStream().use { backups.restore(it, password) }
        } finally {
            file.delete()
        }
    }

    private companion object {
        const val EXTENSION = ".mnbackup"
        const val KEEP = 5
        val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").withZone(ZoneOffset.UTC)
    }
}
