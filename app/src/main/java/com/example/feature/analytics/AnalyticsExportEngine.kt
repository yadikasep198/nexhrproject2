package com.example.feature.analytics

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * NEXHR PHASE 03F — REAL REPORT EXPORT ENGINE (ZERO THIRD-PARTY DEPENDENCIES)
 *
 * Supports:
 * - CSV (RFC 4180 + formula-injection neutralization for Excel/Sheets safety)
 * - XLSX (valid OOXML minimal spreadsheet ZIP using standard java.util.zip)
 * - PDF (native android.graphics.pdf.PdfDocument with pagination)
 *
 * Never claims success until real bytes are generated and written to disk with SHA-256 checksum.
 */
data class ExportArtifact(
  val fileName: String,
  val filePath: String,
  val format: ExportFormat,
  val rowCount: Int,
  val fileSizeBytes: Long,
  val sha256Hex: String,
)

object AnalyticsExportEngine {

  private fun sanitizeSpreadsheetCell(raw: String): String {
    val trimmed = raw.replace("\r\n", " ").replace("\n", " ").replace("\r", " ")
    return if (trimmed.isNotEmpty() && trimmed[0] in charArrayOf('=', '+', '-', '@', '\t')) {
      "'$trimmed"
    } else {
      trimmed
    }
  }

