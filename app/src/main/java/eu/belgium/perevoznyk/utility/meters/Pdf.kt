package eu.belgium.perevoznyk.utility.meters

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import eu.belgium.perevoznyk.utility.meters.core.Meter
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream

/** color 0 = normal text color. */
data class Cell(val text: String, val color: Int = 0, val bold: Boolean = false)
data class Section(val meter: Meter?, val title: String, val color: Int, val header: List<String>, val rows: List<List<Cell>>, val note: String? = null)
data class Report(val name: String, val title: String, val sections: List<Section>)

private const val W = 595
private const val H = 842
private const val M = 36f
private const val ROW = 17f

fun Report.toPdf(): ByteArray {
    val doc = PdfDocument()
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
    val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
    val fill = Paint()
    var number = 0
    lateinit var page: PdfDocument.Page
    lateinit var c: Canvas
    var y = 0f

    fun newPage() {
        if (number > 0) doc.finishPage(page)
        number++
        page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
        c = page.canvas
        bold.textSize = 18f; bold.color = 0xFF00677D.toInt()
        c.drawText(title, M, M + 8, bold)
        bold.textSize = 10f
        text.color = 0xFF666666.toInt()
        c.drawText("Page $number · ${java.time.LocalDate.now()}", W - M - 100, H - 20f, text)
        y = M + 30
    }

    fun line(cells: List<Cell>, paint: Paint) {
        val col = (W - 2 * M) / cells.size
        cells.forEachIndexed { i, cell ->
            val p = if (cell.bold) bold else paint
            p.color = if (cell.color == 0) 0xFF1B1B1F.toInt() else cell.color
            val x = if (i == 0) M + 6 else M + col * (i + 1) - 6 - p.measureText(cell.text)
            c.drawText(cell.text, x, y + 12, p)
        }
        y += ROW
    }

    fun heading(s: Section) {
        fill.color = s.color
        c.drawRoundRect(M, y, W - M, y + 20, 6f, 6f, fill)
        bold.color = -1
        c.drawText(s.title, M + 6, y + 14, bold)
        y += 22
        if (s.header.isNotEmpty()) line(s.header.map { Cell(it, 0xFF555555.toInt()) }, bold)
    }

    newPage()
    for (s in sections) {
        if (y + 22 + ROW * 4 > H - M) newPage()
        heading(s)
        s.rows.forEachIndexed { i, row ->
            if (y + ROW > H - M) { newPage(); heading(s) }
            if (i % 2 == 1) { fill.color = 0xFFF1F4F6.toInt(); c.drawRect(M, y, W - M, y + ROW, fill) }
            line(row, text)
        }
        s.note?.let { line(listOf(Cell(it, 0xFF8E24AA.toInt())), bold) }
        y += 12
    }
    doc.finishPage(page)
    return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
}

/** [context] must be an Activity. */
fun Report.print(context: Context) {
    val bytes = toPdf()
    val report = this
    context.getSystemService(PrintManager::class.java).print(report.title, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(PrintDocumentInfo.Builder(report.name).build(), true)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
            try {
                FileOutputStream(dest.fileDescriptor).use { it.write(bytes) }
                cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                cb.onWriteFailed(e.message)
            }
        }
    }, null)
}
