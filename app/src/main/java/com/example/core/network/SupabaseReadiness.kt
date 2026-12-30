package com.example.core.network

import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.AttendanceSummary
import com.example.feature.dashboard.domain.EmployeeHomeData
import com.example.feature.dashboard.domain.EmployeeProfileSummary
import com.example.feature.dashboard.domain.WorkShift
import com.example.feature.dashboard.domain.Workplace

/**
 * Supabase integration readiness layer.
 * IMPORTANT: Never embed a Supabase `service_role` key inside the Android APK.
 * Only anon/publishable keys paired with strict RLS & Edge Functions are permitted in Phase UI-02.
 */
data class SupabaseConfig(
  val projectUrl: String = "",
  val publishableAnonKey: String = "",
) {
  val isSafePublishableKey: Boolean
    get() {
      val trimmed = publishableAnonKey.trim()
      if (trimmed.isBlank()) return false
      if (trimmed.contains("service_role", ignoreCase = true)) return false
      // Best-effort base64url decode of JWT payload to block accidental service_role tokens
      val parts = trimmed.split(".")
      if (parts.size == 3) {
        val decoded = decodeBase64UrlToUtf8(parts[1])
        if (decoded != null && decoded.contains("\"role\":\"service_role\"", ignoreCase = true)) {
          return false
        }
        if (decoded != null && decoded.contains("\"role\": \"service_role\"", ignoreCase = true)) {
          return false
        }
      }
      return true
    }

  private fun decodeBase64UrlToUtf8(input: String): String? {
    val clean = input.trim().trimEnd('=')
    if (clean.isEmpty()) return null
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = ArrayList<Byte>((clean.length * 3) / 4)
    var buffer = 0
    var bits = 0
    for (ch in clean) {
      val mapped = when (ch) {
        '+' -> 62
        '/' -> 63
        else -> alphabet.indexOf(ch)
      }
      if (mapped < 0) return null
      buffer = (buffer shl 6) or mapped
      bits += 6
      if (bits >= 8) {
        bits -= 8
        out.add(((buffer ushr bits) and 0xFF).toByte())
      }
    }
    return String(out.toByteArray(), Charsets.UTF_8)
  }

  val isConfigured: Boolean
    get() =
      projectUrl.isNotBlank() &&
        projectUrl.startsWith("https://") &&
        !projectUrl.contains("@") &&
        isSafePublishableKey
}

data class EmployeeHomeDto(
  val tenant_id: String,
  val company_name: String,
  val company_logo_url: String? = null,
  val employee_id: String,
  val full_name: String,
  val first_name: String,
  val initials: String,
  val nip: String,
  val department: String,
  val position: String,
  val avatar_url: String? = null,
  val workplace_id: String,
  val workplace_name: String,
  val workplace_address: String,
  val workplace_lat: Double,
  val workplace_lng: Double,
  val geofence_radius_m: Int,
  val max_accuracy_m: Int = 50,
  val timezone_id: String = "Asia/Jakarta",
  val timezone_label: String = "WIB",
  val require_selfie: Boolean = true,
  val shift_id: String,
  val shift_name: String,
  val shift_start: String,
  val shift_end: String,
  val date_label: String,
  val attendance_status: String,
  val check_in_time: String? = null,
  val check_out_time: String? = null,
  val total_duration_label: String = "0j 0m",
  val unread_notifications: Int = 0,
  val annual_leave_available: Int = 0,
  val annual_leave_total: Int = 12,
  val latest_payslip_amount: String = "-",
  val latest_payslip_period: String = "-",
  val latest_payslip_status: String = "-",
)

fun EmployeeHomeDto.toDomain(): EmployeeHomeData {
  val status =
    when (attendance_status.uppercase()) {
      "CHECKED_IN" -> AttendanceStatus.CHECKED_IN
      "PENDING_VERIFICATION" -> AttendanceStatus.PENDING_VERIFICATION
      "CHECKED_OUT" -> AttendanceStatus.CHECKED_OUT
      else -> AttendanceStatus.NOT_CHECKED_IN
    }
  return EmployeeHomeData(
    tenantId = tenant_id,
    companyName = company_name,
    companyLogoUrl = company_logo_url,
    employee =
      EmployeeProfileSummary(
        id = employee_id,
        fullName = full_name,
        firstName = first_name,
        initials = initials,
        nip = nip,
        department = department,
        position = position,
        avatarUrl = avatar_url,
      ),
    workplace =
      Workplace(
        id = workplace_id,
        name = workplace_name,
        address = workplace_address,
        latitude = workplace_lat,
        longitude = workplace_lng,
        geofenceRadiusMeters = geofence_radius_m,
        maxAccuracyMeters = max_accuracy_m,
        timezoneId = timezone_id,
        timezoneLabel = timezone_label,
        requireSelfie = require_selfie,
      ),
    shift =
      WorkShift(
        id = shift_id,
        name = shift_name,
        startTimeLabel = shift_start,
        endTimeLabel = shift_end,
        timezoneLabel = timezone_label,
      ),
    attendanceSummary =
      AttendanceSummary(
        dateLabel = date_label,
        status = status,
        checkInTimeLabel = check_in_time,
        checkOutTimeLabel = check_out_time,
        totalDurationLabel = total_duration_label,
      ),
    unreadNotificationCount = unread_notifications,
    annualLeaveAvailable = annual_leave_available,
    annualLeaveTotal = annual_leave_total,
    latestPayslipAmountFormatted = latest_payslip_amount,
    latestPayslipPeriod = latest_payslip_period,
    latestPayslipStatus = latest_payslip_status,
    isPreviewData = false,
  )
}

object SupabaseErrorMapper {
  fun toUserMessage(code: Int?, rawMessage: String?): String =
    when (code) {
      401 -> "Sesi login telah berakhir. Silakan masuk kembali."
      403 -> "Anda tidak memiliki izin akses untuk tindakan ini."
      409 -> "Transaksi absensi sudah tercatat sebelumnya."
      422 -> "Data lokasi atau verifikasi tidak memenuhi kebijakan perusahaan."
      429 -> "Terlalu banyak percobaan. Coba kembali beberapa saat lagi."
      in 500..599 -> "Layanan NexHR sedang mengalami gangguan. Data akan dicoba ulang."
      else ->
        if (rawMessage?.contains("Unable to resolve host", ignoreCase = true) == true) {
          "Tidak ada koneksi internet. Absensi memerlukan jaringan atau antrean sinkronisasi."
        } else {
          "Terjadi kendala saat memproses permintaan. Silakan coba kembali."
        }
    }
}
