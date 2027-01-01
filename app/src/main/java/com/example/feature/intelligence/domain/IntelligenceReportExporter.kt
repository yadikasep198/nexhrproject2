package com.example.feature.intelligence.domain

import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.IntelligenceExportArtifact
import com.example.feature.intelligence.IntelligenceExportFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object IntelligenceReportExporter {
  private fun sanitizeSpreadsheetCell(raw: String): String {
    val clean = raw.replace("\r\n", " ").replace("\n", " ").replace("\r", " ")
    return if (clean.isNotEmpty() && clean[0] in charArrayOf('=', '+', '-', '@', '\t')) "'$clean" else clean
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

  fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  fun buildFileName(
    format: IntelligenceExportFormat,
    timestampMs: Long = System.currentTimeMillis(),
  ): String {
    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMs))
    return "nexhr_intelijen_tenaga_kerja_$ts.${format.extension}"
  }

  fun renderCsvBytes(
    rows: List<Pair<String, String>>,
    companyName: String,
    snapshot: IntelligenceDashboardSnapshot,
  ): ByteArray {
    val sb = StringBuilder()
    sb.append('\uFEFF')
    sb.append("Perusahaan,").append(escapeCsv(companyName)).append("\r\n")
    sb.append("Periode,").append(escapeCsv("${snapshot.periodStart} s/d ${snapshot.periodEnd}")).append("\r\n")
    sb.append("Metrik,Nilai\r\n")
    rows.forEach { (metric, value) ->
      sb.append(escapeCsv(metric)).append(',').append(escapeCsv(value)).append("\r\n")
    }
    return sb.toString().toByteArray(Charsets.UTF_8)
  }

  fun renderXlsxBytes(
    rows: List<Pair<String, String>>,
    companyName: String,
    snapshot: IntelligenceDashboardSnapshot,
  ): ByteArray {
    val sheetXml = buildString {
      append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
      append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
      val allRows = buildList {
        add("Perusahaan" to companyName)
        add("Periode" to "${snapshot.periodStart} s/d ${snapshot.periodEnd}")
        add("Metrik Intelijen" to "Nilai")
        addAll(rows)
      }
      allRows.forEachIndexed { idx, (k, v) ->
        val r = idx + 1
        append("""<row r="$r">""")
        append("""<c r="A$r" t="inlineStr"><is><t>${escapeXml(k)}</t></is></c>""")
        append("""<c r="B$r" t="inlineStr"><is><t>${escapeXml(v)}</t></is></c>""")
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
  <sheets><sheet name="Intelijen" sheetId="1" r:id="rId1"/></sheets>
</workbook>""".trimIndent()

    val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>""".trimIndent()

    val out = ByteArrayOutputStream()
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
      putEntry("xl/worksheets/sheet1.xml", sheetXml)
    }
    return out.toByteArray()
  }

  private fun escapePdfLiteral(raw: String): String =
    raw
      .map { ch -> if (ch.code in 32..126) ch else '-' }
      .joinToString("")
      .replace("\\", "\\\\")
      .replace("(", "\\(")
      .replace(")", "\\)")

  fun renderPortablePdf14Bytes(
    rows: List<Pair<String, String>>,
    companyName: String,
    snapshot: IntelligenceDashboardSnapshot,
  ): ByteArray {
    val lines = buildList {
      add("NexHR — Laporan Eksekutif Intelijen Tenaga Kerja")
      add("Perusahaan: $companyName | Periode: ${snapshot.periodStart} s/d ${snapshot.periodEnd} | Cakupan: ${snapshot.scopeLevel}")
      add("-".repeat(86))
      if (rows.isEmpty()) {
        add("Tidak ada metrik yang tersedia untuk otorisasi/filter saat ini.")
      } else {
        rows.forEach { (k, v) -> add("${k.take(44).padEnd(45, ' ')} : ${v.take(36)}") }
      }
    }

    val linesPerPage = 44
    val pages = lines.chunked(linesPerPage).ifEmpty { listOf(emptyList()) }
    val baos = ByteArrayOutputStream()
    val offsets = mutableListOf<Int>()

    fun writeAscii(text: String) {
      baos.write(text.toByteArray(Charsets.US_ASCII))
    }

    fun startObj(id: Int) {
      offsets.add(baos.size())
      writeAscii("$id 0 obj\n")
    }

    writeAscii("%PDF-1.4\n")
    startObj(1)
    writeAscii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

    val kids = pages.indices.joinToString(" ") { idx -> "${4 + idx * 2} 0 R" }
    startObj(2)
    writeAscii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")

    startObj(3)
    writeAscii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

    pages.forEachIndexed { idx, chunk ->
      val pageId = 4 + idx * 2
      val contentId = pageId + 1
      val streamBody = buildString {
        append("BT\n/F1 10 Tf\n36 800 Td\n15 TL\n")
        chunk.forEachIndexed { li, line ->
          val escaped = escapePdfLiteral(line)
          if (li == 0) append("($escaped) Tj\n") else append("T* ($escaped) Tj\n")
        }
        append("ET\n")
      }
      val streamBytes = streamBody.toByteArray(Charsets.US_ASCII)

      startObj(pageId)
      writeAscii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents $contentId 0 R >>\nendobj\n")

      startObj(contentId)
      writeAscii("<< /Length ${streamBytes.size} >>\nstream\n")
      baos.write(streamBytes)
      writeAscii("endstream\nendobj\n")
    }

    val xrefOffset = baos.size()
    val totalObjects = offsets.size + 1
    writeAscii("xref\n0 $totalObjects\n")
    writeAscii("0000000000 65535 f \n")
    offsets.forEach { off ->
      writeAscii(String.format(Locale.US, "%010d 00000 n \n", off))
    }
    writeAscii("trailer\n<< /Size $totalObjects /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
    return baos.toByteArray()
  }

  fun exportToDirectory(
    outputDir: File,
    snapshot: IntelligenceDashboardSnapshot,
    companyName: String,
    format: IntelligenceExportFormat,
    includeCost: Boolean,
    useCases: IntelligenceUseCases = IntelligenceUseCases(),
  ): Result<IntelligenceExportArtifact> = runCatching {
    if (!outputDir.exists()) outputDir.mkdirs()
    val rows = useCases.formatExportRows(snapshot, includeCost)
    val bytes = when (format) {
      IntelligenceExportFormat.CSV -> renderCsvBytes(rows, companyName, snapshot)
      IntelligenceExportFormat.XLSX -> renderXlsxBytes(rows, companyName, snapshot)
      IntelligenceExportFormat.PDF -> renderPortablePdf14Bytes(rows, companyName, snapshot)
    }
    val fileName = buildFileName(format)
    val target = File(outputDir, fileName)
    val baseCanonical = outputDir.canonicalPath + File.separator
    val targetCanonical = target.canonicalPath
    require(targetCanonical.startsWith(baseCanonical)) { "Path ekspor tidak valid." }

    target.writeBytes(bytes)
    IntelligenceExportArtifact(
      fileName = fileName,
      filePath = targetCanonical,
      format = format,
      rowCount = rows.size,
      fileSizeBytes = bytes.size.toLong(),
      sha256Hex = sha256(bytes),
    )
  }
}
