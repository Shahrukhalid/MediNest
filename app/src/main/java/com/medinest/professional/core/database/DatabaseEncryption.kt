package com.medinest.professional.core.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.medinest.professional.core.data.SecretStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Database key (Part 20). A random 256-bit key is generated on first use and stored only inside [SecretStore]
 * (AES-256-GCM under the Android Keystore-wrapped data key, in no-backup storage). The Keystore does not encrypt the
 * database itself: SQLCipher does, with this key. The key never leaves the device; backups use a separate password.
 */
@Singleton
class DatabaseKeyManager @Inject constructor(private val secrets: SecretStore) {
    fun hasKey(): Boolean = runCatching { secrets.get(NAME) }.getOrNull() != null

    /** SQLCipher raw-key form `x'<64 hex>'`, which skips passphrase key derivation. */
    @Synchronized
    fun sqlcipherKey(): String {
        val hex = runCatching { secrets.get(NAME) }.getOrNull() ?: newRandomHex().also { secrets.put(NAME, it) }
        return "x'$hex'"
    }

    /** Generates and persists a fresh 256-bit SQLCipher key after [rekey] succeeds on the open database. */
    @Synchronized
    fun rotateDatabaseKey(db: SupportSQLiteDatabase) {
        val nextHex = newRandomHex()
        db.query("PRAGMA rekey = \"x'$nextHex'\"").use { it.moveToFirst() }
        secrets.put(NAME, nextHex)
    }

    private fun newRandomHex(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private companion object { const val NAME = "db_key" }
}

/** SQLCipher helpers: in-place encryption of a plaintext database and plaintext export/import for backups. */
object DatabaseEncryption {
    private val HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    @Volatile private var loaded = false

    fun loadLibrary() {
        if (!loaded) synchronized(this) { if (!loaded) { System.loadLibrary("sqlcipher"); loaded = true } }
    }

    fun isPlaintext(file: File): Boolean = file.exists() && file.length() >= 100 &&
        file.inputStream().use { s -> ByteArray(16).also { s.read(it) } }.contentEquals(HEADER)

    /** Schema version stored in a plaintext database header (bytes 60–63). */
    fun plaintextUserVersion(file: File): Int = RandomAccessFile(file, "r").use { it.seek(60); it.readInt() }

    private fun keyLiteral(key: String): String {
        if (key.isEmpty()) return "''"
        require(Regex("x'[0-9a-f]{64}'").matches(key)) { "Unexpected key format" }
        return "\"$key\""
    }

    private fun pathLiteral(f: File): String {
        require(!f.absolutePath.contains('\'')) { "Unsupported path" }
        return "'${f.absolutePath}'"
    }

    private fun helper(context: Context, file: File, key: String, version: Int): SupportSQLiteOpenHelper =
        SupportOpenHelperFactory(key.toByteArray(Charsets.US_ASCII)).create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(file.absolutePath).callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build(),
        )

    /** Copies [source] (opened with [sourceKey], "" = plaintext) into a new file [target] keyed with [targetKey]. */
    fun export(context: Context, source: File, sourceKey: String, sourceVersion: Int, target: File, targetKey: String) {
        loadLibrary()
        target.delete()
        val h = helper(context, source, sourceKey, sourceVersion)
        try {
            val db = h.writableDatabase
            db.execSQL("ATTACH DATABASE ${pathLiteral(target)} AS target KEY ${keyLiteral(targetKey)}")
            db.query("SELECT sqlcipher_export('target')").use { it.moveToFirst() }
            db.execSQL("PRAGMA target.user_version = $sourceVersion")
            db.execSQL("DETACH DATABASE target")
        } finally {
            h.close()
        }
    }

    /**
     * If the database is encrypted but its key is gone (for example the Keystore was reset), the file can never be
     * opened. It is moved aside, never deleted, so the clinic can start again and restore from an encrypted backup.
     */
    fun quarantineIfKeyLost(context: Context, name: String, keyExisted: Boolean): File? {
        val file = context.getDatabasePath(name)
        if (keyExisted || !file.exists() || isPlaintext(file)) return null
        val aside = File(file.parentFile, "$name.unreadable-${System.currentTimeMillis()}")
        file.renameTo(aside)
        listOf("-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
        return aside
    }

    fun deleteWithSidecars(f: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { File(f.path + it).delete() }
    }

    /**
     * Encrypts an existing plaintext database in place (upgrade path for installs created before Phase 12).
     * The encrypted copy is fully written before the plaintext file is removed.
     */
    fun encryptIfPlaintext(context: Context, name: String, key: String): Boolean {
        val file = context.getDatabasePath(name)
        if (!isPlaintext(file)) return false
        val tmp = File(file.parentFile, "$name.encrypting")
        export(context, file, "", plaintextUserVersion(file), tmp, key)
        deleteWithSidecars(file)
        check(tmp.renameTo(file)) { "Could not replace the database with its encrypted copy" }
        return true
    }
}
