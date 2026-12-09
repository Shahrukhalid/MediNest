package com.medinest.professional.core.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.medinest.professional.BuildConfig
import com.medinest.professional.core.database.DatabaseEncryption
import com.medinest.professional.core.database.DatabaseKeyManager
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.BackupCorruptedException
import com.medinest.professional.core.security.BackupCrypto
import com.medinest.professional.core.security.FileCipher
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class BackupSummary(val createdAt: Instant, val databaseVersion: Int, val patients: Int, val documents: Int)

/** Pure manifest logic, unit-tested on the JVM. */
object BackupManifest {
    const val FORMAT = 1
    const val NAME = "manifest.json"
    const val DATABASE = "database.sqlite"
    const val DOCS = "documents/"
    const val PHOTOS = "photos/"
    const val LOGOS = "logos/"

    data class Entry(val name: String, val sha256: String, val size: Long)

    fun write(createdAt: Instant, dbVersion: Int, patients: Int, entries: List<Entry>): String = JSONObject()
        .put("format", FORMAT).put("app", "MediNest Professional").put("appVersion", BuildConfig.VERSION_NAME)
        .put("createdAt", createdAt.toString()).put("databaseVersion", dbVersion).put("patients", patients)
        .put("entries", JSONArray().apply { entries.forEach { put(JSONObject().put("name", it.name).put("sha256", it.sha256).put("size", it.size)) } })
        .toString()

    /** Checks the manifest against what was actually read. Any missing, extra or altered entry is rejected. */
    fun verify(json: String, actual: Map<String, Entry>, currentDbVersion: Int): BackupSummary {
        val m = runCatching { JSONObject(json) }.getOrElse { throw BackupCorruptedException("manifest unreadable") }
        if (m.optInt("format") != FORMAT) throw BackupCorruptedException("unsupported backup format")
        val dbVersion = m.optInt("databaseVersion", -1)
        if (dbVersion < 1) throw BackupCorruptedException("missing database version")
        if (dbVersion > currentDbVersion) throw ValidationException("backup", "This backup was made by a newer version of MediNest. Update the app first.")
        val listed = m.getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .associate { it.getString("name") to Entry(it.getString("name"), it.getString("sha256"), it.getLong("size")) }
        if (BackupManifest.DATABASE !in listed) throw BackupCorruptedException("database missing")
        if (listed.keys != actual.keys) throw BackupCorruptedException("file list does not match the manifest")
        listed.forEach { (name, e) -> if (actual[name] != e) throw BackupCorruptedException("$name failed its integrity check") }
        val createdAt = runCatching { Instant.parse(m.getString("createdAt")) }.getOrElse { throw BackupCorruptedException("invalid createdAt") }
        return BackupSummary(createdAt, dbVersion, m.optInt("patients"), listed.keys.count { it.startsWith(DOCS) })
    }
}

/**
 * Encrypted full backup and restore (Part 23).
 * - The backup holds a plaintext export of the database plus every original document, zipped, with a manifest of
 *   SHA-256 hashes, then encrypted as a whole with [BackupCrypto] under the backup password.
 * - Plaintext working files exist only in app-private no-backup storage during the operation and are deleted after.
 * - Restore verifies everything before touching the live database, re-encrypts documents and the database with
 *   this device's keys, then swaps the database file. The app must restart afterwards.
 */
