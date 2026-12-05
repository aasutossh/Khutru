package app.khutru.ui.reports

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import app.khutru.core.report.Cell
import app.khutru.core.report.CsvExport
import app.khutru.core.report.ReportTable
import app.khutru.core.report.XlsxExport
import app.khutru.ui.i18n.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.math.BigDecimal

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel (XLSX)"),
    CSV("csv", "text/csv", "CSV"),
    PNG("png", "image/png", "Chart image (PNG)"),
    JSON("json", "application/json", "JSON"),
}

/** Writes a report table to a cache file and opens the Android share sheet. */
object Exporter {
    suspend fun share(context: Context, table: ReportTable, format: ExportFormat) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            // \p{M}: Nepali vowel signs are marks, so a Nepali title keeps its words whole in the file name.
            val safe = table.title.replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), "-").trim('-').ifEmpty { "report" }
            val f = File(dir, "khutru-$safe-${System.currentTimeMillis() / 1000}.${format.ext}")
            f.outputStream().use { out ->
                when (format) {
                    ExportFormat.CSV -> CsvExport.write(table, out)
                    ExportFormat.XLSX -> XlsxExport.write(table, out)
                    ExportFormat.JSON -> out.write(json(table).toByteArray())
                    ExportFormat.PDF -> pdf(table, out)
                    ExportFormat.PNG -> png(table).compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
            f
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".exports", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, table.title)
            clipData = ClipData.newRawUri(table.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, t("Share {0}", table.title)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun json(t: ReportTable): String = buildJsonObject {
        put("title", t.title)
        put("columns", JsonArray(t.columns.map(::JsonPrimitive)))
        put("rows", JsonArray(t.rows.map { r ->
            JsonArray(r.map { c -> when (c) { is Cell.Number -> JsonPrimitive(c.value); is Cell.Text -> JsonPrimitive(c.value) } })
        }))
        put("notes", JsonArray(t.notes.map(::JsonPrimitive)))
    }.toString()

    private fun cellText(c: Cell) = when (c) {
        is Cell.Text -> c.value
        // Plain 0-9 digits even when the phone is set to Nepali, so spreadsheets read the numbers.
        is Cell.Number -> "%,.2f".format(java.util.Locale.US, c.value)
    }

    /** A4 pages; numeric columns right-aligned; header repeated on each page. */
    private fun pdf(t: ReportTable, out: java.io.OutputStream) {
        val doc = PdfDocument()
        val w = 595; val h = 842; val margin = 36f
        val title = Paint().apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val head = Paint().apply { textSize = 9f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val body = Paint().apply { textSize = 9f; isAntiAlias = true }
        val small = Paint().apply { textSize = 8f; color = Color.DKGRAY; isAntiAlias = true }
        val line = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.5f }
        val numeric = t.columns.indices.map { i -> t.rows.isNotEmpty() && t.rows.all { it[i] is Cell.Number || (it[i] as? Cell.Text)?.value.isNullOrEmpty() } && t.rows.any { it[i] is Cell.Number } }
        val usable = w - 2 * margin
        // Text columns get double width.
        val weights = numeric.map { if (it) 1f else 2f }
        val colW = weights.map { it / weights.sum() * usable }
        val rowH = 14f
        var page = 0
        var y = 0f
        var canvas: Canvas? = null
        var current: PdfDocument.Page? = null
        fun fit(s: String, p: Paint, width: Float): String {
            if (p.measureText(s) <= width) return s
            var e = s
            while (e.isNotEmpty() && p.measureText("$e…") > width) e = e.dropLast(1)
            return "$e…"
        }
        fun drawRow(cells: List<String>, p: Paint) {
            var x = margin
            cells.forEachIndexed { i, s ->
                val txt = fit(s, p, colW[i] - 6)
                if (numeric[i]) canvas!!.drawText(txt, x + colW[i] - 4 - p.measureText(txt), y, p) else canvas!!.drawText(txt, x + 2, y, p)
                x += colW[i]
            }
            canvas!!.drawLine(margin, y + 4, w - margin, y + 4, line)
            y += rowH
        }
        fun newPage() {
            current?.let { doc.finishPage(it) }
            page++
            current = doc.startPage(PdfDocument.PageInfo.Builder(w, h, page).create())
            canvas = current!!.canvas
            y = margin + 16
            if (page == 1) {
                canvas!!.drawText(t.title, margin, y, title); y += 14
                t.notes.forEach { canvas!!.drawText(fit(it, small, usable), margin, y, small); y += 11 }
                y += 8
            }
            drawRow(t.columns, head)
        }
        newPage()
        t.rows.forEach { r ->
            if (y > h - margin - 20) newPage()
            drawRow(r.map(::cellText), body)
        }
        canvas!!.drawText(app.khutru.ui.i18n.t("Page {0}", page), w - margin - 40, h - 20f, small)
        doc.finishPage(current!!)
        doc.writeTo(out)
        doc.close()
    }

    /** Horizontal bar chart of the first text column against the first numeric column. */
    private fun png(t: ReportTable): Bitmap {
        val labelCol = t.columns.indices.firstOrNull { i -> t.rows.any { it[i] is Cell.Text && (it[i] as Cell.Text).value.isNotEmpty() } } ?: 0
        val valueCol = t.columns.indices.firstOrNull { i -> t.rows.any { it[i] is Cell.Number } } ?: 1
        val data = t.rows.mapNotNull { r -> ((r[valueCol] as? Cell.Number)?.value)?.let { cellText(r[labelCol]) to it } }.take(30)
        val width = 1080; val barH = 44; val top = 150; val left = 360f; val right = 60f
        val height = top + data.size * barH + 80
        val bmp = Bitmap.createBitmap(width, height.coerceAtLeast(300), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val title = Paint().apply { textSize = 44f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true; color = Color.rgb(40, 30, 25) }
        val label = Paint().apply { textSize = 28f; isAntiAlias = true; color = Color.rgb(60, 60, 60) }
        val value = Paint().apply { textSize = 26f; isAntiAlias = true; color = Color.rgb(60, 60, 60) }
        val pos = Paint().apply { color = Color.rgb(200, 100, 45); isAntiAlias = true }
        val neg = Paint().apply { color = Color.rgb(186, 26, 26); isAntiAlias = true }
        c.drawText(t.title, 40f, 70f, title)
        c.drawText(t.columns.getOrElse(valueCol) { "" }, 40f, 115f, label)
        val max = data.maxOfOrNull { it.second.abs() }?.takeIf { it > BigDecimal.ZERO } ?: BigDecimal.ONE
        data.forEachIndexed { i, (name, v) ->
            val y = top + i * barH
            var n = name
            while (n.isNotEmpty() && label.measureText(n) > left - 50) n = n.dropLast(1)
            c.drawText(n, 40f, y + 30f, label)
            val len = (v.abs().toFloat() / max.toFloat()) * (width - left - right - 160)
            c.drawRoundRect(RectF(left, y + 8f, left + len.coerceAtLeast(2f), y + barH - 8f), 8f, 8f, if (v.signum() < 0) neg else pos)
            c.drawText("%,.0f".format(java.util.Locale.US, v),left + len + 12, y + 30f, value)
        }
        c.drawText(t.notes.firstOrNull().orEmpty(), 40f, height - 30f, value)
        return bmp
    }
}
