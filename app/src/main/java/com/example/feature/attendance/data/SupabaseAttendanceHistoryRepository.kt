package com.example.feature.attendance.data

import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceDayBadgeStatus
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.AttendanceHistoryRepository
import com.example.feature.attendance.domain.SyncStatus
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlinx.coroutines.CancellationException

/**
 * Live self-attendance history. The RPC derives employee identity from auth.uid()
 * and active tenant membership; this client never supplies an employee id.
 */
class SupabaseAttendanceHistoryRepository(
  private val tenantIdProvider: () -> String?,
  private val accessTokenProvider: suspend () -> String?,
  private val dataSource: SupabaseAttendanceCoreDataSource = SupabaseAttendanceCoreDataSource(),
) : AttendanceHistoryRepository {

  override suspend fun getRecentHistory(limit: Int): Result<List<AttendanceHistoryItem>> =
    loadHistory(limit.coerceIn(1, 100), 0).map { it.take(limit.coerceAtLeast(1)) }

  override suspend fun getHistoryForMonth(year: Int, month: Int): Result<List<AttendanceHistoryItem>> {
    if (month !in 1..12 || year < 2000) {
      return Result.failure(IllegalArgumentException("Periode absensi tidak valid."))
    }
    return loadHistory(100, 0).map { rows ->
      rows.filter { it.date.year == year && it.date.month == month }
    }
  }

  private suspend fun loadHistory(limit: Int, offset: Int): Result<List<AttendanceHistoryItem>> =
    try {
      Result.success(loadHistoryOrThrow(limit, offset))
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Result.failure(error)
    }

  private suspend fun loadHistoryOrThrow(limit: Int, offset: Int): List<AttendanceHistoryItem> {
    val tenantId = tenantIdProvider()?.trim().orEmpty()
    require(tenantId.isNotEmpty()) { "Tenant aktif tidak tersedia. Silakan masuk kembali." }
    val token = accessTokenProvider()?.trim().orEmpty()
    require(token.isNotEmpty()) { "Sesi autentikasi tidak tersedia. Silakan masuk kembali." }
    val response = dataSource.callAction(
      bearerJwt = token,
      action = "get_history",
      tenantId = tenantId,
      extra = JSONObject().put("limit", limit).put("offset", offset),
    )
    val records = response.optJSONArray("records") ?: JSONArray()
    return buildList {
      for (index in 0 until records.length()) {
        val row = records.optJSONObject(index) ?: continue
        val rowTenant = row.optString("tenant_id")
        if (rowTenant != tenantId) {
          throw SecurityException("Respons absensi mengandung tenant yang tidak sesuai.")
        }
        val date = AttendanceDate.parseIso(row.optString("work_date")) ?: continue
        val state = row.optString("daily_status").uppercase()
        val checkInRaw = row.optString("check_in_at")
        val checkOutRaw = row.optString("check_out_at")
        val checkIn = parseClock(checkInRaw)
        val checkOut = parseClock(checkOutRaw)
        val status = when (state) {
          "PRESENT" -> AttendanceDayBadgeStatus.PRESENT
          "LATE" -> AttendanceDayBadgeStatus.LATE
          "ON_LEAVE" -> AttendanceDayBadgeStatus.LEAVE
          "HOLIDAY" -> AttendanceDayBadgeStatus.NATIONAL_HOLIDAY
          "REST_DAY" -> AttendanceDayBadgeStatus.OFF
          "ABSENT" -> AttendanceDayBadgeStatus.ABSENT
          "EARLY_DEPARTURE" -> AttendanceDayBadgeStatus.PRESENT
          "INCOMPLETE", "PENDING_REVIEW" -> AttendanceDayBadgeStatus.PENDING_VERIFICATION
          else -> AttendanceDayBadgeStatus.PENDING_VERIFICATION
        }
        add(
          AttendanceHistoryItem(
            id = row.optString("id"),
            tenantId = tenantId,
            employeeId = row.optString("employee_id"),
            date = date,
            checkIn = checkIn,
            checkOut = checkOut,
            crossesMidnight = checkIn != null && checkOut != null && checkOut < checkIn,
            durationMinutes = row.optInt("working_duration_minutes", elapsedMinutes(checkIn, checkOut)).coerceAtLeast(0),
            lateMinutes = row.optInt("late_minutes", 0).coerceAtLeast(0),
            workplaceName = row.optString("workplace_name").ifBlank { "Lokasi kerja" },
            shiftName = "Shift",
            status = status,
            note = null,
            syncStatus = SyncStatus.SYNCED,
            isPreviewData = false,
          )
        )
      }
    }.sortedByDescending { it.date }
  }

  private fun parseClock(raw: String): AttendanceClockTime? {
    if (raw.isBlank() || raw == "null") return null
    return AttendanceClockTime.parse(raw.substringAfter('T', raw).take(5))
  }

  private fun elapsedMinutes(start: AttendanceClockTime?, end: AttendanceClockTime?): Int {
    if (start == null || end == null) return 0
    val endMinutes = end.toMinutesOfDay() + if (end < start) 24 * 60 else 0
    return (endMinutes - start.toMinutesOfDay()).coerceAtLeast(0)
  }

  private fun today(): AttendanceDate {
    val now = Calendar.getInstance()
    return AttendanceDate(
      now.get(Calendar.YEAR),
      now.get(Calendar.MONTH) + 1,
      now.get(Calendar.DAY_OF_MONTH),
    )
  }
}
