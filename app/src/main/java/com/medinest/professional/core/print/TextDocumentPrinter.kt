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
sealed interface PrintBlock {
    data class Text(val text: String, val style: Int) : PrintBlock
    /** A simple line chart: each series is (name, points as epochMillis to value). Drawn from stored values only. */
    data class Chart(val title: String, val unit: String, val series: List<Pair<String, List<Pair<Long, Double>>>>, val bandLow: Double? = null, val bandHigh: Double? = null) : PrintBlock
}

object TextDocumentPrinter {
    fun print(context: Context, jobName: String, lines: List<Pair<String, Int>>) =
        printBlocks(context, jobName, lines.map { PrintBlock.Text(it.first, it.second) })

    fun printBlocks(context: Context, jobName: String, blocks: List<PrintBlock>) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(jobName, TextPrintAdapter(context, blocks), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}

internal class TextPrintAdapter(private val context: Context, private val blocks: List<PrintBlock>) : PrintDocumentAdapter() {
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
            Paint().apply { textSize = 11f; typeface = com.medinest.professional.core.designsystem.theme.BrandTypeface.regular(context); isAntiAlias = true },
            Paint().apply { textSize = 12.5f; typeface = com.medinest.professional.core.designsystem.theme.BrandTypeface.bold(context); isAntiAlias = true },
            Paint().apply { textSize = 18f; typeface = com.medinest.professional.core.designsystem.theme.BrandTypeface.bold(context); isAntiAlias = true },
            Paint().apply { textSize = 9.5f; color = android.graphics.Color.DKGRAY; typeface = com.medinest.professional.core.designsystem.theme.BrandTypeface.regular(context); isAntiAlias = true },
        )
        var pageNo = 1
        var page = doc.startPage(pageNo)
        val width = page.info.pageWidth - 2 * margin
        val bottom = page.info.pageHeight - margin
        var y = margin
        for (block in blocks) {
            if (block is PrintBlock.Chart) {
                val h = 170f
                if (y + h + 30f > bottom) { doc.finishPage(page); pageNo++; page = doc.startPage(pageNo); y = margin }
                y += 14f
                page.canvas.drawText("${block.title} (${block.unit})", margin, y, paints[1])
                y += 8f
                drawChart(page.canvas, block, margin, y, width, h)
                y += h + 6f
                continue
            }
            val (text, style) = (block as PrintBlock.Text).let { it.text to it.style }
            val p = paints.getOrElse(style) { paints[0] }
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

    private fun drawChart(c: android.graphics.Canvas, b: PrintBlock.Chart, x0: Float, y0: Float, w: Float, h: Float) {
        val pts = b.series.flatMap { it.second }
        if (pts.isEmpty()) return
        val frame = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = android.graphics.Color.GRAY }
        val label = Paint().apply { textSize = 8f; typeface = com.medinest.professional.core.designsystem.theme.BrandTypeface.regular(context); isAntiAlias = true; color = android.graphics.Color.DKGRAY }
        val left = x0 + 30f
        c.drawRect(left, y0, x0 + w, y0 + h, frame)
        val minT = pts.minOf { it.first }
        val maxT = pts.maxOf { it.first }.let { if (it == minT) minT + 1 else it }
        val vals = pts.map { it.second } + listOfNotNull(b.bandLow, b.bandHigh)
        val minV = vals.min()
        val maxV = vals.max().let { if (it == minV) minV + 1 else it }
        fun px(t: Long) = left + (x0 + w - left) * (t - minT) / (maxT - minT).toFloat()
        fun py(v: Double) = (y0 + h - h * ((v - minV) / (maxV - minV))).toFloat()
        if (b.bandLow != null || b.bandHigh != null) {
            val band = Paint().apply { color = android.graphics.Color.argb(40, 0, 150, 80) }
            c.drawRect(left, py(b.bandHigh ?: maxV), x0 + w, py(b.bandLow ?: minV), band)
        }
        c.drawText(com.medinest.professional.core.designsystem.component.fmtNum(maxV), x0, y0 + 8f, label)
        c.drawText(com.medinest.professional.core.designsystem.component.fmtNum(minV), x0, y0 + h, label)
        val shades = listOf(android.graphics.Color.rgb(15, 127, 116), android.graphics.Color.rgb(255, 128, 111), android.graphics.Color.rgb(61, 139, 253))
        b.series.forEachIndexed { i, (name, s) ->
            val line = Paint().apply { color = shades[i % shades.size]; strokeWidth = 1.5f; isAntiAlias = true }
            s.sortedBy { it.first }.zipWithNext { a, bb -> c.drawLine(px(a.first), py(a.second), px(bb.first), py(bb.second), line) }
            s.forEach { c.drawCircle(px(it.first), py(it.second), 2f, line) }
            c.drawText(name, left + 6f + i * 90f, y0 + 10f, Paint(label).apply { color = shades[i % shades.size] })
        }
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
