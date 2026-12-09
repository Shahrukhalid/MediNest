package com.medinest.professional.feature.patients

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.medinest.professional.core.model.AllergySeverity
import java.io.File

/**
 * The emergency card as a picture: to keep in the phone's gallery or print as a wallet card ([wallet]), or as a
 * lock-screen wallpaper ([lockScreen]) that shows only what a responder needs and nothing that identifies the person
 * beyond their first name (no date of birth, no ID numbers).
 */
object EmergencyCardImage {
    fun wallet(d: EmergencyCardData, qr: Bitmap?): Bitmap = draw(1012, 638, d, qr, full = true)

    fun lockScreen(d: EmergencyCardData, qr: Bitmap?, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.rgb(24, 8, 12))
        // Lower part of the screen, clear of the clock. On wide screens (tablets, foldables, landscape) the card is
        // scaled down so it always fits in the bottom 42%.
        val maxH = (height * 0.42f).toInt()
        var cw = width - width / 10
        var ch = cw * 63 / 100
        if (ch > maxH) { ch = maxH; cw = ch * 100 / 63 }
        val card = draw(cw, ch, d, qr, full = false)
        c.drawBitmap(card, (width - card.width) / 2f, height * 0.52f + (maxH - ch) / 2f, null)
        card.recycle()
        return out
    }

    private fun draw(w: Int, h: Int, d: EmergencyCardData, qr: Bitmap?, full: Boolean): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val r = w / 28f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(225, 29, 72), Color.rgb(127, 29, 29), android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, bg)
        val pad = w / 22f
        val qrSize = if (qr != null) h * 0.62f else 0f
        val textRight = w - pad - (if (qr != null) qrSize + pad else 0f)
        fun paint(size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = size; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val small = paint(h / 20f)
        val body = paint(h / 15f)
        val title = paint(h / 10f, bold = true)
        var y = pad + small.textSize
        c.drawText("EMERGENCY MEDICAL ID", pad, y, small)
        y += title.textSize * 1.2f
        val name = if (full) d.patient.fullName else d.patient.fullName.substringBefore(' ')
        c.drawText(fit(name, title, textRight - pad), pad, y, title)
        val lines = buildList {
            d.patient.bloodGroup?.let { add("Blood group: ${it.label}") }
            d.info?.criticalAlert?.takeIf { it.isNotBlank() }?.let { add("Alert: $it") }
            d.alertTags.forEach { add("Alert: ${it.label}") }
            val (severe, other) = d.allergies.partition { it.severity == AllergySeverity.SEVERE }
            if (severe.isNotEmpty()) add("Severe allergy: " + severe.joinToString(", ") { it.substance })
            if (full && other.isNotEmpty()) add("Allergies: " + other.joinToString(", ") { it.substance })
            d.contact?.let { k -> add("Call: ${k.name}" + (k.phone?.let { " $it" } ?: "")) }
            if (full && d.medicines.isNotEmpty()) add("Medicines: " + d.medicines.joinToString(", "))
        }
        y += body.textSize * 0.6f
        for (l in lines) {
            y += body.textSize * 1.35f
            if (y > h - pad) break
            c.drawText(fit(l, body, textRight - pad), pad, y, body)
        }
        if (qr != null) {
            val left = w - pad - qrSize
            val top = (h - qrSize) / 2f
            c.drawRoundRect(RectF(left - 8, top - 8, left + qrSize + 8, top + qrSize + 8), 16f, 16f, Paint().apply { color = Color.WHITE })
            c.drawBitmap(qr, null, RectF(left, top, left + qrSize, top + qrSize), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return b
    }

    private fun fit(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }

    /** Shares the wallet card picture (save to gallery, print or send) through the system share sheet. */
    fun share(context: Context, bmp: Bitmap, title: String) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "emergency-card.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".camera", f)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, title))
    }

    /** Removes shared card pictures left from earlier sessions (they hold medical details). Called at app start. */
    fun clearShared(context: Context) { File(context.cacheDir, "shared").listFiles()?.forEach { it.delete() } }

    /** Sets [bmp] as the lock-screen wallpaper only (the home screen keeps its own). */
    fun setLockScreen(context: Context, bmp: Bitmap) {
        android.app.WallpaperManager.getInstance(context).setBitmap(bmp, null, true, android.app.WallpaperManager.FLAG_LOCK)
    }
}
