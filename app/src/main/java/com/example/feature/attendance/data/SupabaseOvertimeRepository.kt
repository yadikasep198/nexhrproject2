package com.example.feature.attendance.data

import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.OvertimePolicy
import com.example.feature.attendance.domain.OvertimeRepository
import com.example.feature.attendance.domain.OvertimeRequest
import com.example.feature.attendance.domain.SyncStatus
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/**
 * Live tenant-scoped overtime adapter. Employee identity is always derived by Supabase
 * from auth.uid() and active membership; the Android client never sends employee_id.
 */
class SupabaseOvertimeRepository(
  private val tenantIdProvider: () -> String?,
  private val accessTokenProvider: suspend () -> String?,
  private val dataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(),
) : OvertimeRepository {
  private val versions = ConcurrentHashMap<String, Int>()

  override suspend fun getPolicy(): Result<OvertimePolicy> = safely {
    val tenantId = requireTenant()
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val response = dataSource.callAction(
      bearerJwt = requireToken(),
      action = "get_overtime_policy",
      tenantId = tenantId,
      extra = JSONObject().put("work_date", today).put("work_system", "FIVE_DAY"),
    )
    if (!response.optBoolean("configured", false)) {
      throw IllegalStateException(
        response.optString(
          "message",
          "Kebijakan lembur tenant belum dikonfigurasi dan diverifikasi HR.",
        ),
      )
    }
    val rule = response.optJSONObject("rule")
      ?: throw IllegalStateException("Data aturan lembur server tidak lengkap.")
    val statutoryDaily = rule.optInt("statutory_daily_max_minutes", 0)
    val companyDaily = rule.optInt("company_daily_max_minutes", 0)
    if (statutoryDaily <= 0) throw IllegalStateException("Batas harian pada kebijakan lembur tidak valid.")
    val dailyLimit = if (companyDaily > 0) minOf(statutoryDaily, companyDaily) else statutoryDaily
    val companyMonthly = rule.optInt("company_monthly_max_minutes", 0)
    val budget = response.optJSONObject("budget")
    val budgetLimit = if (budget != null && budget.optBoolean("block_on_budget_exceeded", false)) {
      (budget.optDouble("max_hours_quota", 0.0) * 60.0).toInt().takeIf { it > 0 }
    } else null
    val monthlyLimit = listOfNotNull(companyMonthly.takeIf { it > 0 }, budgetLimit).minOrNull() ?: 0
    val legalBasis = rule.optString("legal_basis").ifBlank { "Dasar hukum belum dicantumkan." }
    val ruleName = rule.optString("rule_name").ifBlank { "Kebijakan lembur tenant" }
    OvertimePolicy(
      minMinutesPerRequest = 30,
      maxMinutesPerDay = dailyLimit,
      maxMinutesPerMonth = monthlyLimit,
      allowHolidayOvertime = false,
      requireWorkDone = true,
      policyNotice = "$ruleName • $legalBasis",
    )
  }

  override suspend fun getRequests(): Result<List<OvertimeRequest>> = safely {
    val tenantId = requireTenant()
    val response = dataSource.callAction(
      bearerJwt = requireToken(),
      action = "list_overtime_requests",
      tenantId = tenantId,
      extra = JSONObject().put("limit", 200),
    )
    val rows = response.optJSONArray("items")
      ?: throw IllegalStateException("Respons lembur dari server tidak memiliki items.")
    buildList {
      for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i)
          ?: throw IllegalStateException("Data lembur dari server tidak valid.")
        if (row.optString("tenant_id") != tenantId) {
          throw SecurityException("Respons lembur mengandung data tenant lain.")
        }
        val request = mapRequest(row, tenantId)
        versions[request.id] = row.optInt("version", 1).coerceAtLeast(1)
        add(request)
      }
    }.sortedByDescending { it.date }
  }

  override suspend fun submitRequest(
    request: OvertimeRequest,
    saveAsDraft: Boolean,
  ): Result<OvertimeRequest> = safely {
    val tenantId = requireTenant()
    val key = UUID.randomUUID().toString()
    val payload = JSONObject()
      .put("work_date", request.date.toIsoString())
      .put("planned_start_at", timestamp(request.date, request.startTime))
      .put("planned_end_at", timestamp(request.date, request.endTime, request.crossesMidnight))
      .put("overtime_type", "PLANNED")
      .put("workday_type", "WORKDAY")
      .put("work_system", "FIVE_DAY")
      .put("reason", request.reason.trim())
      .put("work_done", request.workDone.trim())
      .put("save_as_draft", saveAsDraft)
      .put("idempotency_key", key)
    val response = dataSource.callAction(
      bearerJwt = requireToken(),
      action = "submit_overtime_request",
      tenantId = tenantId,
      extra = payload,
    )
    val row = response.optJSONObject("request")
      ?: throw IllegalStateException("Server tidak mengembalikan data pengajuan lembur.")
    val saved = mapRequest(row, tenantId)
    versions[saved.id] = row.optInt("version", 1).coerceAtLeast(1)
    saved
  }

  override suspend fun cancelRequest(requestId: String): Result<OvertimeRequest> = safely {
    require(requestId.isNotBlank()) { "ID pengajuan lembur tidak valid." }
    val tenantId = requireTenant()
    val version = versions[requestId]
      ?: getRequests().getOrThrow().firstOrNull { it.id == requestId }?.let { versions[requestId] }
      ?: throw IllegalStateException("Versi pengajuan tidak tersedia. Muat ulang daftar lembur.")
    dataSource.callAction(
      bearerJwt = requireToken(),
      action = "cancel_overtime_request",
      tenantId = tenantId,
      extra = JSONObject()
        .put("request_id", requestId)
        .put("expected_version", version)
        .put("reason", "Dibatalkan oleh pemilik pengajuan melalui aplikasi."),
    )
    getRequests().getOrThrow().firstOrNull { it.id == requestId }
      ?: throw IllegalStateException("Pengajuan tidak ditemukan setelah pembatalan.")
  }

  private fun mapRequest(row: JSONObject, tenantId: String): OvertimeRequest {
    val date = AttendanceDate.parseIso(row.optString("work_date"))
      ?: throw IllegalStateException("Tanggal lembur dari server tidak valid.")
    val startRaw = row.optString("planned_start_at")
    val endRaw = row.optString("planned_end_at")
    val start = parseClock(startRaw)
      ?: throw IllegalStateException("Jam mulai lembur dari server tidak valid.")
    val end = parseClock(endRaw)
      ?: throw IllegalStateException("Jam selesai lembur dari server tidak valid.")
    val status = when (row.optString("status").uppercase()) {
      "DRAFT" -> ApprovalStatus.DRAFT
      "SUBMITTED" -> ApprovalStatus.SUBMITTED
      "PENDING", "PENDING_APPROVAL" -> ApprovalStatus.PENDING_APPROVAL
      "APPROVED" -> ApprovalStatus.APPROVED
      "REJECTED" -> ApprovalStatus.REJECTED
      "CANCELLED", "CANCELED" -> ApprovalStatus.CANCELLED
      else -> throw IllegalStateException("Status lembur server tidak dikenal.")
    }
    val duration = row.optInt("approved_minutes")
      .takeIf { it > 0 }
      ?: row.optInt("estimated_minutes").takeIf { it > 0 }
      ?: row.optInt("duration_minutes").coerceAtLeast(0)
    return OvertimeRequest(
      id = row.optString("id").takeIf(String::isNotBlank)
        ?: throw IllegalStateException("ID lembur dari server kosong."),
      tenantId = tenantId,
      employeeId = row.optString("employee_id"),
      date = date,
      startTime = start,
      endTime = end,
      crossesMidnight = end < start,
      durationMinutes = duration,
      reason = row.optString("reason"),
      workDone = row.optString("work_done"),
      status = status,
      submittedAtLabel = row.optString("created_at").ifBlank { date.toShortIndonesian() },
      approverName = "Alur persetujuan tenant",
      rejectionNote = row.optString("rejection_reason").takeIf(String::isNotBlank),
      syncStatus = SyncStatus.SYNCED,
      isPreviewData = false,
    )
  }

  private fun parseClock(raw: String): AttendanceClockTime? {
    if (raw.isBlank() || raw == "null") return null
    val normalized = raw.replace(Regex("\\.\\d+(?=[+-]\\d{2}:?\\d{2}$|Z$)"), "")
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
      isLenient = false
    }
    val instant = runCatching { parser.parse(normalized) }.getOrNull() ?: return null
    val localFormatter = SimpleDateFormat("HH:mm", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("Asia/Jakarta")
    }
    return AttendanceClockTime.parse(localFormatter.format(instant))
  }

  private fun timestamp(
    date: AttendanceDate,
    time: AttendanceClockTime,
    nextDay: Boolean = false,
  ): String {
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta"), Locale.US)
    calendar.clear()
    calendar.set(date.year, date.month - 1, date.day + if (nextDay) 1 else 0, time.hour, time.minute, 0)
    val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
    formatter.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
    return formatter.format(Date(calendar.timeInMillis))
  }

  private fun requireTenant(): String =
    tenantIdProvider()?.trim()?.takeIf(String::isNotEmpty)
      ?: throw IllegalStateException("Tenant aktif tidak tersedia. Silakan masuk kembali.")

  private suspend fun requireToken(): String =
    accessTokenProvider()?.trim()?.takeIf(String::isNotEmpty)
      ?: throw IllegalStateException("Sesi autentikasi tidak tersedia. Silakan masuk kembali.")

  private suspend fun <T> safely(block: suspend () -> T): Result<T> = try {
    Result.success(block())
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (error: Exception) {
    Result.failure(error)
  }
}