@Singleton
class BackupRepository(
    private val context: Context,
    private val database: MediNestDatabase,
    private val keys: DatabaseKeyManager,
    private val store: DocumentStore,
    private val staff: StaffDao,
    private val documents: DocumentDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
    private val dbName: String,
) {
    @Inject constructor(
        @ApplicationContext context: Context, database: MediNestDatabase, keys: DatabaseKeyManager, store: DocumentStore,
        staff: StaffDao, documents: DocumentDao, sessions: SessionManager, audit: AuditLogger, clock: Clock,
    ) : this(context, database, keys, store, staff, documents, sessions, audit, clock, MediNestDatabase.NAME)

    /** Lowered only by tests. */
    internal var iterations = BackupCrypto.DEFAULT_ITERATIONS

    private fun work(): File = File(context.noBackupFilesDir, "backup-work").apply { deleteRecursively(); mkdirs() }

    private fun helper(file: File, key: String, version: Int): SupportSQLiteOpenHelper =
        SupportOpenHelperFactory(key.toByteArray(Charsets.US_ASCII)).create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(file.absolutePath).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build(),
        )

    private class HashingCopy(val digest: MessageDigest = MessageDigest.getInstance("SHA-256"), var size: Long = 0) {
        fun copy(input: InputStream, out: OutputStream) {
            val b = ByteArray(64 * 1024)
            while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n); out.write(b, 0, n); size += n }
        }
        fun hex() = digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Local, Google Drive and MediNest Cloud backups and every restore share one work folder and the database file,
     * so they run one at a time.
     */
    private companion object { val lock = kotlinx.coroutines.sync.Mutex() }

    suspend fun createBackup(out: OutputStream, password: CharArray): BackupSummary = lock.withLock { createBackupLocked(out, password) }

    private suspend fun createBackupLocked(out: OutputStream, password: CharArray): BackupSummary = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.MANAGE_BACKUP)
        BackupCrypto.validatePassword(password)?.let { throw ValidationException("password", it) }
        val dir = work()
        try {
            // Consistent copy of the live encrypted database, then a plaintext export of that copy (never of the live file).
            val live = context.getDatabasePath(dbName)
            val version = database.openHelper.writableDatabase.let { db -> db.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }; db.version }
            val copy = File(dir, "live.db")
            live.copyTo(copy)
            File(live.path + "-wal").takeIf { it.exists() }?.copyTo(File(copy.path + "-wal"))
            val plain = File(dir, "plain.db")
            DatabaseEncryption.export(context, copy, keys.sqlcipherKey(), version, plain, "")
            DatabaseEncryption.deleteWithSidecars(copy)
            val patients = helper(plain, "", version).use { h -> h.readableDatabase.query("SELECT COUNT(*) FROM patients").use { it.moveToFirst(); it.getInt(0) } }

            val entries = mutableListOf<BackupManifest.Entry>()
            val refs = documents.backupRefs()
            val mediaPairs = helper(plain, "", version).use { h ->
                val db = h.readableDatabase
                val photos = db.query("SELECT id, photo_ref FROM patients WHERE photo_ref IS NOT NULL").use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
                }
                val logos = db.query("SELECT id, logo_path FROM clinics WHERE logo_path IS NOT NULL").use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
                }
                photos to logos
            }
            val createdAt = Instant.now(clock)
            ZipOutputStream(BackupCrypto.encrypt(out, password, iterations)).use { zip ->
                zip.putNextEntry(ZipEntry(BackupManifest.DATABASE))
                val h = HashingCopy(); plain.inputStream().use { h.copy(it, zip) }; zip.closeEntry()
                entries += BackupManifest.Entry(BackupManifest.DATABASE, h.hex(), h.size)
                for (r in refs) {
                    // Streamed straight into the archive (no full copy in memory) and verified against its recorded
                    // hash; a mismatch throws and abandons the whole backup.
                    val name = BackupManifest.DOCS + r.id
                    zip.putNextEntry(ZipEntry(name))
                    val size = store.copyTo(r.storagePath, r.sha256, zip)
                    zip.closeEntry()
                    entries += BackupManifest.Entry(name, r.sha256, size)
                }
                for ((pid, ref) in mediaPairs.first) {
                    val (path, sha) = MediaRef.decode(ref) ?: continue
                    val bytes = runCatching { store.read(path, sha) }.getOrNull() ?: continue
                    val name = BackupManifest.PHOTOS + pid
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                    entries += BackupManifest.Entry(name, FileCipher.sha256Hex(bytes), bytes.size.toLong())
                }
                for ((cid, ref) in mediaPairs.second) {
                    val (path, sha) = MediaRef.decode(ref) ?: continue
                    val bytes = runCatching { store.read(path, sha) }.getOrNull() ?: continue
                    val name = BackupManifest.LOGOS + cid
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                    entries += BackupManifest.Entry(name, FileCipher.sha256Hex(bytes), bytes.size.toLong())
                }
                zip.putNextEntry(ZipEntry(BackupManifest.NAME))
                zip.write(BackupManifest.write(createdAt, version, patients, entries).toByteArray())
                zip.closeEntry()
            }
            audit.log(s.staffId, "BACKUP_CREATED", "clinic", s.clinicId)
            BackupSummary(createdAt, version, patients, refs.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Rotates the on-device SQLCipher database key via PRAGMA rekey; audited for administrators. */
    suspend fun rotateDatabaseKey() = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.MANAGE_BACKUP)
        val db = database.openHelper.writableDatabase
        keys.rotateDatabaseKey(db)
        audit.log(s.staffId, "SECURITY_DB_KEY_ROTATED", "clinic", s.clinicId)
    }

    /** Restore is allowed on a clean installation (no accounts yet) or for a user with backup rights. */
    suspend fun canRestore(): Boolean = staff.count() == 0 || sessions.current()?.has(Permission.MANAGE_BACKUP) == true

    /**
     * Verifies and installs a backup. Returns only after the new database is in place; the live database is closed
     * and the caller must restart the app. On any failure before the swap, the current data is left untouched.
     */
    suspend fun restore(input: InputStream, password: CharArray): BackupSummary = lock.withLock { restoreLocked(input, password) }

    private suspend fun restoreLocked(input: InputStream, password: CharArray): BackupSummary = withContext(Dispatchers.IO) {
        if (!canRestore()) throw AccessDeniedException(Permission.MANAGE_BACKUP)
        val actor = sessions.current()?.staffId
        val dir = work()
        val newPaths = mutableSetOf<String>()
        try {
            // 1. Decrypt and extract to private working files, hashing as we go.
            val actual = mutableMapOf<String, BackupManifest.Entry>()
            var manifest: String? = null
            ZipInputStream(BackupCrypto.decrypt(input, password)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    if (name.contains("..") || name.startsWith("/")) throw BackupCorruptedException("invalid entry name")
                    if (name == BackupManifest.NAME) { manifest = zip.readBytes().decodeToString(); continue }
                    val target = when {
                        name == BackupManifest.DATABASE -> File(dir, "plain.db")
                        name.startsWith(BackupManifest.DOCS) && name.length > BackupManifest.DOCS.length -> File(dir, "doc-" + UUID.nameUUIDFromBytes(name.toByteArray()))
                        name.startsWith(BackupManifest.PHOTOS) && name.length > BackupManifest.PHOTOS.length -> File(dir, "photo-" + UUID.nameUUIDFromBytes(name.toByteArray()))
                        name.startsWith(BackupManifest.LOGOS) && name.length > BackupManifest.LOGOS.length -> File(dir, "logo-" + UUID.nameUUIDFromBytes(name.toByteArray()))
                        else -> throw BackupCorruptedException("unexpected entry $name")
                    }
                    val h = HashingCopy(); target.outputStream().use { h.copy(zip, it) }
                    actual[name] = BackupManifest.Entry(name, h.hex(), h.size)
                }
            }
            val summary = BackupManifest.verify(manifest ?: throw BackupCorruptedException("manifest missing"), actual, database.openHelper.readableDatabase.version)
            val plain = File(dir, "plain.db")
            if (!DatabaseEncryption.isPlaintext(plain)) throw BackupCorruptedException("database is not readable")
            val version = DatabaseEncryption.plaintextUserVersion(plain)
            if (version != summary.databaseVersion) throw BackupCorruptedException("database version mismatch")

            // 2. Re-encrypt documents with this device's key and point the restored rows at the new files.
            helper(plain, "", version).use { h ->
                val db = h.writableDatabase
                val rows = db.query("SELECT id, sha256 FROM medical_documents").use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
                if (rows.size != summary.documents) throw BackupCorruptedException("document count does not match")
                for ((id, sha) in rows) {
                    val f = File(dir, "doc-" + UUID.nameUUIDFromBytes((BackupManifest.DOCS + id).toByteArray()))
                    if (!f.exists()) throw BackupCorruptedException("document $id missing")
                    val stored = f.inputStream().use { store.save(it, Long.MAX_VALUE) }
                    newPaths += stored.path
                    if (stored.sha256 != sha) throw BackupCorruptedException("document $id does not match its record")
                    db.execSQL("UPDATE medical_documents SET storage_path = ? WHERE id = ?", arrayOf(stored.path, id))
                }
                actual.keys.filter { it.startsWith(BackupManifest.PHOTOS) }.forEach { name ->
                    val pid = name.removePrefix(BackupManifest.PHOTOS)
                    val f = File(dir, "photo-" + UUID.nameUUIDFromBytes(name.toByteArray()))
                    if (f.exists()) {
                        val stored = f.inputStream().use { store.save(it, Long.MAX_VALUE) }
                        newPaths += stored.path
                        db.execSQL("UPDATE patients SET photo_ref = ? WHERE id = ?", arrayOf(MediaRef.encode(stored.path, stored.sha256), pid))
                    }
                }
                actual.keys.filter { it.startsWith(BackupManifest.LOGOS) }.forEach { name ->
                    val cid = name.removePrefix(BackupManifest.LOGOS)
                    val f = File(dir, "logo-" + UUID.nameUUIDFromBytes(name.toByteArray()))
                    if (f.exists()) {
                        val stored = f.inputStream().use { store.save(it, Long.MAX_VALUE) }
                        newPaths += stored.path
                        db.execSQL("UPDATE clinics SET logo_path = ? WHERE id = ?", arrayOf(MediaRef.encode(stored.path, stored.sha256), cid))
                    }
                }
                val auditId = UUID.randomUUID().toString()
                val at = clock.millis()
                val chained = db.query("PRAGMA table_info(audit_logs)").use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }.contains("hash")
                if (chained) {
                    val prev = db.query("SELECT hash FROM audit_logs WHERE hash IS NOT NULL ORDER BY rowid DESC LIMIT 1").use { c -> if (c.moveToFirst()) c.getString(0) else null }
                        ?: com.medinest.professional.core.database.entity.AuditChain.GENESIS
                    val hash = com.medinest.professional.core.database.entity.AuditChain.hash(prev, auditId, actor, "BACKUP_RESTORED", "clinic", null, at)
                    db.execSQL(
                        "INSERT INTO audit_logs (id, actor_staff_id, `action`, entity_type, entity_id, occurred_at_epoch_ms, device_id, prev_hash, hash) VALUES (?, ?, 'BACKUP_RESTORED', 'clinic', NULL, ?, NULL, ?, ?)",
                        arrayOf<Any?>(auditId, actor, at, prev, hash),
                    )
                } else {
                    db.execSQL(
                        "INSERT INTO audit_logs (id, actor_staff_id, `action`, entity_type, entity_id, occurred_at_epoch_ms, device_id) VALUES (?, ?, 'BACKUP_RESTORED', 'clinic', NULL, ?, NULL)",
                        arrayOf<Any?>(auditId, actor, at),
                    )
                }
            }

            // 3. Encrypt the restored database with this device's key, then swap it in.
            val encrypted = File(dir, "restored.db")
            DatabaseEncryption.export(context, plain, "", version, encrypted, keys.sqlcipherKey())
            val live = context.getDatabasePath(dbName)
            database.close()
            DatabaseEncryption.deleteWithSidecars(live)
            if (!encrypted.renameTo(live)) encrypted.copyTo(live, overwrite = true)
            // The restored database now points at newPaths: they must survive whatever happens next. Removing the
            // old files is only housekeeping, so a failure there must not undo the restore.
            val keep = newPaths.toSet()
            newPaths.clear()
            runCatching { store.deleteAllExcept(keep) }
            summary
        } finally {
            newPaths.forEach { store.rawFile(it).delete() } // only non-empty if restore failed before the swap
            dir.deleteRecursively()
        }
    }
}

