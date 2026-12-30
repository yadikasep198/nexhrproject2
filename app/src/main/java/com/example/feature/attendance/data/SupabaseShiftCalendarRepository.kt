package com.example.feature.attendance.data

import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.ShiftAssignment
import com.example.feature.attendance.domain.ShiftDefinition
import com.example.feature.attendance.domain.ShiftRepository
import com.example.feature.attendance.domain.ShiftType
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * Live calendar schedule adapter.
 *
 * Employee identity is deliberately omitted from resolve_assigned_shift: the database
 * derives the current employee from auth.uid() and the active tenant membership.
 * No preview seed or local schedule state is used as a fallback.
 */
class SupabaseShiftCalendarRepository(
  private val tenantIdProvider: () -> String?,
  private val accessTokenProvider: suspend () -> String?,
  private val dataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(),
) : ShiftRepository {

  override suspend fun getShiftAssignmentsForMonth(
    year: Int,
    month: Int,
  ): Result<List<ShiftAssignment>> = safely {
    require(year >= 2000 && month in 1..12) { "Periode kalender tidak valid." }
    val tenantId = tenantIdProvider()?.trim().orEmpty()
    require(tenantId.isNotEmpty()) { "Tenant aktif tidak tersedia. Silakan masuk kembali." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi autentikasi tidak tersedia. Silakan masuk kembali." }

    val response = dataSource.callAction(
      bearerJwt = token,
      action = "resolve_assigned_shifts_for_month",
      tenantId = tenantId,
      extra = JSONObject().put("year", year).put("month", month),
    )
    val rows = response.optJSONArray("assignments")
      ?: throw IllegalStateException("Respons kalender dari server tidak memiliki assignments.")
    val expectedCount = AttendanceTimeCalculator.daysInMonth(year, month)
    if (rows.length() != expectedCount) {
      throw IllegalStateException("Data kalender dari server tidak lengkap.")
    }
    buildList {
      for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index)
          ?: throw IllegalStateException("Data jadwal kalender tidak valid.")
        val date = AttendanceDate(year, month, index + 1)
        add(mapAssignment(row, date, tenantId))
      }
    }
  }

  override suspend fun getShiftAssignmentForDate(date: AttendanceDate): Result<ShiftAssignment?> =
    safely { resolve(date) }

  private suspend fun resolve(date: AttendanceDate): ShiftAssignment {
    val tenantId = tenantIdProvider()?.trim().orEmpty()
    require(tenantId.isNotEmpty()) { "Tenant aktif tidak tersedia. Silakan masuk kembali." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi autentikasi tidak tersedia. Silakan masuk kembali." }

    val response = dataSource.callAction(
      bearerJwt = token,
      action = "resolve_assigned_shift",
      tenantId = tenantId,
      // Do not send employee_id; RPC derives it from auth.uid() membership.
      extra = JSONObject().put("work_date", date.toIsoString()),
    )
    return mapAssignment(response, date, tenantId)
  }

  private fun mapAssignment(
    response: JSONObject,
    date: AttendanceDate,
    tenantId: String,
  ): ShiftAssignment {
    val responseDate = response.optString("work_date")
    if (responseDate != date.toIsoString()) {
      throw SecurityException("Tanggal jadwal dari server tidak sesuai dengan permintaan.")
    }
    val exceptionType = response.optString("exception_type").uppercase()
    val shiftJson = response.optJSONObject("shift")
    val shift = if (response.optBoolean("assigned", false)) {
      shiftJson ?: throw IllegalStateException("Server menyatakan shift tersedia tetapi detail shift kosong.")
    } else null
    return ShiftAssignment(
      id = "supabase-${date.toIsoString()}",
      tenantId = tenantId,
      employeeId = "",
      date = date,
      shift = shift?.let(::mapShift),
      workplaceName = "",
      isOffDay = exceptionType == "REST_DAY",
      isHoliday = exceptionType == "HOLIDAY",
      holidayName = if (exceptionType == "HOLIDAY") response.optString("note").takeIf(String::isNotBlank) else null,
      note = response.optString("note").takeIf(String::isNotBlank),
    )
  }

  private fun mapShift(json: JSONObject): ShiftDefinition {
    val start = parseTime(json.optString("start_time"))
      ?: throw IllegalStateException("Format jam mulai shift dari server tidak valid.")
    val end = parseTime(json.optString("end_time"))
      ?: throw IllegalStateException("Format jam selesai shift dari server tidak valid.")
    val rawType = json.optString("shift_type").uppercase()
    val overnight = json.optBoolean("is_overnight", end < start)
    val type = when {
      rawType == "FLEXIBLE" -> ShiftType.FLEKSIBEL
      rawType == "NIGHT" -> ShiftType.MALAM
      overnight -> ShiftType.LINTAS_HARI
      rawType == "MORNING" -> ShiftType.PAGI
      rawType == "AFTERNOON" -> ShiftType.SIANG
      else -> ShiftType.KHUSUS
    }
    val timezone = json.optString("timezone_id").ifBlank { "Asia/Jakarta" }
    val timezoneLabel = when (timezone) {
      "Asia/Makassar" -> "WITA"
      "Asia/Jayapura" -> "WIT"
      else -> "WIB"
    }
    return ShiftDefinition(
      id = json.optString("id").takeIf(String::isNotBlank)
        ?: throw IllegalStateException("ID shift dari server kosong."),
      name = json.optString("name").ifBlank { "Shift" },
      type = type,
      startTime = start,
      endTime = end,
      breakMinutes = json.optInt("break_minutes", 0).coerceAtLeast(0),
      graceLateMinutes = (
        json.optInt("check_in_tolerance_minutes", 0) +
          json.optInt("grace_period_minutes", 0)
        ).coerceAtLeast(0),
      isOvernight = overnight,
      timezoneId = timezone,
      timezoneLabel = timezoneLabel,
    )
  }

  private fun parseTime(raw: String): AttendanceClockTime? =
    AttendanceClockTime.parse(raw.trim().take(5))

  private suspend fun <T> safely(block: suspend () -> T): Result<T> =
    try {
      Result.success(block())
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Result.failure(error)
    }
}
