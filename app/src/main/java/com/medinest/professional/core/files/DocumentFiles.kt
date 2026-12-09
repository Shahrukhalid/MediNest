package com.medinest.professional.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.medinest.professional.core.security.DataKeyProvider
import com.medinest.professional.core.security.FileCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class StoredFile(val path: String, val sha256: String, val sizeBytes: Long)

/**
 * Encrypted document storage in app-private, non-backed-up storage. Originals are written once and never modified.
 * Plaintext only exists in memory, or briefly in a private cache file while a PDF is rendered (deleted right after).
 */
@Singleton
class DocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keys: DataKeyProvider,
) {
    private val dir: File get() = File(context.noBackupFilesDir, "documents").apply { mkdirs() }
    private val renderDir: File get() = File(context.cacheDir, "render").apply { mkdirs() }

    fun save(input: InputStream, maxBytes: Long = MAX_BYTES): StoredFile {
        val name = UUID.randomUUID().toString() + ".mne"
        val tmp = File(dir, "$name.part")
        try {
            val (hash, size) = tmp.outputStream().use { FileCipher.encrypt(keys.dataKey(), input, it, maxBytes) }
            if (size == 0L) throw IOException("The file is empty")
            if (!tmp.renameTo(File(dir, name))) throw IOException("Could not store the document")
            return StoredFile(name, hash, size)
        } finally {
            tmp.delete()
        }
    }

    /** Decrypts and verifies the stored original against its recorded SHA-256. */
    fun read(path: String, expectedSha256: String): ByteArray {
        val bytes = File(dir, path).inputStream().use { FileCipher.decrypt(keys.dataKey(), it) }
        if (FileCipher.sha256Hex(bytes) != expectedSha256) throw IOException("Document integrity check failed")
        return bytes
    }

    /** Streams the decrypted original into [output] and verifies it against its recorded SHA-256; returns its size. */
    fun copyTo(path: String, expectedSha256: String, output: java.io.OutputStream): Long {
        val (hash, size) = File(dir, path).inputStream().buffered().use { FileCipher.decryptTo(keys.dataKey(), it, output) }
        if (hash != expectedSha256) throw IOException("Document integrity check failed")
        return size
    }

    fun rawFile(path: String) = File(dir, path)

    /** After a restore: removes stored files that the restored database no longer references. */
    fun deleteAllExcept(keep: Set<String>): Int =
        dir.listFiles()?.filter { it.isFile && it.name !in keep }?.count { it.delete() } ?: 0

    /** Writes plaintext to a private cache file for [PdfPages]; the caller must close the PdfPages to delete it. */
    fun openPdfPages(bytes: ByteArray): PdfPages {
        val f = File(renderDir, UUID.randomUUID().toString())
        f.writeBytes(bytes)
        return try { PdfPages(f) } catch (e: Exception) { f.delete(); throw e }
    }

    fun <T> withPlainTempFile(bytes: ByteArray, block: (File) -> T): T {
        val f = File(renderDir, UUID.randomUUID().toString())
        try {
            f.writeBytes(bytes)
            return block(f)
        } finally {
            f.delete()
        }
    }

    /** Clears any render files left behind by a crash. */
    fun clearRenderCache() { renderDir.listFiles()?.forEach { it.delete() } }

    companion object {
        const val MAX_BYTES = 25L * 1024 * 1024
    }
}

object PageRenderer {
    const val MAX_PAGES = 30

    fun pdfPageCount(file: File): Int = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { it.pageCount }
    }

    /** Renders PDF pages to bitmaps [targetWidth] pixels wide on a white background. */
    fun renderPdf(file: File, targetWidth: Int, pages: IntRange? = null): List<Bitmap> =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                val range = pages ?: (0 until minOf(r.pageCount, MAX_PAGES))
                range.filter { it in 0 until r.pageCount }.map { i ->
                    r.openPage(i).use { page ->
                        val h = (targetWidth.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        Bitmap.createBitmap(targetWidth, h, Bitmap.Config.ARGB_8888).also { bmp ->
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }

    fun decodeImage(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Keeps one PDF open for on-demand page rendering while a viewer is visible. Close to delete the temp file. */
class PdfPages(private val file: File) : java.io.Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    val count: Int get() = renderer.pageCount

    @Synchronized
    fun render(index: Int, width: Int): Bitmap = renderer.openPage(index).use { page ->
        val h = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    @Synchronized
    override fun close() {
        runCatching { renderer.close() }
        runCatching { fd.close() }
        file.delete()
    }
}

/** Text recognition. The production engine runs entirely on-device; nothing is uploaded. */
interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap): String
}

class MlKitOcrEngine @Inject constructor() : OcrEngine {
    override suspend fun recognize(bitmap: Bitmap): String {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { cont ->
                client.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { cont.resume(it.text) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } finally {
            client.close()
        }
    }
}
