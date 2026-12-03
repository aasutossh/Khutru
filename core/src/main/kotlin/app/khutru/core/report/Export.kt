package app.khutru.core.report

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A cell: text, or a number (already in major units, e.g. 1234.50). */
sealed interface Cell {
    data class Text(val value: String) : Cell
    data class Number(val value: BigDecimal) : Cell
}

/** A table ready for export. Every report screen produces one. */
data class ReportTable(val title: String, val columns: List<String>, val rows: List<List<Cell>>, val notes: List<String> = emptyList()) {
    init {
        require(rows.all { it.size == columns.size }) { "every row needs ${columns.size} cells" }
    }
}

fun text(s: String): Cell = Cell.Text(s)
fun num(v: BigDecimal): Cell = Cell.Number(v)

/** RFC 4180 CSV with a UTF-8 BOM so Excel shows Nepali text correctly. Formula-looking text is defused. */
object CsvExport {
    fun write(t: ReportTable, out: OutputStream) {
        out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        val sb = StringBuilder()
        sb.append(t.columns.joinToString(",") { quote(it) }).append("\r\n")
        t.rows.forEach { r ->
            sb.append(r.joinToString(",") { c ->
                when (c) {
                    is Cell.Number -> c.value.toPlainString()
                    is Cell.Text -> quote(c.value)
                }
            }).append("\r\n")
        }
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    fun toBytes(t: ReportTable): ByteArray = ByteArrayOutputStream().also { write(t, it) }.toByteArray()

    private fun quote(raw: String): String {
        // Cells starting with = + - @ are run as formulas by spreadsheet apps (CSV injection).
        val s = if (raw.isNotEmpty() && raw[0] in "=+-@\t\r") "'$raw" else raw
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}

/** Minimal Office Open XML workbook: one sheet, inline strings, numeric cells, bold header, frozen first row. */
object XlsxExport {
    fun write(t: ReportTable, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, xml: String) {
                z.putNextEntry(ZipEntry(name)); z.write(xml.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="${esc(sheetName(t.title))}" sheetId="1" r:id="rId1"/></sheets>
</workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""")
            // Style 1: bold (header). Style 2: #,##0.00 numbers.
            put("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>
<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>
</styleSheet>""")
            val sb = StringBuilder()
            sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
<sheetData>""")
            fun row(index: Int, cells: List<Cell>, header: Boolean) {
                sb.append("<row r=\"$index\">")
                cells.forEachIndexed { i, c ->
                    val ref = colName(i) + index
                    when (c) {
                        is Cell.Number -> sb.append("<c r=\"$ref\" s=\"2\"><v>${c.value.toPlainString()}</v></c>")
                        is Cell.Text -> sb.append("<c r=\"$ref\" t=\"inlineStr\"${if (header) " s=\"1\"" else ""}><is><t xml:space=\"preserve\">${esc(c.value)}</t></is></c>")
                    }
                }
                sb.append("</row>")
            }
            row(1, t.columns.map(::text), header = true)
            t.rows.forEachIndexed { i, r -> row(i + 2, r, header = false) }
            t.notes.forEachIndexed { i, n -> row(t.rows.size + 3 + i, listOf(text(n)), header = false) }
            sb.append("</sheetData></worksheet>")
            put("xl/worksheets/sheet1.xml", sb.toString())
        }
    }

    fun toBytes(t: ReportTable): ByteArray = ByteArrayOutputStream().also { write(t, it) }.toByteArray()

    /** 0 -> A, 25 -> Z, 26 -> AA. */
    fun colName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun sheetName(title: String): String =
        title.replace(Regex("""[\\/?*\[\]:]"""), " ").take(31).ifBlank { "Report" }

    private fun esc(s: String): String = buildString {
        s.forEach { ch ->
            when {
                ch == '&' -> append("&amp;"); ch == '<' -> append("&lt;"); ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                // XML 1.0 forbids most control characters.
                ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                else -> append(ch)
            }
        }
    }
}