  private fun escapeCsv(value: String): String {
    val safe = sanitizeSpreadsheetCell(value)
    return if (safe.contains(',') || safe.contains('"') || safe.contains('\n')) {
      "\"${safe.replace("\"", "\"\"")}\""
    } else {
      safe
    }
  }

  private fun escapeXml(value: String): String =
    sanitizeSpreadsheetCell(value)
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;")

  private fun columnLetter(index: Int): String {
    var i = index
    val sb = StringBuilder()
    while (i >= 0) {
      sb.insert(0, ('A' + (i % 26)))
      i = (i / 26) - 1
    }
    return sb.toString()
  }

  fun sha256(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
  }

  fun buildFileName(category: ReportCategory, format: ExportFormat, timestampMs: Long = System.currentTimeMillis()): String {
    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMs))
    return "nexhr_${category.name.lowercase(Locale.US)}_$ts.${format.extension}"
  }

  fun renderCsvBytes(result: ReportExecutionResult): ByteArray {
    val sb = StringBuilder()
    // UTF-8 BOM so Indonesian Excel displays accented/special characters properly
    sb.append('\uFEFF')
    sb.append(result.columns.joinToString(",") { escapeCsv(it) }).append("\r\n")
    result.rows.forEach { row ->
      sb.append(result.columns.joinToString(",") { col -> escapeCsv(row[col].orEmpty()) }).append("\r\n")
    }
    return sb.toString().toByteArray(Charsets.UTF_8)
  }

  fun renderXlsxBytes(result: ReportExecutionResult): ByteArray {
    val out = ByteArrayOutputStream()
    val sheetRows = buildString {
      append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
      append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
      append("""<row r="1">""")
      result.columns.forEachIndexed { idx, col ->
        val cellRef = "${columnLetter(idx)}1"
        append("""<c r="$cellRef" t="inlineStr"><is><t>${escapeXml(col)}</t></is></c>""")
      }
      append("</row>")
      result.rows.forEachIndexed { rowIdx, row ->
        val rNum = rowIdx + 2
        append("""<row r="$rNum">""")
        result.columns.forEachIndexed { colIdx, col ->
          val cellRef = "${columnLetter(colIdx)}$rNum"
          val valStr = row[col].orEmpty()
          append("""<c r="$cellRef" t="inlineStr"><is><t>${escapeXml(valStr)}</t></is></c>""")
        }
        append("</row>")
      }
      append("</sheetData></worksheet>")
    }

    val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>""".trimIndent()

    val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".trimIndent()

    val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="NexHR" sheetId="1" r:id="rId1"/></sheets>
</workbook>""".trimIndent()

    val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>""".trimIndent()

    ZipOutputStream(out).use { zip ->
      fun putEntry(name: String, xml: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(xml.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
      }
      putEntry("[Content_Types].xml", contentTypes)
      putEntry("_rels/.rels", rootRels)
      putEntry("xl/workbook.xml", workbook)
      putEntry("xl/_rels/workbook.xml.rels", wbRels)
      putEntry("xl/worksheets/sheet1.xml", sheetRows)
    }
    return out.toByteArray()
  }

  private fun escapePdfLiteral(raw: String): String =
    raw
      .replace("\\", "\\\\")
      .replace("(", "\\(")
      .replace(")", "\\)")
      .replace("\r", " ")
      .replace("\n", " ")

  internal fun renderPortablePdf14Bytes(result: ReportExecutionResult, companyName: String): ByteArray {
    val rowsPerPage = 28
    val safeRows = result.rows
    val pageCount = maxOf(1, (safeRows.size + rowsPerPage - 1) / rowsPerPage)
    val objects = mutableListOf<String>()

    // 1: Catalog, 2: Pages, 3: Font Helvetica
    objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
    val firstPageObjNum = 4
    val pageObjNums = (0 until pageCount).map { firstPageObjNum + it * 2 }
    objects.add("2 0 obj\n<< /Type /Pages /Kids [${pageObjNums.joinToString(" ") { "$it 0 R" }}] /Count $pageCount >>\nendobj\n")
    objects.add("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

    for (p in 0 until pageCount) {
      val pageObjNum = firstPageObjNum + p * 2
      val contentObjNum = pageObjNum + 1
      val stream = buildString {
        append("BT\n/F1 13 Tf\n36 560 Td\n(${escapePdfLiteral("NexHR - Laporan ${result.category.label}")}) Tj\n")
        append("/F1 9 Tf\n0 -16 Td\n(${escapePdfLiteral("$companyName | Periode: ${result.periodStart} s/d ${result.periodEnd} | Hal ${p + 1}/$pageCount")}) Tj\n")
        append("/F1 8 Tf\n0 -20 Td\n(${escapePdfLiteral(result.columns.joinToString(" | "))}) Tj\n")
        val start = p * rowsPerPage
        val end = minOf(safeRows.size, start + rowsPerPage)
        if (safeRows.isEmpty()) {
          append("0 -14 Td\n(Tidak ada data operasional untuk filter yang dipilih.) Tj\n")
        } else {
          for (i in start until end) {
            val rowLine = result.columns.joinToString(" | ") { col -> rowLineValue(safeRows[i][col]) }
            append("0 -14 Td\n(${escapePdfLiteral(rowLine)}) Tj\n")
          }
        }
        append("ET\n")
      }
      val streamBytes = stream.toByteArray(Charsets.ISO_8859_1)
      objects.add("$pageObjNum 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 842 595] /Resources << /Font << /F1 3 0 R >> >> /Contents $contentObjNum 0 R >>\nendobj\n")
      objects.add("$contentObjNum 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n${String(streamBytes, Charsets.ISO_8859_1)}endstream\nendobj\n")
    }

    val sb = StringBuilder("%PDF-1.4\n")
    val offsets = mutableListOf<Int>()
    for (obj in objects) {
      offsets.add(sb.toString().toByteArray(Charsets.ISO_8859_1).size)
      sb.append(obj)
    }
    val xrefStart = sb.toString().toByteArray(Charsets.ISO_8859_1).size
    sb.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { off ->
      sb.append(String.format(Locale.US, "%010d 00000 n \n", off))
    }
    sb.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
    return sb.toString().toByteArray(Charsets.ISO_8859_1)
  }

  private fun rowLineValue(v: String?): String = (v ?: "-").take(40)

  fun renderPdfBytes(result: ReportExecutionResult, companyName: String): ByteArray {
    return try {
      val doc = PdfDocument()
      val pageWidth = 842
      val pageHeight = 595
      val margin = 32f
      val headerPaint = Paint().apply { textSize = 14f; isFakeBoldText = true; isAntiAlias = true }
      val subPaint = Paint().apply { textSize = 9f; isAntiAlias = true }
      val cellPaint = Paint().apply { textSize = 8f; isAntiAlias = true }
      val lineHeight = 16f
      val rowsPerPage = 28

      val safeRows = result.rows.ifEmpty { emptyList() }
      val pageCount = maxOf(1, (safeRows.size + rowsPerPage - 1) / rowsPerPage)
      val colCount = maxOf(1, result.columns.size)
      val colWidth = (pageWidth - margin * 2f) / colCount.toFloat()

      for (p in 0 until pageCount) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, p + 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas
        var y = margin + 12f
        canvas.drawText("NexHR — Laporan ${result.category.label}", margin, y, headerPaint)
        y += 14f
        canvas.drawText(
          "$companyName • Periode: ${result.periodStart} s/d ${result.periodEnd} • Baris: ${result.rowCount} • Hal ${p + 1}/$pageCount",
          margin,
          y,
          subPaint,
        )
        y += 20f

        result.columns.forEachIndexed { cIdx, col ->
          canvas.drawText(col.take(18), margin + cIdx * colWidth, y, cellPaint.apply { isFakeBoldText = true })
        }
        cellPaint.isFakeBoldText = false
        y += lineHeight

        val start = p * rowsPerPage
        val end = minOf(safeRows.size, start + rowsPerPage)
        if (safeRows.isEmpty()) {
          canvas.drawText("Tidak ada data operasional untuk filter yang dipilih.", margin, y, subPaint)
        } else {
          for (i in start until end) {
            val row = safeRows[i]
            result.columns.forEachIndexed { cIdx, col ->
              canvas.drawText(row[col].orEmpty().take(20), margin + cIdx * colWidth, y, cellPaint)
            }
            y += lineHeight
          }
        }
        doc.finishPage(page)
      }

      val out = ByteArrayOutputStream()
      doc.writeTo(out)
      doc.close()
      val bytes = out.toByteArray()
      if (bytes.size >= 32) bytes else renderPortablePdf14Bytes(result, companyName)
    } catch (_: Throwable) {
      renderPortablePdf14Bytes(result, companyName)
    }
  }

  fun writeExportToAppCache(
    context: Context,
    result: ReportExecutionResult,
    format: ExportFormat,
    companyName: String,
  ): Result<ExportArtifact> = runCatching {
    val bytes = when (format) {
      ExportFormat.CSV -> renderCsvBytes(result)
      ExportFormat.XLSX -> renderXlsxBytes(result)
      ExportFormat.PDF -> renderPdfBytes(result, companyName)
    }
    val dir = File(context.cacheDir, "nexhr_exports").apply { mkdirs() }
    val fileName = buildFileName(result.category, format)
    val target = File(dir, fileName)
    val baseCanonical = dir.canonicalPath + File.separator
    val targetCanonical = target.canonicalPath
    require(targetCanonical.startsWith(baseCanonical)) { "Path ekspor tidak valid." }

    target.writeBytes(bytes)
    ExportArtifact(
      fileName = fileName,
      filePath = targetCanonical,
      format = format,
      rowCount = result.rowCount,
      fileSizeBytes = bytes.size.toLong(),
      sha256Hex = sha256(bytes),
    )
  }
}
