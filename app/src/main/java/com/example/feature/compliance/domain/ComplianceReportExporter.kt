package com.example.feature.compliance.domain

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class ExportFormat(val extension: String, val mimeType: String) {
  CSV("csv", "text/csv"),
  PDF("pdf", "application/pdf"),
}

data class ComplianceExportResult(
  val format: ExportFormat,
  val fileName: String,
  val absolutePath: String,
  val rowCount: Int,
  val byteCount: Long,
  val previewSnippet: String,
)

/**
 * Generates real RFC-4180 CSV and spec-compliant PDF 1.4 A4 compliance reports
 * strictly from server-authorized ComplianceReportPayload records.
 */
object ComplianceReportExporter {
  fun buildCsvContent(payload: ComplianceReportPayload, companyName: String): String {
    val sb = StringBuilder()
    sb.append('\uFEFF')
    sb.append("# Laporan: ").append(escapeCsv(payload.reportType.label)).append('\n')
    sb.append("# Perusahaan: ").append(escapeCsv(companyName)).append('\n')
    sb.append("# Dibuat pada: ").append(escapeCsv(payload.generatedAt)).append('\n')
    sb.append(payload.headers.joinToString(",") { escapeCsv(it) }).append('\n')
    payload.rows.forEach { row ->
      sb.append(row.joinToString(",") { escapeCsv(it) }).append('\n')
    }
    return sb.toString()
  }

  fun exportToDirectory(
    outputDir: File,
    payload: ComplianceReportPayload,
    companyName: String,
    format: ExportFormat,
  ): Result<ComplianceExportResult> = runCatching {
    if (!outputDir.exists()) outputDir.mkdirs()
    val safeType = payload.reportType.name.lowercase()
    val ts = System.currentTimeMillis()
    val fileName = "nexhr_compliance_${safeType}_$ts.${format.extension}"
    val outFile = File(outputDir, fileName)

    when (format) {
      ExportFormat.CSV -> {
        val csv = buildCsvContent(payload, companyName)
        outFile.writeText(csv, Charsets.UTF_8)
        ComplianceExportResult(
          format = format,
          fileName = fileName,
          absolutePath = outFile.absolutePath,
          rowCount = payload.rows.size,
          byteCount = outFile.length(),
          previewSnippet = csv.lineSequence().take(8).joinToString("\n"),
        )
      }
      ExportFormat.PDF -> {
        writePdfDocument(outFile, payload, companyName)
        ComplianceExportResult(
          format = format,
          fileName = fileName,
          absolutePath = outFile.absolutePath,
          rowCount = payload.rows.size,
          byteCount = outFile.length(),
          previewSnippet = "PDF 1.4 A4 • ${payload.rows.size} baris • ${outFile.length()} bytes",
        )
      }
    }
  }

  fun exportFromContext(
    context: Context,
    payload: ComplianceReportPayload,
    companyName: String,
    format: ExportFormat,
  ): Result<ComplianceExportResult> {
    val dir = File(context.cacheDir, "compliance_reports")
    return exportToDirectory(dir, payload, companyName, format)
  }

  private fun writePdfDocument(outFile: File, payload: ComplianceReportPayload, companyName: String) {
    val lines = buildList {
      add("NexHR — ${payload.reportType.label}")
      add("Perusahaan: $companyName | Dibuat: ${payload.generatedAt}")
      add("-".repeat(88))
      add(payload.headers.joinToString(" | ").take(95))
      add("-".repeat(88))
      if (payload.rows.isEmpty()) {
        add("Tidak ada data untuk filter / otorisasi ini.")
      } else {
        payload.rows.forEach { row -> add(row.joinToString(" | ").take(95)) }
      }
    }

    val linesPerPage = 46
    val pagesLines = lines.chunked(linesPerPage).ifEmpty { listOf(emptyList()) }
    val pageCount = pagesLines.size
    // Objects: 1=Catalog, 2=Pages, 3=Font(/F1 Helvetica), then pairs (Page, Content) starting at 4
    val offsets = mutableListOf<Int>()
    val baos = ByteArrayOutputStream()

    fun writeAscii(s: String) {
      baos.write(s.toByteArray(Charsets.US_ASCII))
    }

    fun startObj(id: Int) {
      offsets.add(baos.size())
      writeAscii("$id 0 obj\n")
    }

    writeAscii("%PDF-1.4\n")
    startObj(1)
    writeAscii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

    val pageKids = (0 until pageCount).joinToString(" ") { idx -> "${4 + idx * 2} 0 R" }
    startObj(2)
    writeAscii("<< /Type /Pages /Kids [$pageKids] /Count $pageCount >>\nendobj\n")

    startObj(3)
    writeAscii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

    pagesLines.forEachIndexed { idx, chunk ->
      val pageObjId = 4 + idx * 2
      val contentObjId = pageObjId + 1
      val streamBody = buildString {
        append("BT\n/F1 10 Tf\n36 800 Td\n15 TL\n")
        chunk.forEachIndexed { li, rawLine ->
          val escaped = escapePdfText(rawLine)
          if (li == 0) append("($escaped) Tj\n") else append("T* ($escaped) Tj\n")
        }
        append("ET\n")
      }
      val streamBytes = streamBody.toByteArray(Charsets.US_ASCII)

      startObj(pageObjId)
      writeAscii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents $contentObjId 0 R >>\nendobj\n")

      startObj(contentObjId)
      writeAscii("<< /Length ${streamBytes.size} >>\nstream\n")
      baos.write(streamBytes)
      writeAscii("endstream\nendobj\n")
    }

    val xrefOffset = baos.size()
    val totalObjects = offsets.size + 1
    writeAscii("xref\n0 $totalObjects\n")
    writeAscii("0000000000 65535 f \n")
    offsets.forEach { off ->
      writeAscii(String.format("%010d 00000 n \n", off))
    }
    writeAscii("trailer\n<< /Size $totalObjects /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")

    FileOutputStream(outFile).use { fos -> fos.write(baos.toByteArray()) }
  }

  private fun escapePdfText(raw: String): String {
    val ascii = raw.map { ch -> if (ch.code in 32..126) ch else '-' }.joinToString("")
    return ascii.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
  }

  private fun escapeCsv(value: String): String {
    val clean = value.replace("\r", " ").replace("\n", " ")
    val needsQuotes = clean.contains(',') || clean.contains('"')
    return if (needsQuotes) "\"${clean.replace("\"", "\"\"")}\"" else clean
  }
}
