package com.medinest.professional.core.print

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.FileOutputStream

/**
 * Renders (text, style) lines to A4 pages via the Android print framework (printer or "Save as PDF").
 * Style: 0 body, 1 heading, 2 title, 3 small print. The app writes no file itself; the user picks the destination.
 */
object TextDocumentPrinter {
    fun print(context: Context, jobName: String, lines: List<Pair<String, Int>>) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(jobName, TextPrintAdapter(context, lines), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}

internal class TextPrintAdapter(private val context: Context, private val lines: List<Pair<String, Int>>) : PrintDocumentAdapter() {
    private var attrs: PrintAttributes? = null

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
        attrs = new
        if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
        cb.onLayoutFinished(PrintDocumentInfo.Builder("medinest.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
    }

    override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
        val doc = PrintedPdfDocument(context, attrs ?: PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        try {
            render(doc)
            FileOutputStream(dest.fileDescriptor).use { doc.writeTo(it) }
            cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (t: Exception) {
            cb.onWriteFailed(t.message)
        } finally {
            doc.close()
        }
    }

    private fun render(doc: PrintedPdfDocument) {
        val margin = 48f
        val paints = listOf(
            Paint().apply { textSize = 11f; isAntiAlias = true },
            Paint().apply { textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true },
            Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true },
        )
        var pageNo = 1
        var page = doc.startPage(pageNo)
        val width = page.info.pageWidth - 2 * margin
        val bottom = page.info.pageHeight - margin
        var y = margin
        for ((text, style) in lines) {
            val p = paints[style]
            if (style == 1 || style == 2) y += 8f
            for (line in wrap(text, p, width)) {
                if (y + p.textSize > bottom) {
                    doc.finishPage(page); pageNo++; page = doc.startPage(pageNo); y = margin
                }
                y += p.textSize + 4f
                page.canvas.drawText(line, margin, y, p)
            }
        }
        doc.finishPage(page)
    }

    private fun wrap(text: String, p: Paint, width: Float): List<String> = text.split('\n').flatMap { para ->
        val out = mutableListOf<String>()
        var cur = ""
        para.split(' ').forEach { w ->
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (p.measureText(next) <= width) cur = next else { if (cur.isNotEmpty()) out += cur; cur = w }
        }
        out += cur
        out
    }
}
